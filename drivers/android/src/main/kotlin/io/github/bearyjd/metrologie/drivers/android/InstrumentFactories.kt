package io.github.bearyjd.metrologie.drivers.android

import io.github.bearyjd.metrologie.core.model.DriverRef
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.InstrumentType
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.core.model.Sha256
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.drivers.api.AcquisitionEvent
import io.github.bearyjd.metrologie.drivers.api.Advert
import io.github.bearyjd.metrologie.drivers.api.DecodingInstrument
import io.github.bearyjd.metrologie.drivers.api.Decoded
import io.github.bearyjd.metrologie.drivers.api.DeviceScanner
import io.github.bearyjd.metrologie.drivers.api.DeviceTable
import io.github.bearyjd.metrologie.drivers.api.GattSnapshot
import io.github.bearyjd.metrologie.drivers.api.Instrument
import io.github.bearyjd.metrologie.drivers.api.LinkState
import io.github.bearyjd.metrologie.drivers.api.ProtocolDecoder
import io.github.bearyjd.metrologie.drivers.api.RawFrameRecorder
import io.github.bearyjd.metrologie.drivers.api.StampClock
import io.github.bearyjd.metrologie.drivers.api.Transport
import io.github.bearyjd.metrologie.drivers.api.TransportException
import io.github.bearyjd.metrologie.drivers.decoders.DriverRegistry
import io.github.bearyjd.metrologie.drivers.decoders.HidWedgeDecoder
import io.github.bearyjd.metrologie.drivers.decoders.SylvacSdsDecoder
import io.github.bearyjd.metrologie.session.InstrumentFactory
import io.github.bearyjd.metrologie.session.InstrumentOffer
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch

/**
 * Pure mapping from advertisements to [InstrumentOffer]s (JVM-tested). A device the registry recognises (Sylvac, by
 * name prefix or service UUID/data) is offered with its driver; any other named, connectable device is offered as an
 * inspector target. Unnamed devices and non-connectable beacons are not offered (they still appear in the advert list
 * of the diagnostic log).
 */
object BleOffers {
    /** Path-safe (no colon): the id is used verbatim as a raw-directory segment and must extract on Windows/FAT. */
    const val ID_PREFIX = "ble-"
    const val INSPECTOR_DRIVER = "ble-inspector"
    const val UNKNOWN_LABEL = "Unknown BLE device — open inspector"

    /** Path-safe, address-free key: 16 hex digits of SHA-256(salt + address). Never the address itself. */
    fun keyFor(address: String, salt: String = ""): String = Sha256.hex(salt + address).take(16)

    /** Instrument id: `ble-<keyFor(address, salt)>`. The address is not recoverable from it; resolve via the scan table. */
    fun idFor(address: String, salt: String = "") = InstrumentId(ID_PREFIX + keyFor(address, salt))

    /** The registry entry driving [advert], or null when it is not a known GATT instrument. Needs at least a name match. */
    fun knownDriver(advert: Advert, registry: DriverRegistry) =
        registry.candidates(advert).firstOrNull { it.entry.transport == TransportKind.BLE_GATT && it.confidence >= 2 }?.entry

    /** Null when the advert is not offerable. */
    fun offerFor(advert: Advert, registry: DriverRegistry, salt: String = ""): InstrumentOffer? {
        val id = idFor(advert.address, salt)
        val known = knownDriver(advert, registry)
        if (known != null) {
            val label = listOfNotNull(known.make, advert.name?.takeIf { !it.startsWith(known.make ?: "\u0000") }).joinToString(" ").ifBlank { known.driverId } + " (BLE)"
            return InstrumentOffer(id, label, known.driverId, TransportKind.BLE_GATT)
        }
        if (advert.name.isNullOrBlank() || advert.connectable == false) return null
        return InstrumentOffer(id, "$UNKNOWN_LABEL: ${advert.name}", INSPECTOR_DRIVER, TransportKind.BLE_GATT)
    }

    /**
     * Offers for the current scan table: entries seen within [maxAgeNanos] (or whose id is in [keep], e.g. connected
     * devices, which stop advertising), known drivers first, then at most [maxUnknown] unknown devices by signal.
     */
    fun offers(
        entries: Collection<DeviceTable.Entry>, registry: DriverRegistry, nowNanos: Long, maxAgeNanos: Long,
        keep: Set<InstrumentId> = emptySet(), maxUnknown: Int = 6, salt: String = "",
    ): List<InstrumentOffer> {
        val live = entries.filter { idFor(it.advert.address, salt) in keep || nowNanos - it.lastSeenNanos <= maxAgeNanos }
        val known = live.filter { knownDriver(it.advert, registry) != null }.sortedBy { it.advert.address }
        val unknown = live.filter { knownDriver(it.advert, registry) == null }
            .sortedByDescending { it.advert.rssi ?: -127 }
        val unknownKept = unknown.filter { idFor(it.advert.address, salt) in keep } +
            unknown.filter { idFor(it.advert.address, salt) !in keep }.take(maxUnknown)
        return (known + unknownKept).mapNotNull { offerFor(it.advert, registry, salt) }.distinctBy { it.id }
    }
}

/**
 * Pure decision for re-opening a link that ended in [LinkState.Lost]. Re-attempt only while the app is foreground, and
 * at most once per [minIntervalNanos] (battery: no tight loop even if the device advertises continuously).
 * Triggers (the caller decides which applies): the device advertised again, or an explicit refresh.
 */
object LostLinkPolicy {
    /** At most one re-attempt per device per 30 s. */
    const val MIN_INTERVAL_NANOS = 30_000_000_000L

    fun shouldReattempt(
        link: LinkState, foreground: Boolean, nowNanos: Long, lastAttemptNanos: Long?,
        minIntervalNanos: Long = MIN_INTERVAL_NANOS,
        /** The address advertised recently (or was just seen): a refresh alone must not restart a connect for an absent device. */
        advertisedRecently: Boolean = true,
    ): Boolean =
        link is LinkState.Lost && foreground && advertisedRecently &&
            (lastAttemptNanos == null || nowNanos - lastAttemptNanos >= minIntervalNanos)
}

/** Decodes nothing: the generic GATT inspector keeps raw frames and produces no readings (decoding disabled). */
internal object RawPassThroughDecoder : ProtocolDecoder<Unit> {
    override val protocolId = "inspector.raw/1"
    override val version = "0.1.0"
    override fun initialState() = Unit
    override fun decode(state: Unit, frame: RawFrame) = Decoded(state)
}

/** Transport decorator running hooks around open/close (diagnostic logging, HID capture gate). */
internal class HookedTransport(
    private val inner: Transport,
    private val onOpened: suspend (GattSnapshot?) -> Unit = {},
    private val onOpenFailed: (Throwable) -> Unit = {},
    private val onClosed: () -> Unit = {},
) : Transport by inner {
    override suspend fun open(plan: io.github.bearyjd.metrologie.drivers.api.SetupPlan) {
        try {
            inner.open(plan)
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            onOpenFailed(t)
            throw t
        }
        onOpened(runCatching { inner.snapshot() }.getOrNull())
    }

    override suspend fun close() {
        try { inner.close() } finally { onClosed() }
    }
}

/**
 * BLE [InstrumentFactory]: scans (unfiltered, so that unknown devices can be offered to the inspector; the registry
 * classifies each advert), offers Sylvac devices with the `sylvac` driver and other named devices as inspector
 * targets, and connects with [BleGattTransport] plus [SylvacSdsDecoder] (or the raw pass-through decoder with
 * subscribe-to-all for unknown devices).
 *
 * Scanning starts lazily on [offers] (called at session start and on every refresh) when [canScan] says the Nearby
 * devices permission is held and the app is in the foreground ([setForeground]); a failing scan is logged and
 * retried at the next [offers]. Offers are a snapshot of the table: entries not seen for [maxAgeNanos] drop out
 * unless connected.
 *
 * UNVERIFIED on hardware: everything here (scan filters under `neverForLocation`, whether the Sylvac advert is seen,
 * connecting, subscribing, notify delivery). Only [BleOffers] is unit tested.
 */
class BleInstrumentFactory(
    private val scanner: DeviceScanner,
    private val registry: DriverRegistry,
    private val clock: StampClock,
    private val log: RawInputLog,
    private val scanScope: CoroutineScope,
    private val canScan: () -> Boolean,
    private val maxAgeNanos: Long = 30_000_000_000L,
    /** Per-install secret mixed into instrument ids so they cannot be brute-forced back to a MAC. */
    private val idSalt: String = "",
) : InstrumentFactory {
    private companion object { const val TABLE_RETENTION = 4 }

    private val table = DeviceTable()
    private val connected = LinkedHashSet<InstrumentId>()
    private var scanJob: Job? = null
    private var foreground = false
    private var lastPrune: Long? = null
    private val transports = HashMap<InstrumentId, BleGattTransport>()
    private val lastReattempt = HashMap<InstrumentId, Long>()

    /**
     * Re-opens a Lost link for [id] (no duplicate connection: the transport refuses while supervision is active).
     * [advertisedRecently] is true when the trigger is an advert for that address or the table holds a recent one.
     * The throttle timestamp is recorded only when a restart was actually launched.
     */
    private fun maybeReattempt(id: InstrumentId, now: Long, advertisedRecently: Boolean) {
        val (t, fg, last) = synchronized(this) { Triple(transports[id], foreground, lastReattempt[id]) }
        if (t == null || !LostLinkPolicy.shouldReattempt(t.link.value, fg, now, last, advertisedRecently = advertisedRecently)) return
        if (t.resumeIfLost()) {
            synchronized(this) { lastReattempt[id] = now }
            log.note("link re-attempt after Lost")
        }
    }

    /** Table entries live [TABLE_RETENTION] times the offer window, so a briefly silent device keeps its history. */
    private fun pruneLocked(now: Long) {
        val keepAddresses = synchronized(this) { connected.toSet() }.let { c -> table.entries.value.map { it.advert.address }.filter { BleOffers.idFor(it, idSalt) in c }.toSet() }
        table.prune(now, maxAgeNanos * TABLE_RETENTION, keepAddresses)
    }

    /** The app is visible. Scanning runs only then (battery, and Android throttles background scans). */
    @Synchronized fun setForeground(value: Boolean) {
        foreground = value
        transports.values.forEach { it.setForeground(value) }   // park/resume retries of established links
        if (!value) { scanJob?.cancel(); scanJob = null }
    }

    @Synchronized private fun ensureScanning() {
        if (!foreground || scanJob?.isActive == true || !canScan()) return
        scanJob = scanScope.launch {
            try {
                log.note("BLE scan started (unfiltered)")
                scanner.scan(emptyList()).collect { a ->
                    val now = clock.now().bootNanos
                    synchronized(table) {
                        table.update(a, now)
                        if (lastPrune.let { it == null || now - it >= maxAgeNanos }) { lastPrune = now; pruneLocked(now) }
                    }
                    log.advert(a)
                    maybeReattempt(BleOffers.idFor(a.address, idSalt), now, advertisedRecently = true)   // device seen again after a Lost link
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                log.note("BLE scan failed: ${t.message ?: t::class.simpleName}")
            }
        }
    }

    override fun offers(): List<InstrumentOffer> {
        ensureScanning()
        val now = clock.now().bootNanos
        val snapshot = synchronized(table) { pruneLocked(now); table.flush(); table.entries.value }
        // RefreshInstruments: re-attempt only for devices with a recent advert in the table (not for an absent device).
        val recent = snapshot.filter { now - it.lastSeenNanos <= maxAgeNanos }.map { BleOffers.idFor(it.advert.address, idSalt) }.toSet()
        synchronized(this) { transports.keys.toList() }.forEach { maybeReattempt(it, now, advertisedRecently = it in recent) }
        return BleOffers.offers(snapshot, registry, now, maxAgeNanos, synchronized(this) { connected.toSet() }, salt = idSalt)
    }

    override fun create(id: InstrumentId, recorder: RawFrameRecorder, scope: CoroutineScope): Instrument? {
        val advert = synchronized(table) { table.flush(); table.entries.value }.firstOrNull { BleOffers.idFor(it.advert.address, idSalt) == id }?.advert ?: return null
        val address = advert.address
        val entry = BleOffers.knownDriver(advert, registry)
        val label = advert.name ?: address
        val session = "ble-" + BleOffers.keyFor(address, idSalt) + "-" + clock.now().wall.toEpochMilliseconds()
        val inspectorMode = entry == null
        val raw = BleGattTransport.forAddress(address, scope, clock, session, id, subscribeAll = inspectorMode, note = { log.note("$label: $it") })
        raw.setForeground(synchronized(this) { foreground })
        var linkJob: Job? = null
        var frameLogJob: Job? = null
        val transport = HookedTransport(
            raw,
            onOpened = { snap ->
                // Registered only once opened: a created-but-never-opened transport is not tracked (no leak).
                synchronized(this) { connected += id; transports[id] = raw }
                if (snap != null) {
                    log.gatt(label, snap)
                    if (entry != null && !registry.confirm(entry, snap)) log.note("$label: GATT table does not match the '${entry.driverId}' fingerprint")
                }
            },
            onOpenFailed = {
                synchronized(this) { transports.remove(id); lastReattempt.remove(id) }
                log.note("$label: open failed: ${it.message}")
            },
            onClosed = { synchronized(this) { connected -= id; transports.remove(id); lastReattempt.remove(id) }; linkJob?.cancel(); frameLogJob?.cancel(); log.note("$label: closed") },
        )
        linkJob = scope.launch(start = CoroutineStart.UNDISPATCHED) { raw.link.collect { log.note("$label link: $it") } }
        val instrument: Instrument = if (entry != null) {
            val decoder = SylvacSdsDecoder()
            DecodingInstrument(
                id, entry.type, DriverRef(entry.driverId, decoder.protocolId, decoder.version), transport, decoder, clock, scope,
                entry.capabilities, recorder,
            )
        } else {
            DecodingInstrument(
                id, InstrumentType.OTHER, DriverRef(BleOffers.INSPECTOR_DRIVER, RawPassThroughDecoder.protocolId, RawPassThroughDecoder.version),
                transport, RawPassThroughDecoder, clock, scope, emptySet(), recorder,
            )
        }
        frameLogJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            instrument.events.filterIsInstance<AcquisitionEvent.Frame>().collect { log.frame(label, it.frame) }
        }
        return instrument
    }
}

/**
 * HID keyboard-wedge [InstrumentFactory]: one offer per eligible external keyboard Android lists ([HidEligibility]), named after it, so
 * that the user chooses which one is the caliper. While that instrument is open the app's [HidKeySink] (fed from
 * `MainActivity.dispatchKeyEvent`) takes the keys of that one device and of no other; [HidWedgeDecoder] ticks every [TICK_MS] ms for the
 * silence rule. Keys arrive only while the app is in the foreground and the caliper is already paired in Android Bluetooth settings.
 *
 * With no such keyboard there is one offer without a name ([ID]); connecting it is refused and says what to do. Two keyboards of the same
 * kind with one name or one descriptor are refused as well: the user could not tell which one is being connected.
 *
 * When the keyboard goes away (switched off, out of range) the link is lost. It is not picked up again by itself, see [HidKeySink].
 *
 * UNVERIFIED on hardware: the whole path (does F24 arrive and with which scan code, layout effects, the eligibility heuristics, the
 * list of keyboards and the notice that one is gone).
 */
class HidWedgeInstrumentFactory(
    private val sink: HidKeySink,
    private val keyboards: HidKeyboards,
    private val registry: DriverRegistry,
    private val clock: StampClock,
    private val log: RawInputLog,
) : InstrumentFactory {
    companion object {
        const val TICK_MS = 50L
        const val LABEL = "Keyboard-type caliper"
        val ID = InstrumentId("hid-keyboard")
        const val NONE_PRESENT = "Android lists no external keyboard. Pair the caliper in the Bluetooth settings, switch it on, then refresh and connect the entry with its name."
        const val GONE = "the keyboard is no longer connected to the phone. Switch the caliper on, then connect the entry with its name again."
        const val ALIKE = "two keyboards look the same to Android, so it is not certain which one is the caliper. Disconnect the other one from the phone, then connect."

        /** The number is Android's, valid while the keyboard stays connected to the phone. It identifies nothing beyond that. */
        fun idFor(k: HidSourceInfo) = InstrumentId("${ID.v}-${k.deviceId}")
    }

    private val open = java.util.concurrent.ConcurrentHashMap<Int, HidKeyTransport>()

    private val stopWatching = keyboards.watch { deviceId ->
        sink.deselect(deviceId)
        open.remove(deviceId)?.let { it.lost(GONE); log.note("keyboard instrument lost: its keyboard went away") }
    }

    /** Stops listening to Android; the factory is of no use afterwards. */
    fun release() = stopWatching()

    /** Keyboards that can type text first: the media keys of a device can be listed as a keyboard of their own. */
    private fun eligible() = keyboards.present().filter { HidEligibility.ineligibleReason(it) == null }.sortedByDescending { it.alphabetic }

    override fun offers(): List<InstrumentOffer> = eligible().map { offer(idFor(it), "$LABEL: ${it.name?.ifBlank { null } ?: "no name"}") }.ifEmpty { listOf(offer(ID, LABEL)) }

    private fun offer(id: InstrumentId, label: String) = InstrumentOffer(id, label, "hid-wedge", TransportKind.BLE_HID_KEYS)

    private fun alike(a: HidSourceInfo, b: HidSourceInfo) = a.deviceId != b.deviceId && a.alphabetic == b.alphabetic &&
        (a.name.equals(b.name, ignoreCase = true) || a.descriptor != null && a.descriptor == b.descriptor)

    override fun create(id: InstrumentId, recorder: RawFrameRecorder, scope: CoroutineScope): Instrument? {
        val deviceId = if (id == ID) null else (id.v.removePrefix("${ID.v}-").toIntOrNull()?.takeIf { id.v.startsWith("${ID.v}-") } ?: return null)
        val entry = registry.entry("hid-wedge") ?: return null
        val decoder = HidWedgeDecoder()
        val session = "hid-" + clock.now().wall.toEpochMilliseconds()
        lateinit var raw: HidKeyTransport
        raw = HidKeyTransport(if (deviceId == null) emptyFlow() else sink.keysOf(deviceId), session, id, clock, onOpen = {
            if (deviceId == null) throw TransportException(NONE_PRESENT)
            val k = eligible().firstOrNull { it.deviceId == deviceId } ?: throw TransportException(GONE)
            if (eligible().any { alike(it, k) }) throw TransportException(ALIKE)
            open[deviceId] = raw
            sink.select(k)
            // Gone between the look and the selection: the notice may have come before there was anything to end.
            if (eligible().none { it.deviceId == deviceId }) { sink.deselect(deviceId); open.remove(deviceId, raw); throw TransportException(GONE) }
        })
        val transport = HookedTransport(
            raw,
            onOpened = { log.note("keyboard instrument open: taking the keys of the chosen keyboard only") },
            onClosed = { if (deviceId != null && open.remove(deviceId, raw)) sink.deselect(deviceId); log.note("keyboard instrument closed") },
        )
        return DecodingInstrument(
            id, entry.type, DriverRef(entry.driverId, decoder.protocolId, decoder.version), transport, decoder, clock, scope,
            entry.capabilities, recorder, tickIntervalMs = TICK_MS,
        )
    }
}
