package io.github.bearyjd.metrologie.drivers.android

import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.drivers.api.ChannelRef
import io.github.bearyjd.metrologie.drivers.api.GattSnapshot
import io.github.bearyjd.metrologie.drivers.api.LinkState
import io.github.bearyjd.metrologie.drivers.api.SetupPlan
import io.github.bearyjd.metrologie.drivers.api.StampClock
import io.github.bearyjd.metrologie.drivers.api.Transport
import io.github.bearyjd.metrologie.drivers.api.TransportException
import io.github.bearyjd.metrologie.drivers.decoders.KeyInput
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map

/**
 * Presents a key stream (normally [HidKeySink.keys]) as a [Transport] so the generic `DecodingInstrument` and the
 * recorder treat HID wedge like any other instrument: keys become `hid:key` frames (KEY_DOWN/KEY_UP) numbered per
 * session, stamped with the key's monotonic time and the clock's boot id and wall time. There is no link to manage:
 * the Bluetooth pairing happens in system settings, so [link] is Ready once opened.
 */
class HidKeyTransport(
    private val keys: Flow<KeyInput>,
    private val session: String,
    private val deviceId: InstrumentId?,
    private val clock: StampClock,
) : Transport {
    override val kind = TransportKind.BLE_HID_KEYS
    private val state = MutableStateFlow<LinkState>(LinkState.Idle)
    override val link: StateFlow<LinkState> get() = state
    private var seq = 1L

    override val inbound: Flow<RawFrame> = keys.map { k ->
        val now = clock.now()
        k.toRawFrame(session, seq++, deviceId, now.copy(bootNanos = k.timeNanos))
    }

    override suspend fun open(plan: SetupPlan) { state.value = LinkState.Ready }
    override suspend fun write(channel: ChannelRef, bytes: ByteArray, withResponse: Boolean) = throw TransportException("HID keys are read-only")
    override suspend fun read(channel: ChannelRef): ByteArray = throw TransportException("HID keys are read-only")
    override suspend fun snapshot(): GattSnapshot? = null
    override suspend fun close() { state.value = LinkState.Closed }
}
