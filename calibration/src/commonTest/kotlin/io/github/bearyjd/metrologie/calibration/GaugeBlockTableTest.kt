package io.github.bearyjd.metrologie.calibration

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class GaugeBlockTableTest {
    private fun t(s: String) = TypedLength(s, s.toDouble(), s.substringAfter('.', "").length)
    private fun block(nominal: String, vararg r: String) = GaugeBlockReadings(t(nominal), r.map(::t))
    private val good = listOf(
        block("5", "5.01", "5.02", "5.01"), block("50", "50.01", "50.02", "50.02"), block("100", "100.02", "100.02", "100.03"),
    )

    private fun refused(blocks: List<GaugeBlockReadings>, res: String = "0.01", tol: Double = 0.001): String =
        assertIs<GaugeBlockOutcome.Refused>(GaugeBlockTable.evaluate(blocks, t(res), tol)).reasons.joinToString("; ")

    @Test fun aGoodTableIsTheExistingAnalysisOfTheSameReadings() {
        val s = assertIs<GaugeBlockOutcome.Accepted>(GaugeBlockTable.evaluate(good, t("0.01"), 0.001)).summary
        val rows = good.flatMap { b -> b.readings.map { CheckReading(b.nominal.mm, it.mm) } }
        val r = CaliperCheck.analyse(rows, 0.01, 0.001 / kotlin.math.sqrt(3.0)).single()
        assertEquals(r.fit!!.interceptMm, s.zeroOffsetMm)
        assertEquals(r.fit!!.slope * 1e6, s.scaleErrorPpm)
        assertEquals(r.pooledRepeatabilitySdMm, s.repeatabilitySdMm)
        assertEquals(r.expandedUncorrectedMm, s.expandedUncorrectedMm)
        assertTrue(s.expandedUncorrectedMm > s.maxBiasMm, "the uncorrected U holds the bias")
        assertEquals(9, s.readings); assertEquals(5.0, s.minMm); assertEquals(100.0, s.maxMm)
    }

    @Test fun tooFewReadingsOrBlocksAreRefused() {
        assertTrue("too few blocks" in refused(emptyList()))
        assertTrue("too few blocks" in refused(good.take(2)))
        assertTrue("too few readings of the 5 mm" in refused(listOf(block("5", "5.01", "5.02")) + good.drop(1)))
        assertTrue("twice" in refused(good + block("50.0", "50.01", "50.01", "50.01")))
        assertTrue("too close" in refused(listOf(block("5", "5.01", "5.02", "5.01"), block("6", "6.01", "6.02", "6.01"), block("7", "7.01", "7.02", "7.01"))))
    }

    @Test fun inconsistentReadingsAreRefused() {
        assertTrue("typing slip" in refused(good.drop(1) + block("5", "5.01", "5.01", "51.0")))
        assertTrue("differ by more" in refused(good.drop(1) + block("5", "5.00", "5.01", "5.12")))
        // Exactly the limit is still accepted: 0.10 mm is not "more than" 0.1 mm.
        assertIs<GaugeBlockOutcome.Accepted>(GaugeBlockTable.evaluate(good.drop(1) + block("5", "5.00", "5.01", "5.10"), t("0.01"), 0.001))
    }

    @Test fun blocksThatContradictEachOtherAreRefused() {
        fun same(n: String, r: String) = block(n, r, r, r)
        // One wrong row, in the middle and at either end; at an end it passes for a scale error with a small residual.
        for (t in listOf(
            listOf(same("5", "5.00"), same("50", "49.60"), same("100", "100.00")), listOf(same("5", "5.00"), same("50", "50.40"), same("100", "100.00")),
            listOf(same("5", "5.00"), same("50", "50.00"), same("100", "100.20")), listOf(same("5", "4.80"), same("50", "50.00"), same("100", "100.00")),
            listOf(same("5", "5.40"), same("50", "49.60"), same("100", "100.40")), listOf(same("5", "5.00"), same("50", "50.11"), same("100", "100.00")),
        )) assertTrue("contradict" in refused(t), t.toString())
        assertTrue("50 mm block: -0.4 mm" in refused(listOf(same("5", "5.00"), same("50", "49.60"), same("100", "100.00"))))
        // Exactly the limit is not a contradiction: 0.10 mm more at 100 mm than at 5 mm.
        assertIs<GaugeBlockOutcome.Accepted>(GaugeBlockTable.evaluate(listOf(same("5", "5.00"), same("50", "50.05"), same("100", "100.10")), t("0.01"), 0.001))
    }

    @Test fun anUncertaintyTooLargeToCrossCheckThePartIsRefusedEvenIfTheBlocksAgree() {
        fun offset(o: String) = listOf("5", "50", "100").map { n -> block(n, "$n.$o", "$n.$o", "$n.$o") }
        assertTrue("too large" in refused(offset("30")))
        assertTrue("too large" in refused(offset("20")), "the bias alone uses up the limit")
        val s = assertIs<GaugeBlockOutcome.Accepted>(GaugeBlockTable.evaluate(offset("15"), t("0.01"), 0.001)).summary
        assertTrue(s.expandedUncorrectedMm in 0.15..GaugeBlockLimits.MAX_EXPANDED_MM)
    }

    @Test fun theStatedStepMustFitTheReadings() {
        assertTrue("whole number" in refused(good, res = "0.05"))
        assertTrue("decimals" in refused(good, res = "0.001"))
        assertTrue("display step" in refused(good, res = "0"))
    }

    @Test fun theBlockToleranceIsRequired() {
        assertTrue("tolerance" in refused(good, tol = 0.0))
        assertTrue("tolerance" in refused(good, tol = Double.NaN))
    }
}
