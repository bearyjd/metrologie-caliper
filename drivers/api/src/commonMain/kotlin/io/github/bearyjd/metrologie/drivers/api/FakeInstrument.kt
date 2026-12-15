package io.github.bearyjd.metrologie.drivers.api

import io.github.bearyjd.metrologie.core.model.Decimal
import io.github.bearyjd.metrologie.core.model.Dimension
import io.github.bearyjd.metrologie.core.model.DisplayFormat
import io.github.bearyjd.metrologie.core.model.DriverRef
import io.github.bearyjd.metrologie.core.model.FrameKind
import io.github.bearyjd.metrologie.core.model.InstrumentCapability
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.InstrumentType
import io.github.bearyjd.metrologie.core.model.Magnitude
import io.github.bearyjd.metrologie.core.model.Quantity
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.core.model.TransportKind
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.roundToLong
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.reflect.KClass
import kotlin.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

data class FakeConfig(
    /** Display resolution step in mm (exact). 0.01 mm by default. */
    val resolution: Decimal = Decimal(1, 2),
    /** Gaussian noise (standard deviation) added before quantising, in mm. */
    val noiseStdMm: Double = 0.0,
    val seed: Long = 1,
    val periodMs: Long = 100,
    val initialMm: Double = 0.0,
    val battery: Int = 87,
    val session: String = "sim-session",
    /** The unit the simulated display claims. Values are always mm; this only lets tests check that no screen mistakes one for the other. */
    val displayUnit: String = "mm",
)

/**
 * Simulator driver for UI development and tests. It behaves like a Sylvac-style streaming caliper: LIVE readings
 * (frames shaped like an SDS notification: int32 little-endian nanometres on `0x5020`) and BUTTON readings (ASCII on
 * SMS DataSend `0x5010`). Everything is seeded and driven by the supplied [StampClock], so runs are deterministic.
 * Readings are marked as simulated through the driver id `sim`; never persist them as instrument readings of a
 * real device.
 */
class FakeInstrument(
    override val id: InstrumentId = InstrumentId("sim-caliper"),
    override val type: InstrumentType = InstrumentType.CALIPER,
    private val clock: StampClock = ManualStampClock(),
    val config: FakeConfig = FakeConfig(),
) : Instrument {
    override val driver = DriverRef("sim", "sim.sds-like/1", "1")
    override val transportKind: TransportKind = TransportKind.SIMULATED
    override val capabilities: Set<InstrumentCapability> = setOf(
        InstrumentCapability.LENGTH_SOURCE, InstrumentCapability.LIVE_STREAM, InstrumentCapability.BUTTON_CAPTURE,
        InstrumentCapability.REMOTE_TRIGGER, InstrumentCapability.ZEROABLE, InstrumentCapability.BATTERY_REPORTING,
    )

    private val bus = MutableSharedFlow<AcquisitionEvent>(extraBufferCapacity = 8192)
    override val events: SharedFlow<AcquisitionEvent> = bus.asSharedFlow()
    private val identityState = MutableStateFlow(InstrumentIdentity("Simulated", "FakeInstrument", "SIM-0001", "1"))
    private val statusState = MutableStateFlow(InstrumentStatus(LinkState.Idle, config.battery))
    override val identity: StateFlow<InstrumentIdentity> get() = identityState
    override val status: StateFlow<InstrumentStatus> get() = statusState
    private val batteryState = MutableStateFlow<Int?>(config.battery)

    private val rng = Random(config.seed)
    private val sequencer = FrameSequencer(config.session, id, clock)
    private var trueMm = config.initialMm
    private var zeroOffsetMm = 0.0
    private var connected = false
    private val kit = CapabilityKit(events, id, driver)
    private val _frames = ArrayList<RawFrame>()

    /** Every frame this simulator has produced, in order (for golden/replay tests and the inspector). */
    val rawFrames: List<RawFrame> get() = _frames.toList()

    private val extra: Map<KClass<out Capability>, Capability> = mapOf(
        Zeroable::class to object : Zeroable { override suspend fun zero() { zeroOffsetMm = trueMm } },
        RemoteTrigger::class to object : RemoteTrigger {
            override suspend fun requestReading(timeout: Duration): ReadingEvent? =
                if (!connected) null else emitReading(ReadingKind.TRIGGERED)
        },
        BatteryReporting::class to object : BatteryReporting { override val battery: StateFlow<Int?> get() = batteryState },
    )
    private val caps = kit.forCapabilities(capabilities) + extra

    @Suppress("UNCHECKED_CAST")
    override fun <C : Capability> capability(kind: KClass<C>): C? = caps[kind] as C?

    override suspend fun start() { connect() }
    override suspend fun close() { setLink(LinkState.Closed); connected = false }

    // ---- scripting API (non-suspending so UI and tests can call it anywhere)

    /** Moves the "jaws". Quantised, noisy samples follow on the next [sample]. */
    fun setTrueValueMm(mm: Double) { trueMm = mm }

    fun connect() { connected = true; setLink(LinkState.Ready) }

    /** Simulates a link loss: no frames until [connect] again. */
    fun disconnect(reason: String = "simulated disconnect") { connected = false; setLink(LinkState.Lost(reason)) }

    /** One live sample (LIVE reading). Returns null while disconnected. */
    fun sample(): ReadingEvent? = if (connected) emitReading(ReadingKind.LIVE) else null

    /** Instrument data button: BUTTON reading. Returns null while disconnected. */
    fun pressButton(): ReadingEvent? = if (connected) emitReading(ReadingKind.BUTTON) else null

    /** Streams samples every [FakeConfig.periodMs] until cancelled. Use virtual time in tests. */
    fun startStreaming(scope: CoroutineScope): Job = scope.launch {
        while (true) { sample(); delay(config.periodMs) }
    }

    // ---- internals

    private fun setLink(s: LinkState) {
        statusState.value = statusState.value.copy(link = s)
        bus.tryEmit(AcquisitionEvent.Link(id, s, clock.now()))
    }

    private fun gaussian(): Double {
        val u1 = rng.nextDouble().coerceAtLeast(1e-12)
        val u2 = rng.nextDouble()
        return sqrt(-2.0 * ln(u1)) * cos(2.0 * PI * u2)
    }

    private fun emitReading(kind: ReadingKind): ReadingEvent {
        val res = config.resolution
        val raw = trueMm - zeroOffsetMm + (if (config.noiseStdMm > 0) gaussian() * config.noiseStdMm else 0.0)
        val counts = (raw / res.asDouble).roundToLong()
        val value = Decimal(counts * res.unscaled, res.scale)
        val stamp = clock.now()
        val frame = when (kind) {
            ReadingKind.BUTTON ->
                sequencer.next(Uuids.sylvacSms(0x5010), FrameKind.INDICATE, ascii(sylvacText(value)), stamp = stamp)
            else -> sequencer.next(Uuids.sig(0x5020), FrameKind.NOTIFY, int32le(nanometres(value)), stamp = stamp)
        }
        _frames += frame
        bus.tryEmit(AcquisitionEvent.Frame(frame))
        val reading = DecodedEvent.Reading(
            kind = kind, value = Quantity(Magnitude.Exact(value), Dimension.LENGTH), valid = true,
            display = DisplayFormat(config.displayUnit, res.scale), resolution = Quantity(Magnitude.Exact(res), Dimension.LENGTH),
            mode = MeasureMode.UNDEFINED, rawText = null, at = stamp, frames = listOf(frame.ref),
            assumptions = listOf("simulated"),
        )
        bus.tryEmit(AcquisitionEvent.Decoded(id, driver, reading, stamp))
        return ReadingEvent(reading, id, driver)
    }

    private fun nanometres(mm: Decimal): Long {
        // mm -> nm is x10^6; Decimal(u, s) -> u * 10^(6 - s) for s <= 6.
        val shift = 6 - mm.scale
        var u = mm.unscaled
        if (shift >= 0) repeat(shift) { u *= 10 } else repeat(-shift) { u /= 10 }
        return u
    }

    private fun int32le(v: Long): ByteArray {
        val i = v.coerceIn(Int.MIN_VALUE.toLong() + 1, Int.MAX_VALUE.toLong() - 1).toInt()
        return byteArrayOf(i.toByte(), (i shr 8).toByte(), (i shr 16).toByte(), (i shr 24).toByte())
    }

    /** `+001.234\r` style text (sign, at least three integer digits). */
    private fun sylvacText(v: Decimal): String {
        val s = v.toString()
        val neg = s.startsWith("-")
        val body = s.removePrefix("-")
        val intPart = body.substringBefore('.').padStart(3, '0')
        val frac = if (body.contains('.')) "." + body.substringAfter('.') else ""
        return (if (neg) "-" else "+") + intPart + frac + "\r"
    }

    private fun ascii(s: String): ByteArray = ByteArray(s.length) { s[it].code.toByte() }
}
