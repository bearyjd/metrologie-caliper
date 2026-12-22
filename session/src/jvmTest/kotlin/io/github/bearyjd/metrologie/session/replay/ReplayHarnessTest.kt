package io.github.bearyjd.metrologie.session.replay

import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.FrameKind
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.core.model.RawFrameRef
import io.github.bearyjd.metrologie.drivers.api.Hex
import io.github.bearyjd.metrologie.drivers.api.RawFrameJsonl
import io.github.bearyjd.metrologie.drivers.decoders.Sylvac
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.test.runTest

/** Every log used here is SYNTHETIC (resources/replay/README.md). */
class ReplayHarnessTest {
    private val spec = ReplaySpec("plate_rect_holes", mapOf("nx" to 2, "ny" to 2))
    private val retakeRef = RawFrameRef("synthetic-plate-2x2-retake", 3)
    private val retakeSpec = spec.copy(decisions = mapOf(retakeRef to ReplayDecision.RETAKE))

    private fun log(name: String) = javaClass.getResource("/replay/synthetic-$name.jsonl")!!.readText()

    /** Parameters, readings and problems alone: without the frame digest and the text copied straight from the frames. */
    private fun ReplayOutcome.results() = copy(readings = readings.map { it.copy(rawText = null) }, framesSha256 = "")

    @Test fun plateSessionReplayedTwiceIsIdentical() = runTest {
        for ((name, s) in listOf("plate-2x2" to spec, "plate-2x2-retake" to retakeSpec)) {
            val first = replayLog(log(name), s)
            assertEquals(first, replayLog(log(name), s), name)
            assertEquals(emptyList(), first.problems, name)
            assertTrue(first.synthetic, "a replayed synthetic log marks the project synthetic (I-14)")
            assertEquals(ModelStatus.DETERMINED_UNVERIFIED, first.status)
            assertTrue(first.parameters.isNotEmpty() && first.parameters.all { it.determined }, name)
            assertTrue(abs(first.parameters.single { it.name == "d" }.valueMm - 5.03) < 0.05)
            assertEquals(RawFrameJsonl.decodeAll(log(name)).frames.map { listOf(it.ref) }, first.readings.map { it.frames })
            assertTrue(first.readings.all { it.placeholder })
        }
    }

    @Test fun theRetakenReadingIsKeptAndDoesNotReachTheParameters() = runTest {
        val clean = replayLog(log("plate-2x2"), spec)
        val retaken = replayLog(log("plate-2x2-retake"), retakeSpec)
        assertEquals("4.42", retaken.readings.single { it.confirmation == Confirmation.REJECTED }.value)
        assertEquals(clean.parameters.map { it.name }, retaken.parameters.map { it.name })
        clean.parameters.zip(retaken.parameters).forEach { (a, b) -> assertTrue(abs(a.valueMm - b.valueMm) < 1e-9, "${a.name}: $a $b") }
    }

    @Test fun aLogReplayedWithoutItsDecisionsIsNotSilent() = runTest {
        assertNotEquals(emptyList(), replayLog(log("plate-2x2-retake"), spec).problems)
        val absent = spec.copy(decisions = mapOf(RawFrameRef("synthetic-plate-2x2", 99) to ReplayDecision.RETAKE))
        assertTrue(replayLog(log("plate-2x2"), absent).problems.single().contains("completed no capture"))
    }

    /** One bit of every raw byte of the button-only log: parameters, readings or problems differ, or nothing is produced. */
    @Test fun anyChangedRawByteChangesOrFailsTheResult() = runTest(timeout = 5.minutes) {
        val frames = RawFrameJsonl.decodeAll(log("plate-2x2")).frames
        val clean = replayLog(log("plate-2x2"), spec).results()
        var changed = 0
        for ((i, frame) in frames.withIndex()) {
            for (byte in 0 until frame.bytesHex.length / 2) {
                val bytes = Hex.decode(frame.bytesHex)!!
                bytes[byte] = (bytes[byte].toInt() xor 1).toByte()
                val edited: List<RawFrame> = frames.toMutableList().also { it[i] = frame.copy(bytesHex = Hex.encode(bytes)) }
                val outcome = try { replayLog(RawFrameJsonl.encodeAll(edited), spec).results() } catch (e: ReplayRefused) { null }
                assertNotEquals(clean, outcome, "frame ${frame.seq}, byte $byte")
                changed++
            }
        }
        assertEquals(frames.sumOf { it.bytesHex.length / 2 }, changed)
    }

    /** Some changed bytes leave parameters and readings alone; the frame digest still tells the logs apart. */
    @Test fun aChangeTheSessionAbsorbsStillChangesTheOutcome() = runTest {
        val frames = RawFrameJsonl.decodeAll(log("plate-2x2")).frames
        // One SYNTHETIC live notification (value 0, in the zero band, so never captured) ahead of the button frames.
        val live = frames.first().let {
            it.copy(session = "synthetic-live", channel = Sylvac.SDS_MEASUREMENT, kind = FrameKind.NOTIFY, bytesHex = "00000000",
                stamp = it.stamp.copy(bootNanos = it.stamp.bootNanos - 500_000_000))
        }
        suspend fun replay(f: List<RawFrame>) = replayLog(RawFrameJsonl.encodeAll(f), spec)
        val clean = replay(listOf(live) + frames)
        assertEquals(emptyList(), clean.problems)
        // 1 nm on the live sample.
        val nudged = replay(listOf(live.copy(bytesHex = "01000000")) + frames)
        assertEquals(clean.results(), nudged.results())
        assertNotEquals(clean.framesSha256, nudged.framesSha256)
        // A space for the leading '+' of a button frame: the same number.
        val spaced = replay(listOf(live, frames.first().copy(bytesHex = "20" + frames.first().bytesHex.drop(2))) + frames.drop(1))
        assertEquals(clean.results(), spaced.results())
        assertNotEquals(clean.framesSha256, spaced.framesSha256)
    }

    @Test fun framesThatGiveNothingAreReported() = runTest {
        val frames = RawFrameJsonl.decodeAll(log("plate-2x2")).frames
        suspend fun problemsWithLast(edit: (RawFrame) -> RawFrame) =
            replayLog(RawFrameJsonl.encodeAll(frames + edit(frames.last().copy(seq = 100))), spec).problems
        val cases = mapOf<String, (RawFrame) -> RawFrame>(
            "unhandled channel" to { it.copy(channel = "hid") },
            "empty payload" to { it.copy(bytesHex = "") },
            "gave no reading" to { it.copy(bytesHex = it.bytesHex.dropLast(2)) },
            "is not a reading" to { it.copy(channel = Sylvac.SMS_RESPONSE) },
        )
        for ((expected, edit) in cases) {
            val problems = problemsWithLast(edit)
            assertTrue(problems.any { expected in it }, "$expected: $problems")
        }
    }

    @Test fun aLogThatGivesNoReadingIsRefused() = runTest {
        val frames = RawFrameJsonl.decodeAll(log("plate-2x2")).frames
        for (bad in listOf(frames.map { it.copy(channel = "hid") }, frames.map { it.copy(bytesHex = "") })) {
            assertFailsWith<ReplayRefused> { replayLog(RawFrameJsonl.encodeAll(bad), spec) }
        }
    }

    @Test fun aDamagedLogFails() = runTest {
        val text = log("plate-2x2")
        val lines = text.trim().lines()
        for (bad in listOf("", text.dropLast(20), text + lines.first() + "\n", text.replace("synthetic-caliper\",\"session\":\"synthetic-plate-2x2\",\"seq\":2,", "other\",\"session\":\"synthetic-plate-2x2\",\"seq\":2,"))) {
            assertFailsWith<ReplayRefused> { replayLog(bad, spec) }
        }
        val notHex = text.replaceFirst("\"bytesHex\":\"2b", "\"bytesHex\":\"zz")
        assertNotEquals(emptyList(), replayLog(notHex, spec).problems)
    }
}
