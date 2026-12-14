package io.github.bearyjd.metrologie.drivers.decoders

import io.github.bearyjd.metrologie.core.model.FrameKind
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.drivers.api.DecodedEvent
import io.github.bearyjd.metrologie.drivers.api.ManualStampClock
import io.github.bearyjd.metrologie.drivers.api.TraceRecorder
import io.github.bearyjd.metrologie.drivers.api.Uuids
import io.github.bearyjd.metrologie.drivers.api.bytes
import io.github.bearyjd.metrologie.drivers.api.decodeRecording
import io.github.bearyjd.metrologie.drivers.api.descriptorChannel
import kotlin.test.Test
import kotlin.test.assertEquals

class PublicTracePolicyTest {
    private val source = InstrumentId("ble-0011")
    private val clock = ManualStampClock()
    private var seq = 0L

    private fun frame(channel: String, kind: FrameKind, vararg bytes: Int): RawFrame {
        clock.advanceMs(100)
        return RawFrame(source, "s", ++seq, channel, kind, bytes.joinToString("") { it.toString(16).padStart(2, '0') }, clock.now())
    }

    private fun text(channel: String, value: String) = frame(channel, FrameKind.NOTIFY, *IntArray(value.length) { value[it].code })

    /** Exponent -6 and inch display: neither is what the decoder assumes without the setup reads. */
    private val setup by lazy {
        listOf(
            frame(descriptorChannel(Sylvac.SDS_MEASUREMENT), FrameKind.DESCRIPTOR_READ, 0x10, 0xfa, 0x01, 0x27, 0x01, 0, 0),
            frame(Sylvac.SDS_PARAMETERS, FrameKind.READ_RESPONSE, 0x00, 0x22),
        )
    }

    private fun readings(events: List<DecodedEvent>) = events.filterIsInstance<DecodedEvent.Reading>()
        .map { listOf(it.value, it.display, it.resolution, it.mode, it.assumptions) }

    @Test fun aBleTraceReplaysToTheLiveReadingsOfANonDefaultConfiguration() {
        val recorder = TraceRecorder(PublicTracePolicy)
        setup.forEach { recorder.record(it) }
        clock.advanceMs(60_000)
        recorder.start(source, clock.now().bootNanos)
        val after = listOf(frame(Sylvac.SDS_MEASUREMENT, FrameKind.NOTIFY, 0x10, 0x27, 0, 0), text(Sylvac.SMS_DATA, "0.3937\r"))
        after.forEach { recorder.record(it) }
        val live = readings(SylvacSdsDecoder().decodeRecording(setup + after))
        assertEquals(2, live.size)
        assertEquals(live, readings(SylvacSdsDecoder().decodeRecording(recorder.export().frames)))
    }

    @Test fun identityAndUnclassifiedChannelsAreNeverExported() {
        val recorder = TraceRecorder(PublicTracePolicy).also { it.start(source, 0) }
        val rejected = listOf(
            frame(Sylvac.DIS_SERIAL, FrameKind.READ_RESPONSE, 0x39, 0x39),
            frame(Sylvac.DIS_SERIAL, FrameKind.NOTIFY, 0x39, 0x39),
            text(Sylvac.SMS_RESPONSE, "998877\r"),
            text(Uuids.sig(0x2a00), "Caliper"),
            text("0000abcd-1111-2222-3333-444455556666", "12.34"),
            text(Sylvac.SMS_DATA, "SN998877\r"),
            frame(Sylvac.SDS_MEASUREMENT, FrameKind.NOTIFY, 0x39, 0x39, 0x38, 0x38, 0x37),
            frame(Sylvac.SDS_PARAMETERS, FrameKind.NOTIFY, 0x39, 0x39, 0x38),
        )
        rejected.forEach { recorder.record(it) }
        assertEquals(emptyList(), recorder.export().frames.map { it.bytes.decodeToString() })
        assertEquals(rejected.size, recorder.export().leftOut)
    }
}
