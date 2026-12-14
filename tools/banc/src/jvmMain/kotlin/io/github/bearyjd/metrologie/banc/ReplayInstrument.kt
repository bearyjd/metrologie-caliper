package io.github.bearyjd.metrologie.banc

import io.github.bearyjd.metrologie.core.model.DriverRef
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.drivers.api.ChannelRef
import io.github.bearyjd.metrologie.drivers.api.DecodingInstrument
import io.github.bearyjd.metrologie.drivers.api.GattSnapshot
import io.github.bearyjd.metrologie.drivers.api.Instrument
import io.github.bearyjd.metrologie.drivers.api.LinkState
import io.github.bearyjd.metrologie.drivers.api.RawFrameRecorder
import io.github.bearyjd.metrologie.drivers.api.SetupPlan
import io.github.bearyjd.metrologie.drivers.api.StampClock
import io.github.bearyjd.metrologie.drivers.api.Transport
import io.github.bearyjd.metrologie.drivers.api.TransportException
import io.github.bearyjd.metrologie.drivers.decoders.DriverRegistry
import io.github.bearyjd.metrologie.drivers.decoders.HidWedgeDecoder
import io.github.bearyjd.metrologie.session.InstrumentFactory
import io.github.bearyjd.metrologie.session.InstrumentOffer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * A replay transport fed one frame at a time, so that the run can choose the plan item before each reading.
 * (`ReplayTransport` emits a whole recording as soon as it is collected.)
 */
internal class FedTransport : Transport {
    override val kind: TransportKind = TransportKind.REPLAY
    private val state = MutableStateFlow<LinkState>(LinkState.Idle)
    override val link: StateFlow<LinkState> get() = state
    private val frames = Channel<RawFrame>(Channel.UNLIMITED)
    override val inbound: Flow<RawFrame> = frames.receiveAsFlow()

    fun feed(frame: RawFrame) { check(frames.trySend(frame).isSuccess) }

    override suspend fun open(plan: SetupPlan) { state.value = LinkState.Ready }
    override suspend fun write(channel: ChannelRef, bytes: ByteArray, withResponse: Boolean) {
        throw TransportException("replay transport is read-only")
    }
    override suspend fun read(channel: ChannelRef): ByteArray = throw TransportException("replay transport has no live reads")
    override suspend fun snapshot(): GattSnapshot? = null
    override suspend fun close() { state.value = LinkState.Closed }
}

/** The keyboard caliper of the app, with [FedTransport] in place of the Android key sink. */
internal class ReplayInstrumentFactory(
    private val transport: FedTransport,
    private val clock: StampClock,
) : InstrumentFactory {
    /** Named in every export, so that a replay says so next to each dimension. */
    val id = InstrumentId("synthetic-replay")

    /** Always synthetic: a trace file is not authenticated, so what it says is never a measurement. */
    override fun offers(): List<InstrumentOffer> =
        listOf(InstrumentOffer(id, "Replayed keyboard-type caliper", DRIVER, TransportKind.REPLAY, synthetic = true))

    override fun create(id: InstrumentId, recorder: RawFrameRecorder, scope: CoroutineScope): Instrument? {
        if (id != this.id) return null
        val entry = checkNotNull(DriverRegistry.default().entry(DRIVER))
        val decoder = HidWedgeDecoder()
        return DecodingInstrument(
            id, entry.type, DriverRef(entry.driverId, decoder.protocolId, decoder.version), transport, decoder, clock, scope,
            entry.capabilities, recorder,
        )
    }

    private companion object { const val DRIVER = "hid-wedge" }
}
