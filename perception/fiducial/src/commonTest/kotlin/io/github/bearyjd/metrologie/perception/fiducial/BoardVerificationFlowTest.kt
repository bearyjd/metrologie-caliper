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
    private fun ready(r: StartResult) = assertIs<StartResult.Ready>(r).flow
    private val start = ready(BoardVerificationFlow.start(BoardLayout.PLACEHOLDER, 100.0, InstrumentId("caliper-1"), Uncertainty.placeholder(0.03, "caliper")))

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
        for ((text, p) in listOf("abc" to EntryProblem.NOT_A_NUMBER, "-3" to EntryProblem.NOT_POSITIVE, "0" to EntryProblem.NOT_POSITIVE)) {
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
        assertNull(done.lastRejection) // the final rejection lives in `finished` only, so the UI renders it once
        assertEquals(6, done.measuredCount) // readings kept
    }

    @Test fun redoClearsResult() {
        val f = fillAll(start, 1.0).finish()
        assertNotNull(f.calibration)
        val r = f.redo("scale-bar")
        assertNull(r.calibration)
        assertEquals("scale-bar", assertIs<VerificationStep.Measure>(r.step).target.id)
    }

    @Test fun repeatedOutlierTerminatesThenOffersAcceptAnywayOrStop() {
        val bad = mapOf("pitch-span-y" to 80.0 * 1.04)
        var f = fillAll(start, 0.995, bad).finish()
        for (n in 1..BoardVerificationFlow.MAX_OUTLIER_REASKS) {
            assertEquals(n, f.outlierReasks)
            assertEquals("pitch-span-y", assertIs<VerificationStep.Measure>(f.step).target.id)
            f = f.accept(80.0 * 1.04).finish()
        }
        // re-asks exhausted: no more clearing, a standing rejection
        assertEquals(BoardVerificationFlow.MAX_OUTLIER_REASKS, f.outlierReasks)
        assertTrue(f.canAcceptOutlier)
        assertIs<ScaleRejection.Outlier>(assertIs<ScaleResult.Rejected>(f.finished).reason)
        assertEquals(6, f.measuredCount)
        val accepted = f.acceptAnyway(anisotropyTol = 1.0) // the 4% reading also skews y vs x
        val c = assertNotNull(accepted.calibration)
        assertEquals(listOf("pitch-span-y"), c.acceptedOutliers)
        assertTrue(c.statusText.contains("Accepted despite"))
        val stopped = f.stop()
        assertNull(stopped.calibration); assertEquals(6, stopped.measuredCount)
        assertEquals(VerificationStep.ReadyToFinish, stopped.step)
    }

    @Test fun worstReadingIsFlaggedNotFirstInListOrder() {
        // 'scale-bar' (first) is mildly off, 'marker-side' (last) is far off: the far one must be the one re-asked.
        val f = fillAll(start, 1.0, mapOf("scale-bar" to 100.0 * 1.012, "marker-side" to 30.0 * 1.15)).finish()
        assertEquals("marker-side", assertIs<ScaleRejection.Outlier>(f.lastRejection).label)
    }

    @Test fun badlyMisprintedBoardIsEnterableFlaggedAndGivesReprintResult() {
        // 'fit to page' at 0.75: every reading is 25% off nominal; each must be accepted, flagged, and the result a clear reprint message.
        var f = start
        for (t in start.targets) f = f.accept(t.nominalMm * 0.75)
        assertEquals(6, f.farFromNominal.size)
        val c = assertNotNull(f.finish().calibration)
        assertTrue(abs(c.scale - 0.75) < 1e-12)
        assertTrue(c.statusText.contains("75.0% of nominal: reprint at 100%"), c.statusText)
    }

    @Test fun absurdScaleGivesReprintRejectionNotRefusalOfEntry() {
        var f = start
        for (t in start.targets) f = f.accept(t.nominalMm * 0.3)
        val rej = assertIs<ScaleRejection.ImplausibleScale>(assertIs<ScaleResult.Rejected>(f.finish().finished).reason)
        assertTrue(rej.text.contains("30.0% of nominal: reprint at 100%"), rej.text)
    }

    @Test fun rejectionKeepsReadingsAndRedoRecomputes() {
        var f = start
        for (t in start.targets) f = f.accept(t.nominalMm * if (t.axis == BoardAxis.X) 0.998 else 1.002)
        val done = f.finish()
        assertEquals(6, done.measuredCount)
        val redone = done.redo("board-height").accept(40.0 * 0 + start.targets[2].nominalMm * 0.998).finish()
        assertEquals(6, redone.measuredCount)
    }

    @Test fun typedReadingsCarryManualEntrySourceAndRawText() {
        val noInstrument = ready(BoardVerificationFlow.start(BoardLayout.PLACEHOLDER, 100.0, null, Uncertainty.placeholder(0.03, "typed reading (instrument not confirmed)")))
        var f = noInstrument
        val raw = listOf(" 99,50 ", "99.5", "99.5", "99.5", "99.5", "99.5")
        for (r in raw) f = assertIs<BoardVerificationFlow.Entry.Accepted>(f.submitText(r)).flow
        assertEquals("99,50", f.rawTexts["scale-bar"])
        val rs = f.targets.map { t -> ReferenceReading(t.id, t.axis, t.nominalMm, f.readings.getValue(t.id), f.instrument, f.uncertainty, f.source, f.rawTexts[t.id]) }
        assertTrue(rs.all { it.source == io.github.bearyjd.metrologie.core.model.ValueSource.MANUAL_ENTRY && it.instrument == null })
        val calib = assertNotNull(fillAll(noInstrument, 1.0).finish().calibration)
        assertTrue(calib.readings.all { it.source == io.github.bearyjd.metrologie.core.model.ValueSource.MANUAL_ENTRY && it.instrument == null && it.rawText == null })
        val typed = assertNotNull(run { var h = noInstrument; for (t in h.targets) h = assertIs<BoardVerificationFlow.Entry.Accepted>(h.submitText(BoardSvg.num(t.nominalMm))).flow; h.finish().calibration })
        assertTrue(typed.readings.all { it.rawText != null })
    }

    @Test fun savedStateRoundTripsAtEveryStage() {
        fun back(f: BoardVerificationFlow) = BoardVerificationFlow.restore(start, f.toSavedState())
        var f = start
        assertEquals(f, back(f))
        f = f.accept(99.5).accept(60.1); assertEquals(f, back(f))
        // after an outlier re-ask (reading cleared, reason and count kept)
        val reasked = fillAll(start, 0.995, mapOf("pitch-span-y" to 80.0 * 1.04)).finish()
        assertEquals(reasked, back(reasked))
        // exhausted outlier, accepted anyway, finished ok, anisotropic rejection
        var ex = reasked
        repeat(BoardVerificationFlow.MAX_OUTLIER_REASKS) { ex = ex.accept(80.0 * 1.04).finish() }
        assertEquals(ex, back(ex))
        val acc = ex.acceptAnyway(anisotropyTol = 1.0)
        assertEquals(acc.toSavedState(), back(acc).toSavedState())
        val ok = fillAll(start, 0.99).finish()
        assertEquals(ok.finished, back(ok).finished)
        // garbage restores to the fresh flow
        assertEquals(start, BoardVerificationFlow.restore(start, listOf("x")))
        assertEquals(start, BoardVerificationFlow.restore(start, listOf("bvf1", "0", "-", "", "", "", "1", "nope", "abc", "")))
    }

    @Test fun typedTextIsWhitelisted() {
        for (bad in listOf("99d", "99f", "0x1p3", "1e3", "NaN", "Infinity", "1_0", "9 9", "", ".", "-", "99.5mm", "١٢")) {
            assertEquals(EntryProblem.NOT_A_NUMBER, assertIs<BoardVerificationFlow.Entry.Refused>(start.submitText(bad)).problem, "'$bad'")
        }
        for ((good, v) in listOf("99.87" to 99.87, "99,87" to 99.87, " 100 " to 100.0, ".5" to 0.5, "99." to 99.0)) {
            assertEquals(v, assertIs<BoardVerificationFlow.Entry.Accepted>(start.submitText(good)).flow.readings["scale-bar"], good)
        }
        assertEquals(EntryProblem.NOT_POSITIVE, assertIs<BoardVerificationFlow.Entry.Refused>(start.submitText("-3")).problem)
    }

    @Test fun startRefusesBadInputsInsteadOfThrowing() {
        val u = Uncertainty.placeholder(0.03, "x")
        assertIs<StartResult.Refused>(BoardVerificationFlow.start(BoardLayout.PLACEHOLDER, 0.0, null, u))
        assertIs<StartResult.Refused>(BoardVerificationFlow.start(BoardLayout.PLACEHOLDER, Double.NaN, null, u))
        assertIs<StartResult.Refused>(BoardVerificationFlow.start(BoardLayout.PLACEHOLDER, 100.0, null, Uncertainty.placeholder(0.0, "x")))
        assertIs<StartResult.Refused>(BoardVerificationFlow.start(BoardLayout.PLACEHOLDER, 100.0, null, Uncertainty.placeholder(Double.NaN, "x")))
    }
}
