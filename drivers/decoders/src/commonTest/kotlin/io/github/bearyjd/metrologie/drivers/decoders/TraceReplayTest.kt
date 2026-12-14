package io.github.bearyjd.metrologie.drivers.decoders

import io.github.bearyjd.metrologie.core.model.ClockStamp
import io.github.bearyjd.metrologie.core.model.FrameKind
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.drivers.api.DecodedEvent
import io.github.bearyjd.metrologie.drivers.api.Hex
import io.github.bearyjd.metrologie.drivers.api.ManualStampClock
import io.github.bearyjd.metrologie.drivers.api.RawFrameJsonl
import io.github.bearyjd.metrologie.drivers.api.TraceRecorder
import io.github.bearyjd.metrologie.drivers.api.decodeRecording
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The key strings are those seen on one caliper (docs/results/2026-12-11-gemred-hid.md); their codes and timing are invented. */
class TraceReplayTest {
    private val source = InstrumentId("descriptor-1")
    private val clock = ManualStampClock()

    private fun press(recorder: TraceRecorder, kind: KeyKind, char: Char?) {
        for (down in listOf(true, false)) {
            clock.advanceMs(20)
            val key = KeyInput(kind, char, clock.now().bootNanos, rawCode = char?.code ?: 66, device = "GR-CP caliper", down = down)
            recorder.record(key.toRawFrame("live", 0, source, clock.now()), listOf("GR-CP caliper"))
        }
    }

    private fun type(recorder: TraceRecorder, reading: String) {
        clock.advanceMs(2_000)
        reading.forEach { press(recorder, KeyKind.CHAR, it) }
        press(recorder, KeyKind.ENTER, null)
    }

    private val typed = listOf("0.00", "25.00", "100.00", "-14.54", "3.9370")

    private fun recorded(): TraceRecorder = TraceRecorder(PublicTracePolicy).also { r ->
        r.start(source, clock.now().bootNanos)
        typed.forEach { type(r, it) }
        r.stop()
    }

    @Test fun anExportedTraceReplaysToTheSameReadings() {
        val parsed = RawFrameJsonl.decodeAll(recorded().toJsonl())
        assertTrue(parsed.errors.isEmpty(), parsed.errors.toString())
        val events = HidWedgeDecoder().decodeRecording(parsed.frames)
        assertEquals(listOf("0.00", "25.00", "100.00", "-14.54"), events.filterIsInstance<DecodedEvent.Reading>().map { it.rawText })
        // The inch press is refused on replay exactly as it is live.
        assertEquals(1, events.filterIsInstance<DecodedEvent.Diagnostic>().count { "3.9370" in it.message })
    }

    @Test fun aBurstEndedBySilenceReplaysAsTheLiveTimerFlushedIt() {
        val r = TraceRecorder(PublicTracePolicy).also { it.start(source, clock.now().bootNanos) }
        "12.34".forEach { press(r, KeyKind.CHAR, it) }
        r.stop() // before the silence rule has had time to fire
        val live = HidWedgeDecoder()
        var state = live.initialState()
        val events = ArrayList<DecodedEvent>()
        for (f in r.export().frames) live.decode(state, f).let { state = it.state; events += it.events }
        events += live.tick(state, clock.now().copy(bootId = "trace", bootNanos = 10_000_000_000)).events
        val replayed = HidWedgeDecoder().decodeRecording(r.export().frames)
        assertEquals(1, replayed.size)
        assertEquals(events, replayed)
    }

    @Test fun previewShowsTheTypedTextOfTheExport() {
        val r = recorded()
        clock.advanceMs(100)
        press(r, KeyKind.CHAR, 'z') // after stop: not part of the trace
        assertEquals(typed.map { "$it [Enter]" }, TracePreview.lines(r.export().frames).map { it.substringAfter("ms  ") })
    }

    @Test fun previewShowsUnterminatedKeysAndNotificationBytes() {
        val stamp = ClockStamp("trace", 0, clock.now().wall)
        fun key(kind: KeyKind, char: Char?) = KeyInput(kind, char, 0).toRawFrame("trace", 1, source, stamp)
        val notify = RawFrame(source, "trace", 3, "c1b20002-caaf-6d0e-4c33-7dae30052840", FrameKind.NOTIFY, Hex.encode("1.5\r".encodeToByteArray()), stamp)
        assertEquals(
            listOf("+0 ms  [F24]7", "+0 ms  c1b20002  312e350d  1.5\\r"),
            TracePreview.lines(listOf(key(KeyKind.F24, null), key(KeyKind.CHAR, '7'), notify)),
        )
    }
}
