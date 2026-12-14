package io.github.bearyjd.metrologie.drivers.api

import io.github.bearyjd.metrologie.core.model.ClockStamp
import io.github.bearyjd.metrologie.core.model.FrameKind
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.RawFrame
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant

class TraceRecorderTest {
    private val mine = InstrumentId("descriptor-of-the-caliper")
    private val other = InstrumentId("descriptor-of-a-keyboard")
    private val address = "AA:BB:CC:12:34:56"
    private val name = "GR-CP 0042"
    private val serial = "SN998877"

    private fun frame(
        text: String = "1", device: InstrumentId = mine, kind: FrameKind = FrameKind.KEY_DOWN, ms: Long = 0,
        channel: String = "hid:key", bytes: ByteArray = text.encodeToByteArray(), meta: Map<String, String> = emptyMap(),
    ) = RawFrame(
        device, "ble-0011aabb-1796000000000", 77, channel, kind, Hex.encode(bytes),
        ClockStamp("boot-7", 5_000_000_000 + ms * 1_000_000, Instant.fromEpochMilliseconds(1_796_000_000_000 + ms)), meta,
    )

    private fun recording(max: Int = TraceRecorder.MAX_FRAMES) = TraceRecorder(max).also { it.start(mine) }

    private fun payload(frames: List<RawFrame>) = frames.joinToString("") { it.bytes.decodeToString() }

    @Test fun nothingIsRecordedBeforeStartOrAfterStop() {
        val r = TraceRecorder()
        r.record(frame("a"))
        r.start(mine)
        r.record(frame("b"))
        r.stop()
        r.record(frame("c"))
        assertEquals("b", payload(r.export().frames))
        assertFalse(r.state.value.recording)
    }

    @Test fun startDiscardsTheEarlierTrace() {
        val r = recording()
        r.record(frame("a"))
        r.start(mine)
        assertEquals(0, r.state.value.frameCount)
        assertEquals("", r.toJsonl())
    }

    @Test fun inputFromOtherDevicesIsDropped() {
        val r = recording()
        r.record(frame("x", device = other), listOf("Some keyboard"))
        r.record(frame("1"))
        r.record(frame("y", device = other))
        assertEquals("1", payload(r.export().frames))
    }

    @Test fun onlyKeysAndNotificationsAreKept() {
        val r = recording()
        FrameKind.entries.forEach { r.record(frame(it.name.take(1), kind = it, meta = mapOf("code" to "9"))) }
        assertEquals(
            setOf(FrameKind.KEY_DOWN, FrameKind.KEY_UP, FrameKind.NOTIFY, FrameKind.INDICATE),
            r.export().frames.map { it.kind }.toSet(),
        )
    }

    @Test fun aKeyReleaseWhosePressWasNotRecordedIsDropped() {
        val r = recording()
        r.record(frame("q", kind = FrameKind.KEY_UP, meta = mapOf("code" to "45")))
        r.record(frame("1", meta = mapOf("code" to "8")))
        r.record(frame("1", kind = FrameKind.KEY_UP, meta = mapOf("code" to "8")))
        assertEquals("11", payload(r.export().frames))
    }

    @Test fun identifiersNumberingAndTimesAreNeutral() {
        val r = recording()
        r.record(frame("1", ms = 1_000, meta = mapOf("dev" to name, "key" to "CHAR", "code" to "8", "scan" to "2", "x" to serial)), listOf(name))
        r.record(frame("2", ms = 1_600))
        val out = r.export().frames
        assertEquals(listOf(1L, 2L), out.map { it.seq })
        assertEquals(setOf("trace"), out.map { it.session }.toSet())
        assertEquals(setOf(TraceRecorder.NEUTRAL_ID), out.map { it.deviceId }.toSet())
        assertEquals(listOf(0L, 600_000_000L), out.map { it.stamp.bootNanos })
        assertEquals(listOf(0L, 600L), out.map { it.stamp.wall.toEpochMilliseconds() })
        assertEquals(setOf("trace"), out.map { it.stamp.bootId }.toSet())
        assertEquals(mapOf("key" to "CHAR", "code" to "8", "scan" to "2"), out.first().meta)
        val text = r.toJsonl()
        listOf(name, serial, mine.v, "boot-7", "1796000000000", "ble-0011aabb").forEach { assertFalse(it in text, "$it in $text") }
        assertEquals(out, RawFrameJsonl.decodeAll(text).frames)
    }

    @Test fun identifiersInPayloadBytesAreRemovedEvenWhenSplitAcrossFrames() {
        val r = recording()
        val ids = listOf(address, name, serial, "")
        fun notify(b: ByteArray) = r.record(frame(kind = FrameKind.NOTIFY, channel = "c1", bytes = b), ids)
        val mac = byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0x12, 0x34, 0x56)
        notify("12.34\r".encodeToByteArray())
        notify("id gr-cp ".encodeToByteArray()) // name split over two notifications, other case
        notify("0042\r".encodeToByteArray())
        notify(address.encodeToByteArray())
        notify("aabbcc123456".encodeToByteArray())
        notify(mac)
        notify(mac.reversedArray())
        notify("s=$serial".encodeToByteArray())
        notify("56.78\r".encodeToByteArray())
        val export = r.export()
        assertEquals("12.34\r56.78\r", payload(export.frames))
        assertEquals(7, export.leftOut)
        assertEquals(listOf(1L, 2L), export.frames.map { it.seq })
    }

    @Test fun anIdentifierTypedAsKeysIsRemoved() {
        val r = recording()
        "7".plus(serial).plus("8").forEach { r.record(frame(it.toString()), listOf(serial)) }
        assertEquals("78", payload(r.export().frames))
    }

    @Test fun theSizeCapStopsTheRecording() {
        val r = recording(max = 3)
        repeat(5) { r.record(frame("$it")) }
        assertEquals("012", payload(r.export().frames))
        assertTrue(r.state.value.full)
        assertFalse(r.state.value.recording)
        r.start(mine)
        assertFalse(r.state.value.full)
    }
}
