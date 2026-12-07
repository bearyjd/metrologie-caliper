package io.github.bearyjd.metrologie.drivers.api

import io.github.bearyjd.metrologie.core.model.DriverRef
import io.github.bearyjd.metrologie.core.model.Dimension
import io.github.bearyjd.metrologie.core.model.InstrumentCapability
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.InstrumentType
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.core.model.TransportKind
import kotlin.reflect.KClass
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Derived capability views over a decoded-event stream; shared by [DecodingInstrument] and [FakeInstrument]. */
internal class CapabilityKit(private val events: Flow<AcquisitionEvent>, private val instrument: InstrumentId, private val driver: DriverRef) {
    private fun readings(pred: (DecodedEvent.Reading) -> Boolean): Flow<ReadingEvent> =
        events.filterIsInstance<AcquisitionEvent.Decoded>()
            .map { it.event }
            .filterIsInstance<DecodedEvent.Reading>()
            .filter { it.valid && it.value != null && pred(it) }
            .map { ReadingEvent(it, instrument, driver) }

    val length = object : LengthSource { override val readings = readings { it.value?.dimension == Dimension.LENGTH } }
    val angle = object : AngleSource { override val readings = readings { it.value?.dimension == Dimension.ANGLE } }
    val live = object : LiveStream { override val live = readings { it.kind == ReadingKind.LIVE } }
    val button = object : ButtonCapture {
        override val presses = readings { it.kind == ReadingKind.BUTTON || it.kind == ReadingKind.TRIGGERED }
    }

    fun forCapabilities(caps: Set<InstrumentCapability>): Map<KClass<out Capability>, Capability> = buildMap {
        if (InstrumentCapability.LENGTH_SOURCE in caps) put(LengthSource::class, length)
        if (InstrumentCapability.ANGLE_SOURCE in caps) put(AngleSource::class, angle)
        if (InstrumentCapability.LIVE_STREAM in caps) put(LiveStream::class, live)
        if (InstrumentCapability.BUTTON_CAPTURE in caps) put(ButtonCapture::class, button)
    }
}

/**
 * Glue for real drivers: Transport + pure ProtocolDecoder -> Instrument. Order of work per frame (rule: raw before
 * decoded): record, publish [AcquisitionEvent.Frame], decode, publish decoded events. Decoder exceptions (which
 * decoders must not throw) are caught and turned into diagnostics so the pipeline never dies on bad input.
 */
class DecodingInstrument<S>(
    override val id: InstrumentId,
    override val type: InstrumentType,
    override val driver: DriverRef,
    private val transport: Transport,
    private val decoder: ProtocolDecoder<S>,
    private val clock: StampClock,
    private val scope: CoroutineScope,
    override val capabilities: Set<InstrumentCapability>,
    private val recorder: RawFrameRecorder = NoopRecorder,
    /** 0 disables the tick job; HID wedge needs about 50-100 ms for the 400 ms silence rule. */
    private val tickIntervalMs: Long = 0,
    /** Extra capabilities needing the transport (zero, remote trigger...) supplied by the driver. */
    private val extraCapabilities: Map<KClass<out Capability>, Capability> = emptyMap(),
) : Instrument {
    override val transportKind: TransportKind get() = transport.kind
    private val bus = MutableSharedFlow<AcquisitionEvent>(extraBufferCapacity = 4096)
    override val events: SharedFlow<AcquisitionEvent> = bus.asSharedFlow()
    private val identityState = MutableStateFlow(InstrumentIdentity())
    private val statusState = MutableStateFlow(InstrumentStatus())
    override val identity: StateFlow<InstrumentIdentity> get() = identityState
    override val status: StateFlow<InstrumentStatus> get() = statusState
    private val caps = CapabilityKit(events, id, driver).forCapabilities(capabilities) + extraCapabilities
    private val mutex = Mutex()
    private var state: S = decoder.initialState()
    private val jobs = ArrayList<Job>()

    @Suppress("UNCHECKED_CAST")
    override fun <C : Capability> capability(kind: KClass<C>): C? = caps[kind] as C?

    override suspend fun start() {
        jobs += scope.launch(start = CoroutineStart.UNDISPATCHED) { transport.inbound.collect { handle(it) } }
        jobs += scope.launch(start = CoroutineStart.UNDISPATCHED) {
            transport.link.collect { l ->
                statusState.value = statusState.value.copy(link = l)
                bus.emit(AcquisitionEvent.Link(id, l, clock.now()))
            }
        }
        if (tickIntervalMs > 0) {
            jobs += scope.launch {
                while (true) {
                    delay(tickIntervalMs)
                    mutex.withLock { publish(runCatching { decoder.tick(state, clock.now()) }, clock.now()) }
                }
            }
        }
        transport.open(decoder.setupPlan(null))
    }

    override suspend fun close() {
        jobs.forEach { it.cancel() }
        jobs.clear()
        transport.close()
    }

    private suspend fun handle(frame: RawFrame) {
        recorder.append(frame)
        bus.emit(AcquisitionEvent.Frame(frame))
        mutex.withLock { publish(runCatching { decoder.decode(state, frame) }, frame.stamp) }
    }

    private suspend fun publish(result: Result<Decoded<S>>, stamp: io.github.bearyjd.metrologie.core.model.ClockStamp) {
        val d = result.getOrElse {
            Decoded(state, listOf(DecodedEvent.Diagnostic(DiagLevel.ERROR, "decoder threw: ${it.message}", null)))
        }
        state = d.state
        for (e in d.events) {
            when (e) {
                is DecodedEvent.Identity -> identityState.value = identityState.value.copy(
                    manufacturer = e.manufacturer ?: identityState.value.manufacturer, model = e.model ?: identityState.value.model,
                    serial = e.serial ?: identityState.value.serial, firmware = e.firmware ?: identityState.value.firmware,
                )
                is DecodedEvent.Status -> if (e.battery != null) statusState.value = statusState.value.copy(battery = e.battery)
                else -> {}
            }
            bus.emit(AcquisitionEvent.Decoded(id, driver, e, if (e is DecodedEvent.Reading) e.at else stamp))
        }
    }
}
