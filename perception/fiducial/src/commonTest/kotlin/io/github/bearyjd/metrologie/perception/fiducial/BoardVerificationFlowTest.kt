package io.github.bearyjd.metrologie.perception.fiducial

import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.Uncertainty
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BoardVerificationFlowTest {
    private val start = BoardVerificationFlow.start(BoardLayout.PLACEHOLDER, 100.0, InstrumentId("caliper-1"), Uncertainty.placeholder(0.03, "caliper"))

    private fun BoardVerificationFlow.accept(mm: Double, id: String? = null) = assertIs<BoardVerificationFlow.Entry.Accepted>(submit(mm, id)).flow
    private fun fillAll(f0: BoardVerificationFlow, scale: Double, override: Map<String, Double> = emptyMap()): BoardVerificationFlow {
        var f = f0
        for (t in f0.targets) f = f.accept(override[t.id] ?: (t.nominalMm * scale), t.id)
        return f
    }

    @Test fun sixTargetsInOrderAndGuidedNext() {
        assertEquals(6, start.targets.size)
        assertEquals(start.targets.map { it.id }.toSet().size, 6)
        var f = start
        for ((i, t) in start.targets.withIndex()) {
            val s = assertIs<VerificationStep.Measure>(f.step)
            assertEquals(t, s.target); assertEquals(i, s.index)
            f = f.accept(t.nominalMm * 0.99)
        }
        assertEquals(VerificationStep.ReadyToFinish, f.step)
    }

    @Test fun finishProducesCalibrationWithPreservedReadings() {
        val f = fillAll(start, 0.99).finish()
        val c = assertNotNull(f.calibration)
        assertTrue(abs(c.scale - 0.99) < 1e-12)
        assertEquals(6, c.readings.size)
        assertEquals(start.targets[0].nominalMm * 0.99, c.readings[0].measuredMm)
        assertTrue(c.isPlaceholder && !c.canSupportVerifiedClaim)
        assertIs<VerificationStep.Finished>(f.step)
    }

    @Test fun refusesBadEntriesAndLeavesStateUnchanged() {
        for ((text, p) in listOf("abc" to EntryProblem.NOT_A_NUMBER, "-3" to EntryProblem.NOT_POSITIVE, "0" to EntryProblem.NOT_POSITIVE, "5" to EntryProblem.IMPLAUSIBLE_FOR_TARGET)) {
            val r = assertIs<BoardVerificationFlow.Entry.Refused>(start.submitText(text))
            assertEquals(p, r.problem); assertEquals(start, r.flow)
        }
        assertEquals(EntryProblem.UNKNOWN_TARGET, assertIs<BoardVerificationFlow.Entry.Refused>(start.submit(10.0, "nope")).problem)
        assertEquals(99.9, assertIs<BoardVerificationFlow.Entry.Accepted>(start.submitText(" 99,9 ")).flow.readings["scale-bar"])
    }

    @Test fun finishBeforeAllMeasuredIsNoOp() {
        assertEquals(start, start.finish())
    }

    @Test fun outlierIsClearedAndRequested() {
        val f = fillAll(start, 0.995, mapOf("pitch-span-y" to 80.0 * 1.04)).finish()
        assertNull(f.calibration)
        assertIs<ScaleRejection.Outlier>(f.lastRejection)
        assertEquals("pitch-span-y", assertIs<VerificationStep.Measure>(f.step).target.id)
        val again = f.accept(80.0 * 0.995).finish()
        assertNotNull(again.calibration); assertNull(again.lastRejection)
    }

    @Test fun anisotropicPrintIsRejectedNotCleared() {
        var f = start
        for (t in start.targets) f = f.accept(t.nominalMm * if (t.axis == BoardAxis.X) 0.998 else 1.002)
        val done = f.finish()
        assertNull(done.calibration)
        assertIs<ScaleRejection.Anisotropic>(assertIs<ScaleResult.Rejected>(done.finished).reason)
    }

    @Test fun redoClearsResult() {
        val f = fillAll(start, 1.0).finish()
        assertNotNull(f.calibration)
        val r = f.redo("scale-bar")
        assertNull(r.calibration)
        assertEquals("scale-bar", assertIs<VerificationStep.Measure>(r.step).target.id)
    }
}
