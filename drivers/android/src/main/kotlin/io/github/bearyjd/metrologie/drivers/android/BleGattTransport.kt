package io.github.bearyjd.metrologie.drivers.android

import com.juul.kable.Peripheral
import com.juul.kable.State
import com.juul.kable.WriteType
import com.juul.kable.Characteristic
import com.juul.kable.Descriptor
import com.juul.kable.characteristicOf
import com.juul.kable.descriptorOf
import com.juul.kable.indicate
import com.juul.kable.notify
import com.juul.kable.read
import com.juul.kable.write
import com.juul.kable.writeWithoutResponse
import io.github.bearyjd.metrologie.core.model.FrameKind
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.drivers.api.Advert
import io.github.bearyjd.metrologie.drivers.api.BackoffPolicy
import io.github.bearyjd.metrologie.drivers.api.ChannelRef
import io.github.bearyjd.metrologie.drivers.api.FrameSequencer
import io.github.bearyjd.metrologie.drivers.api.GattCharacteristic
import io.github.bearyjd.metrologie.drivers.api.GattDescriptor
import io.github.bearyjd.metrologie.drivers.api.GattProperty
import io.github.bearyjd.metrologie.drivers.api.GattService
import io.github.bearyjd.metrologie.drivers.api.GattSnapshot
import io.github.bearyjd.metrologie.drivers.api.Inspector
import io.github.bearyjd.metrologie.drivers.api.LinkState
import io.github.bearyjd.metrologie.drivers.api.RawFrameRecorder
import io.github.bearyjd.metrologie.drivers.api.ReconnectLoop
import io.github.bearyjd.metrologie.drivers.api.SetupPlan
import io.github.bearyjd.metrologie.drivers.api.StampClock
import io.github.bearyjd.metrologie.drivers.api.Transport
import io.github.bearyjd.metrologie.drivers.api.TerminalTransportException
import io.github.bearyjd.metrologie.drivers.api.TransportException
import io.github.bearyjd.metrologie.drivers.api.checkSubscriptions
import io.github.bearyjd.metrologie.drivers.api.Uuids
import io.github.bearyjd.metrologie.drivers.api.descriptorChannel
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Counts consecutive failed connection attempts; `autoConnect=true` is used only after [threshold] of them in a row. */
internal class AutoConnectGate(private val threshold: Int) {
    @Volatile var failures = 0
        private set
    fun onState(s: LinkState) {
        when (s) {
            is LinkState.Reconnecting -> failures = s.attempt
            LinkState.Ready -> failures = 0   // a successful link ends the failure streak
            else -> Unit
        }
    }
    fun autoConnect(): Boolean = failures >= threshold
}

/**
 * Pure restart semantics for [BleGattTransport.resumeIfLost] (JVM-tested without a radio).
 *
 * A restart (re-running the kept open plan) is allowed only when supervision has ended in [LinkState.Lost] and:
 *  - an [open] was attempted (a plan exists), which covers a failed initial open and a never-connected give-up;
 *  - the transport was not closed;
 *  - no terminal failure occurred ([terminal]: unsupported device; retrying cannot help);
 *  - no supervisor is active (never a second connection).
 */
internal class RestartGate {
    @Volatile var closing = false
        private set
    @Volatile var terminal = false
        private set
    private var plan: SetupPlan? = null

    /** An explicit open() starts a new life: clears closed/terminal, keeps [plan] for later restarts. */
    @Synchronized fun onOpen(plan: SetupPlan) { closing = false; terminal = false; this.plan = plan }
    @Synchronized fun onTerminal() { terminal = true }
    @Synchronized fun onClose() { closing = true }

    /** The plan to restart with, or null when a restart is not allowed in this state. */
    @Synchronized fun planForRestart(link: LinkState, supervisorActive: Boolean): SetupPlan? =
        plan.takeIf { it != null && !closing && !terminal && !supervisorActive && link is LinkState.Lost }
}

/** Foreground flag for the reconnect pause: an established link does not retry while the app is backgrounded. */
internal class ForegroundGate(initial: Boolean = true) {
    private val flow = MutableStateFlow(initial)
    fun set(value: Boolean) { flow.value = value }
    val isForeground: Boolean get() = flow.value
    suspend fun awaitForeground() { flow.first { it } }
}

/**
 * Kable-backed BLE GATT [Transport] (ADR-0007 section 4: Kable first, raw `BluetoothGatt` kept as reference).
 * Kable types appear only in `internal` members (architecture rule 12); build instances with [forAddress].
 *
 * Behaviour: connect directly, discover services, run the decoder's [SetupPlan] (descriptor reads, reads,
 * subscriptions, writes), stamp every frame with `elapsedRealtimeNanos` as early as the library allows, record
 * frames to [recorder] before publishing them, and on link loss reconnect with exponential back-off (direct
 * connects first, `autoConnect=true` after [AUTO_CONNECT_AFTER] failures, BLUETOOTH_PROTOCOLS section 7).
 *
 * UNVERIFIED on hardware: all of it. In particular: stamp jitter added by Kable's observation pipeline (ADR-0007
 * "Kable may add timestamp jitter"; the raw `BluetoothGatt` path is the fallback), Android's handling of Bluetooth
 * toggling (Sylvac's sample drops the link itself; this class relies on Kable's Disconnected state), and PAIR-profile
 * bonding (not implemented: SIMPLE profile only). Not covered by JVM unit tests because it needs a radio.
 */
@OptIn(ExperimentalUuidApi::class)
class BleGattTransport internal constructor(
    private val scope: CoroutineScope,
    private val clock: StampClock,
    session: String,
    deviceId: InstrumentId?,
    private val backoff: BackoffPolicy,
    private val recorder: RawFrameRecorder?,
    private val openTimeoutMs: Long,
    private val newPeripheral: (autoConnect: () -> Boolean) -> Peripheral,
    private val subscribeAll: Boolean = false,
    /** Diagnostic sink (optional characteristic skipped, optional subscription failed). */
    private val note: (String) -> Unit = {},
) : Transport {

    override val kind: TransportKind = TransportKind.BLE_GATT
    private val state = MutableStateFlow<LinkState>(LinkState.Idle)
    override val link: StateFlow<LinkState> get() = state
    private val bus = MutableSharedFlow<RawFrame>(extraBufferCapacity = 4096)
    override val inbound: Flow<RawFrame> = bus.asSharedFlow()

    private val sequencer = FrameSequencer(session, deviceId, clock)
    private val seqLock = Mutex()
    @Volatile private var peripheral: Peripheral? = null   // writes guarded by [lock]
    @Volatile private var supervisor: Job? = null           // writes guarded by [lock]
    private val gate = AutoConnectGate(AUTO_CONNECT_AFTER)
    private var snapshotCache: GattSnapshot? = null
    private val restart = RestartGate()
    private val fg = ForegroundGate()
    /** Guards [supervisor] and [peripheral] so open/close/resume cannot interleave (never held across a suspension). */
    private val lock = Any()
    @Volatile private var everReady = false

    /**
     * The app is visible. While not, an established link that dropped does not keep retrying (battery): the loop
     * parks before its next attempt and carries on when this becomes true. The UI retry counter does not move.
     */
    fun setForeground(value: Boolean) = fg.set(value)

    companion object {
        const val AUTO_CONNECT_AFTER = 3

        /**
         * Give-up point for a device that has NEVER connected (about 9 minutes at the 30 s back-off cap), so a wrong
         * address does not retry forever. A link that reached Ready once is not capped (see [ReconnectLoop]); its
         * retry delay is capped at [BackoffPolicy.maxMs] = 30 s, i.e. at most 2 connect attempts a minute while
         * the device is away (battery bound; UNVERIFIED on hardware).
         */
        const val DEFAULT_MAX_ATTEMPTS = 20

        /** Transport for the device at [address] (a scan result's address). */
        fun forAddress(
            address: String,
            scope: CoroutineScope,
            clock: StampClock,
            session: String,
            deviceId: InstrumentId? = null,
            backoff: BackoffPolicy = BackoffPolicy(maxAttempts = DEFAULT_MAX_ATTEMPTS),
            recorder: RawFrameRecorder? = null,
            openTimeoutMs: Long = 20_000,
            /** Inspector mode: also subscribe to every notify/indicate characteristic found (no decoding implied). */
            subscribeAll: Boolean = false,
            note: (String) -> Unit = {},
        ): BleGattTransport = BleGattTransport(scope, clock, session, deviceId, backoff, recorder, openTimeoutMs, { autoConnect ->
            Peripheral(address) { autoConnectIf(autoConnect) }
        }, subscribeAll, note)

        fun forAdvert(
            advert: Advert, scope: CoroutineScope, clock: StampClock, session: String, deviceId: InstrumentId? = null,
            backoff: BackoffPolicy = BackoffPolicy(maxAttempts = DEFAULT_MAX_ATTEMPTS), recorder: RawFrameRecorder? = null,
        ): BleGattTransport = forAddress(advert.address, scope, clock, session, deviceId, backoff, recorder)
    }

    override suspend fun open(plan: SetupPlan) {
        val launched = synchronized(lock) {
            if (supervisor != null) throw TransportException("already open")
            restart.onOpen(plan)
            launchSupervisor(plan)
            supervisor
        }
        val first = withTimeoutOrNull(openTimeoutMs) {
            state.first { it is LinkState.Ready || it is LinkState.Reconnecting || it is LinkState.Lost || it is LinkState.Closed }
        }
        if (first !is LinkState.Ready) {
            synchronized(lock) {
                // A close() that raced this open already tore everything down: do not resurrect state.
                if (supervisor === launched) {
                    launched?.cancel(); supervisor = null
                    // Lost + kept plan: resumeIfLost() may restart this (failed initial open); never after close/terminal.
                    state.value = LinkState.Lost("initial connection failed: ${first ?: "timeout"}")
                }
            }
            throw TransportException("could not open BLE link: ${first ?: "timeout after $openTimeoutMs ms"}")
        }
    }

    private fun launchSupervisor(plan: SetupPlan) {
        supervisor = scope.launch {
            ReconnectLoop(backoff, wait = { d ->
                if (everReady) fg.awaitForeground()   // park (do not retry) while backgrounded
                delay(d)
            }, retryForeverOnceEstablished = true).run(
                onState = { s ->
                    if (s is LinkState.Ready) everReady = true
                    gate.onState(s)
                    state.value = s
                },
                established = everReady,
            ) { onReady -> runSession(plan, onReady) }
        }
    }

    /**
     * Restarts supervision after it ended in [LinkState.Lost], re-running the plan kept from [open]. Allowed after a
     * failed initial [open] and after a never-connected give-up; never after a terminal failure (unsupported device)
     * or [close] (see [RestartGate]). No-op while supervision is active, so it cannot create a second connection.
     * Returns true when a restart was launched. Safe against a racing [close]: both run under one lock and a close
     * wins.
     */
    fun resumeIfLost(): Boolean = synchronized(lock) {
        val plan = restart.planForRestart(state.value, supervisor?.isActive == true) ?: return false
        supervisor = null
        launchSupervisor(plan)
        true
    }

    private suspend fun runSession(plan: SetupPlan, onReady: () -> Unit) {
        val p = synchronized(lock) {
            if (restart.closing) throw CancellationException("closed")   // a racing close() must not leave a live peripheral
            peripheral ?: newPeripheral { gate.autoConnect() }.also { peripheral = it }
        }
        p.connect()
        state.value = LinkState.SettingUp
        val services = p.services.filterNotNull().first()
        val snap = snapshotOf(services.map { svc ->
            GattService(
                svc.serviceUuid.toString(),
                svc.characteristics.map { c ->
                    val pr = c.properties
                    GattCharacteristic(
                        c.characteristicUuid.toString(),
                        buildSet {
                            if (pr.read) add(GattProperty.READ)
                            if (pr.write) add(GattProperty.WRITE)
                            if (pr.writeWithoutResponse) add(GattProperty.WRITE_NO_RESPONSE)
                            if (pr.notify) add(GattProperty.NOTIFY)
                            if (pr.indicate) add(GattProperty.INDICATE)
                        },
                        c.descriptors.map { GattDescriptor(it.descriptorUuid.toString()) },
                    )
                },
            )
        })
        snapshotCache = snap

        // Decide support BEFORE any setup read/write is issued to the device.
        val extra = if (subscribeAll) {
            val planned = plan.subscribe.map { Uuids.normalize(it.characteristic) }.toSet()
            Inspector.subscribable(snap).filter { it.characteristic !in planned }
        } else emptyList()
        val check = checkSubscriptions(plan, snap, extra)
        if (check.missingRequired.isNotEmpty()) {
            // Retrying cannot add a characteristic: stop with a terminal state instead of reconnecting forever.
            restart.onTerminal()
            runCatching { p.disconnect() }   // do not hold a link to a device we declared unsupported
            throw TerminalTransportException("not a supported device: required characteristic(s) missing: " +
                check.missingRequired.joinToString { it.characteristic })
        }

        for (d in plan.descriptorReads) {
            val svc = serviceFor(snap, d.service, d.characteristic)
            val bytes = p.read(descD(svc, Uuids.normalize(d.characteristic), Uuids.normalize(d.descriptor)))
            val short = Uuids.normalize(d.descriptor).let { if (it.endsWith(Uuids.SIG_SUFFIX)) it.substring(4, 8) else it }
            publish(descriptorChannel(d.characteristic, short), FrameKind.DESCRIPTOR_READ, bytes)
        }
        for (r in plan.reads) {
            val svc = serviceFor(snap, r.service, r.characteristic)
            val ch = Uuids.normalize(r.characteristic)
            // Missing optional characteristics (e.g. Battery on some firmware) must not abort setup.
            val bytes = runCatching { p.read(charC(svc, ch)) }.getOrNull() ?: continue
            publish(ch, FrameKind.READ_RESPONSE, bytes)
        }
        for (w in plan.writes) {
            val svc = serviceFor(snap, w.channel.service, w.channel.characteristic)
            val data = io.github.bearyjd.metrologie.drivers.api.Hex.decode(w.bytesHex) ?: continue
            p.write(charC(svc, Uuids.normalize(w.channel.characteristic)), data, if (w.withResponse) WriteType.WithResponse else WriteType.WithoutResponse)
        }

        check.skippedOptional.forEach { note("optional characteristic ${it.characteristic} not present on device; not subscribed") }
        coroutineScope {
            for (s in check.present) {
                val svc = serviceFor(snap, s.service, s.characteristic)
                val ch = Uuids.normalize(s.characteristic)
                val optional = ch in plan.optionalSubscribe || s in extra
                val props = snap.characteristics().firstOrNull { it.uuid == ch }?.properties.orEmpty()
                val fk = if (GattProperty.INDICATE in props && GattProperty.NOTIFY !in props) FrameKind.INDICATE else FrameKind.NOTIFY
                launch {
                    // The stamp is taken when the flow delivers the bytes: the earliest point Kable exposes.
                    try {
                        p.observe(charC(svc, ch)).collect { publish(ch, fk, it) }
                    } catch (c: CancellationException) {
                        throw c
                    } catch (t: Throwable) {
                        // An optional subscription failing must not tear down the session; a required one must.
                        if (!optional) throw t
                        note("optional subscription $ch failed: ${t.message ?: t::class.simpleName}")
                    }
                }
            }
            onReady()
            p.state.first { it is State.Disconnected }
            if (!restart.closing) throw TransportException("link lost")
        }
    }

    private fun snapshotOf(services: List<GattService>) = GattSnapshot(services.map { it.copy(uuid = Uuids.normalize(it.uuid), characteristics = it.characteristics.map { c -> c.copy(uuid = Uuids.normalize(c.uuid)) }) })

    private fun serviceFor(snap: GattSnapshot, requested: String, characteristic: String): String =
        if (requested.isNotEmpty()) Uuids.normalize(requested)
        else snap.serviceOf(characteristic) ?: throw TransportException("characteristic $characteristic not found on device")

    private suspend fun publish(channel: String, kind: FrameKind, bytes: ByteArray) {
        // Stamp first (outside the lock), then number, record, publish.
        val stamp = clock.now()
        val frame = seqLock.withLock { sequencer.next(channel, kind, bytes, stamp = stamp) }
        recorder?.append(frame)
        bus.emit(frame)
    }

    private fun charC(service: String, characteristic: String): Characteristic = characteristicOf(Uuid.parse(service), Uuid.parse(characteristic))
    private fun descD(service: String, characteristic: String, descriptor: String): Descriptor = descriptorOf(Uuid.parse(service), Uuid.parse(characteristic), Uuid.parse(descriptor))

    private fun requirePeripheral(): Peripheral = peripheral ?: throw TransportException("transport is not open")

    override suspend fun write(channel: ChannelRef, bytes: ByteArray, withResponse: Boolean) {
        val snap = snapshotCache ?: throw TransportException("not set up")
        val svc = serviceFor(snap, channel.service, channel.characteristic)
        requirePeripheral().write(charC(svc, Uuids.normalize(channel.characteristic)), bytes, if (withResponse) WriteType.WithResponse else WriteType.WithoutResponse)
    }

    override suspend fun read(channel: ChannelRef): ByteArray {
        val snap = snapshotCache ?: throw TransportException("not set up")
        val svc = serviceFor(snap, channel.service, channel.characteristic)
        val bytes = requirePeripheral().read(charC(svc, Uuids.normalize(channel.characteristic)))
        publish(Uuids.normalize(channel.characteristic), FrameKind.READ_RESPONSE, bytes)
        return bytes
    }

    override suspend fun snapshot(): GattSnapshot? = snapshotCache

    override suspend fun close() {
        val (sup, per) = synchronized(lock) {
            restart.onClose()
            val r = supervisor to peripheral
            supervisor = null; peripheral = null
            r
        }
        sup?.cancel()
        // Kable 0.46 (checked on the AAR's class signatures; no sources/docs in the cache): Peripheral is AutoCloseable and
        // exposes its own `scope`. close() is the documented way to release it (it also cancels that scope, which
        // disconnect() alone does not); a closed Peripheral cannot be reused, and open() builds a new one.
        runCatching { per?.disconnect() }
        runCatching { per?.close() }
        state.value = LinkState.Closed
    }
}
