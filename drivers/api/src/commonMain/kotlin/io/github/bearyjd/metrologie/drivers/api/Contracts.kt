package io.github.bearyjd.metrologie.drivers.api

import io.github.bearyjd.metrologie.core.model.ClockStamp
import io.github.bearyjd.metrologie.core.model.DisplayFormat
import io.github.bearyjd.metrologie.core.model.DriverRef
import io.github.bearyjd.metrologie.core.model.InstrumentCapability
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.InstrumentSelfReport
import io.github.bearyjd.metrologie.core.model.InstrumentType
import io.github.bearyjd.metrologie.core.model.Quantity
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.core.model.RawFrameRef
import io.github.bearyjd.metrologie.core.model.TransportKind
import kotlin.reflect.KClass
import kotlin.time.Duration
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

// ---------------------------------------------------------------- link state

/** Connection lifecycle (BLUETOOTH_PROTOCOLS section 7). */
sealed interface LinkState {
    data object Idle : LinkState
    data object Connecting : LinkState
    data object Bonding : LinkState
    data object SettingUp : LinkState
    data object Ready : LinkState
    data class Reconnecting(val attempt: Int, val delayMs: Long) : LinkState
    data class Lost(val reason: String?) : LinkState
    data object Closed : LinkState
}

// ---------------------------------------------------------------- GATT shape (transport-neutral)

enum class GattProperty { READ, WRITE, WRITE_NO_RESPONSE, NOTIFY, INDICATE }

data class GattDescriptor(val uuid: String, val valueHex: String? = null)

data class GattCharacteristic(val uuid: String, val properties: Set<GattProperty>, val descriptors: List<GattDescriptor> = emptyList())

data class GattService(val uuid: String, val characteristics: List<GattCharacteristic>)

/** Services/characteristics/descriptors of a connected device, for fingerprinting and the inspector. */
data class GattSnapshot(val services: List<GattService>, val mtu: Int? = null, val bonded: Boolean? = null) {
    fun hasService(uuid: String): Boolean = services.any { it.uuid == Uuids.normalize(uuid) }
    fun hasCharacteristic(uuid: String): Boolean = characteristics().any { it.uuid == Uuids.normalize(uuid) }
    fun characteristics(): List<GattCharacteristic> = services.flatMap { it.characteristics }
    fun serviceOf(characteristic: String): String? =
        services.firstOrNull { s -> s.characteristics.any { it.uuid == Uuids.normalize(characteristic) } }?.uuid
}

// ---------------------------------------------------------------- setup plan

/** A characteristic addressed by service and UUID. */
data class ChannelRef(val service: String, val characteristic: String)

data class DescriptorRef(val service: String, val characteristic: String, val descriptor: String)

data class WriteStep(val channel: ChannelRef, val bytesHex: String, val withResponse: Boolean = false)

/** What a decoder wants done after connect: descriptor reads, plain reads, subscriptions, initial writes. */
data class SetupPlan(
    val descriptorReads: List<DescriptorRef> = emptyList(),
    val reads: List<ChannelRef> = emptyList(),
    val subscribe: List<ChannelRef> = emptyList(),
    val writes: List<WriteStep> = emptyList(),
    /** Normalized UUIDs of [subscribe] entries the device may legitimately lack; a missing one is skipped, not fatal. */
    val optionalSubscribe: Set<String> = emptySet(),
) {
    companion object { val EMPTY = SetupPlan() }
}

/** Outcome of checking a plan's subscriptions against the device's GATT table. */
data class SubscriptionCheck(val present: List<ChannelRef>, val skippedOptional: List<ChannelRef>, val missingRequired: List<ChannelRef>)

/** Splits [plan]'s subscriptions plus [extra] (always optional) by whether [gatt] has the characteristic. */
fun checkSubscriptions(plan: SetupPlan, gatt: GattSnapshot, extra: List<ChannelRef> = emptyList()): SubscriptionCheck {
    val present = ArrayList<ChannelRef>(); val skipped = ArrayList<ChannelRef>(); val missing = ArrayList<ChannelRef>()
    for (s in plan.subscribe + extra) {
        val ch = Uuids.normalize(s.characteristic)
        when {
            gatt.hasCharacteristic(ch) -> present += s
            ch in plan.optionalSubscribe || s in extra -> skipped += s
            else -> missing += s
        }
    }
    return SubscriptionCheck(present, skipped, missing)
}

// ---------------------------------------------------------------- transport

/**
 * Bytes in, bytes out; knows nothing about instruments (BLUETOOTH_PROTOCOLS section 7 principle 1).
 * Every inbound frame carries a monotonic [ClockStamp] taken at receipt.
 */
interface Transport {
    val kind: TransportKind
    val link: StateFlow<LinkState>

    /** Frames in receive order. Hot for live transports; cold and finite for replay. */
    val inbound: Flow<RawFrame>

    /** Connect and run [plan]; returns when the link is Ready or throws [TransportException]. */
    suspend fun open(plan: SetupPlan)
    suspend fun write(channel: ChannelRef, bytes: ByteArray, withResponse: Boolean = false)
    suspend fun read(channel: ChannelRef): ByteArray
    suspend fun snapshot(): GattSnapshot?
    suspend fun close()
}

class TransportException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** A failure retrying cannot fix (e.g. the device lacks a required characteristic): the reconnect loop stops at once. */
class TerminalTransportException(message: String, cause: Throwable? = null) : Exception(message, cause)

// ---------------------------------------------------------------- decoded events

enum class ReadingKind { LIVE, BUTTON, TRIGGERED, TYPED }

/** Measuring mode flag (Sylvac Parameters bits 1-0). [UNDEFINED] is 00, treated like normal by capture rules. */
enum class MeasureMode { UNDEFINED, MIN, MAX, DELTA }

enum class DiagLevel { INFO, WARN, ERROR }

sealed interface DecodedEvent {
    /**
     * One decoded reading in canonical units (mm or degrees). [value] is null when [valid] is false (the
     * instrument said "no valid reading"). [at] is the time attributed to the physical event: the frame stamp for
     * BLE, the arrival of the first key for HID bursts. [assumptions] lists anything not in-band (e.g. unit).
     */
    data class Reading(
        val kind: ReadingKind,
        val value: Quantity?,
        val valid: Boolean,
        val display: DisplayFormat?,
        val resolution: Quantity?,
        val mode: MeasureMode?,
        val rawText: String?,
        val at: ClockStamp,
        val frames: List<RawFrameRef>,
        val assumptions: List<String> = emptyList(),
    ) : DecodedEvent

    data class Status(
        val battery: Int? = null,
        val displayUnit: String? = null,
        val resolution: Quantity? = null,
        val mode: MeasureMode? = null,
        val selfReport: InstrumentSelfReport? = null,
    ) : DecodedEvent

    data class Identity(val manufacturer: String? = null, val model: String? = null, val serial: String? = null, val firmware: String? = null) : DecodedEvent

    /** Reassembled ASCII answer of a request/response channel (Sylvac SMS). */
    data class Response(val text: String, val frames: List<RawFrameRef>) : DecodedEvent

    /** Unparseable data is reported, never dropped and never thrown (the frame stays in the raw log). */
    data class Diagnostic(val level: DiagLevel, val message: String, val frame: RawFrameRef?) : DecodedEvent
}

data class Decoded<S>(val state: S, val events: List<DecodedEvent> = emptyList())

/**
 * Pure, deterministic decoder: same frames in the same order give the same events (replay determinism).
 * [decode] must never throw; malformed input becomes a [DecodedEvent.Diagnostic].
 */
interface ProtocolDecoder<S> {
    val protocolId: String
    val version: String
    fun setupPlan(gatt: GattSnapshot?): SetupPlan = SetupPlan.EMPTY
    fun initialState(): S
    fun decode(state: S, frame: RawFrame): Decoded<S>

    /** Time-driven step (e.g. the HID 400 ms silence rule). Default: nothing to do. */
    fun tick(state: S, now: ClockStamp): Decoded<S> = Decoded(state)
}

// ---------------------------------------------------------------- acquisition events

/** A decoded reading plus who produced it; what capabilities and the session layer consume. */
data class ReadingEvent(val reading: DecodedEvent.Reading, val instrument: InstrumentId, val driver: DriverRef) {
    val stamp: ClockStamp get() = reading.at
}

/** Everything an instrument emits, each with a monotonic receive stamp. */
sealed interface AcquisitionEvent {
    val stamp: ClockStamp

    /** The raw frame, emitted (and recorded) before decoding. */
    data class Frame(val frame: RawFrame) : AcquisitionEvent { override val stamp: ClockStamp get() = frame.stamp }

    data class Decoded(val instrument: InstrumentId, val driver: DriverRef, val event: DecodedEvent, override val stamp: ClockStamp) : AcquisitionEvent

    data class Link(val instrument: InstrumentId, val state: LinkState, override val stamp: ClockStamp) : AcquisitionEvent
}

// ---------------------------------------------------------------- capabilities

sealed interface Capability
interface LengthSource : Capability { val readings: Flow<ReadingEvent> }
interface AngleSource : Capability { val readings: Flow<ReadingEvent> }

/** Continuous values; feed them to the stable-reading detector (streaming drivers only). */
interface LiveStream : Capability { val live: Flow<ReadingEvent> }

/** Instrument-side confirm (data button). */
interface ButtonCapture : Capability { val presses: Flow<ReadingEvent> }
interface RemoteTrigger : Capability { suspend fun requestReading(timeout: Duration): ReadingEvent? }
interface Zeroable : Capability { suspend fun zero() }
enum class LengthUnit { MM, INCH }
interface UnitControl : Capability { suspend fun setUnit(unit: LengthUnit) }
interface BatteryReporting : Capability { val battery: StateFlow<Int?> }
interface CalibrationInfoSource : Capability { suspend fun calibration(): InstrumentSelfReport? }

data class InstrumentIdentity(val manufacturer: String? = null, val model: String? = null, val serial: String? = null, val firmware: String? = null, val label: String? = null)

data class InstrumentStatus(val link: LinkState = LinkState.Idle, val battery: Int? = null, val warnings: List<String> = emptyList())

interface Instrument {
    val id: InstrumentId
    val type: InstrumentType
    val driver: DriverRef
    val transportKind: TransportKind
    val identity: StateFlow<InstrumentIdentity>
    val status: StateFlow<InstrumentStatus>
    val capabilities: Set<InstrumentCapability>
    val events: Flow<AcquisitionEvent>
    fun <C : Capability> capability(kind: KClass<C>): C?
    suspend fun start()
    suspend fun close()
}

inline fun <reified C : Capability> Instrument.capability(): C? = capability(C::class)

// ---------------------------------------------------------------- recording

/** Append-only raw frame log; frames are written before decoding. No update or delete by design (I-1, I-2). */
interface RawFrameRecorder {
    suspend fun append(frame: RawFrame)
    suspend fun flush() {}
}

object NoopRecorder : RawFrameRecorder {
    override suspend fun append(frame: RawFrame) {}
}

class InMemoryRawFrameRecorder : RawFrameRecorder {
    private val list = ArrayList<RawFrame>()
    val frames: List<RawFrame> get() = list.toList()
    override suspend fun append(frame: RawFrame) { list.add(frame) }
}
