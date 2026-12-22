package io.github.bearyjd.metrologie.calibration

import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GaugeRrTest {
    private fun cell(part: String, session: String, vararg v: Double) = v.map { GaugeReading(part, session, it) }

    /** 2 parts x 2 sessions x 2 repeats, small enough to work by hand. */
    private val hand = cell("A", "1", 10.00, 10.02) + cell("A", "2", 10.03, 10.05) +
        cell("B", "1", 10.10, 10.12) + cell("B", "2", 10.11, 10.13)

    private fun refused(data: List<GaugeReading>): String = assertNotNull(assertFailsWith<IllegalArgumentException> { GaugeRr.analyse(data) }.message)

    @Test fun matchesTheHandComputedExample() {
        // Cell means A1 10.01, A2 10.04, B1 10.11, B2 10.12. Part means 10.025, 10.115. Session means 10.06, 10.08. Grand 10.07.
        // SS part = 4 * 2 * 0.045^2 = 0.0162 (1 df). SS session = 4 * 2 * 0.01^2 = 0.0008 (1 df).
        // SS interaction = 2 * 4 * 0.005^2 = 0.0002 (1 df). SS repeatability = 8 * 0.01^2 = 0.0008 (4 df).
        val r = GaugeRr.analyse(hand, toleranceMm = 0.2)
        assertEquals(0.0162, r.meanSquares.part, 1e-12)
        assertEquals(0.0008, assertNotNull(r.meanSquares.session), 1e-12)
        assertEquals(0.0002, assertNotNull(r.meanSquares.interaction), 1e-12)
        assertEquals(0.0002, r.meanSquares.repeatability, 1e-12)
        // repeatability 0.0002; interaction (0.0002 - 0.0002) / 2 = 0; session (0.0008 - 0.0002) / 4 = 0.00015;
        // part (0.0162 - 0.0002) / 4 = 0.004; GRR = 0.00035; total = 0.00435.
        assertEquals(0.00015, assertNotNull(r.variance.session), 1e-12)
        assertEquals(0.0, assertNotNull(r.variance.interaction), 1e-12)
        assertEquals(0.004, r.variance.part, 1e-12)
        assertEquals(0.00035, r.variance.gaugeRr, 1e-12)
        assertEquals(100 * sqrt(7.0 / 87.0), r.percentGrr, 1e-9) // 28.37 %
        assertEquals(100 * 6 * sqrt(0.00035) / 0.2, assertNotNull(r.percentTolerance), 1e-9)
        assertEquals(4, r.ndc) // sqrt(2 * 0.004 / 0.00035) = 4.78
        val reversed = GaugeRr.analyse(hand.reversed(), toleranceMm = 0.2)
        assertEquals(r.variance.gaugeRr, reversed.variance.gaugeRr, 1e-12)
        assertEquals(r.ndc, reversed.ndc)
    }

    @Test fun matchesThePublishedMinitabExample() {
        // https://blog.minitab.com/en/crossed-gage-rr-how-are-the-variance-components-calculated (accessed 2026-12-22):
        // 10 parts x 3 operators x 3 replicates, mean squares and results as printed there. It pools the interaction (p = 0.974);
        // passing the repeatability mean square as the interaction mean square gives the same reduced-model arithmetic.
        val r = GaugeRr.fromMeanSquares(GaugeMeanSquares(part = 9.81799, session = 1.58363, interaction = 0.03997, repeatability = 0.03997), 10, 3, 3)
        assertEquals(0.03997, r.variance.repeatability, 1e-7)
        assertEquals(0.0514553, assertNotNull(r.variance.reproducibility), 1e-7)
        assertEquals(0.0914253, r.variance.gaugeRr, 1e-7)
        assertEquals(1.08645, r.variance.part, 1e-5)
        assertEquals(1.17788, r.variance.total, 1e-5)
        assertEquals(27.86, r.percentGrr, 0.005)
        assertEquals(18.4211, 100 * sqrt(r.variance.repeatability / r.variance.total), 1e-3)
        assertEquals(4, r.ndc)
    }

    @Test fun matchesAHandComputedExampleWithInteractionAndUnequalCounts() {
        // 4 parts x 3 sessions x 2 repeats (all three counts differ). Cell mean = 10 + part + session + 0.03 * u * w, readings
        // at cell mean -0.01 and +0.01. Each set of effects sums to zero, so each sum of squares is read off its own effects.
        val part = listOf(-0.15, -0.05, 0.05, 0.15)
        val session = listOf(-0.03, 0.0, 0.03)
        val u = listOf(1, -1, -1, 1)
        val w = listOf(1, 0, -1)
        val data = part.indices.flatMap { i ->
            session.indices.flatMap { j ->
                val m = 10.0 + part[i] + session[j] + 0.03 * u[i] * w[j]
                cell("P$i", "$j", m - 0.01, m + 0.01)
            }
        }
        // SS part = 3 * 2 * 0.05 = 0.3 (3 df). SS session = 4 * 2 * 0.0018 = 0.0144 (2 df).
        // SS interaction = 2 * 8 * 0.03^2 = 0.0144 (6 df). SS repeatability = 24 * 0.01^2 = 0.0024 (12 df).
        val r = GaugeRr.analyse(data)
        assertEquals(0.1, r.meanSquares.part, 1e-12)
        assertEquals(0.0072, assertNotNull(r.meanSquares.session), 1e-12)
        assertEquals(0.0024, assertNotNull(r.meanSquares.interaction), 1e-12)
        assertEquals(0.0002, r.meanSquares.repeatability, 1e-12)
        // interaction (0.0024 - 0.0002) / 2 = 0.0011; session (0.0072 - 0.0024) / 8 = 0.0006;
        // part (0.1 - 0.0024) / 6 = 0.0976 / 6; GRR = 0.0002 + 0.0006 + 0.0011 = 0.0019; total = 0.109 / 6.
        assertEquals(0.0006, assertNotNull(r.variance.session), 1e-12)
        assertEquals(0.0011, assertNotNull(r.variance.interaction), 1e-12)
        assertEquals(0.0976 / 6, r.variance.part, 1e-12)
        assertEquals(0.0019, r.variance.gaugeRr, 1e-12)
        assertEquals(100 * sqrt(57.0 / 545.0), r.percentGrr, 1e-9) // 32.34 %
        assertEquals(4, r.ndc) // sqrt(2 * (0.0976 / 6) / 0.0019) = 4.14
    }

    @Test fun negativeComponentEstimatesAreReportedAsZero() {
        // Mean squares chosen so that all three differences are negative.
        val v = GaugeRr.fromMeanSquares(GaugeMeanSquares(part = 0.0001, session = 0.0001, interaction = 0.0004, repeatability = 0.0009), 4, 3, 2).variance
        assertEquals(0.0, v.session)
        assertEquals(0.0, v.interaction)
        assertEquals(0.0, v.part)
        assertEquals(0.0009, v.gaugeRr, 1e-12)
    }

    @Test fun oneSessionReportsReproducibilityAsNotMeasured() {
        val r = GaugeRr.analyse(cell("A", "1", 10.00, 10.02) + cell("B", "1", 10.10, 10.12))
        assertNull(r.variance.reproducibility)
        assertNull(r.meanSquares.session)
        assertEquals(0.0002, r.variance.gaugeRr, 1e-12)
        assertEquals(0.0049, r.variance.part, 1e-12) // MS part = 2 * 2 * 0.05^2 / 1 = 0.01; (0.01 - 0.0002) / 2
        val text = GaugeRrReport.render(r)
        assertTrue("not measured (needs at least two sessions)" in text && "one session only" in text, text)
    }

    @Test fun noPartVariationGivesOneCategoryNotZero() {
        val r = GaugeRr.analyse(cell("A", "1", 10.00, 10.02) + cell("B", "1", 10.00, 10.02))
        assertEquals(0.0, r.variance.part)
        assertEquals(100.0, r.percentGrr, 1e-9)
        assertEquals(1, r.ndc)
    }

    @Test fun degenerateInputIsRefusedWithAMessage() {
        assertTrue("only one part (A)" in refused(cell("A", "1", 10.0, 10.1)))
        assertTrue("zero gauge variance" in refused(cell("A", "1", 10.01, 10.01, 10.01) + cell("B", "1", 20.02, 20.02, 20.02)))
        assertTrue("zero gauge variance" in refused(cell("A", "1", 10.0, 10.0) + cell("B", "1", 10.0, 10.0)))
        assertEquals("missing cell: part B has no reading in session 2", refused(hand.filterNot { it.part == "B" && it.session == "2" }))
        assertTrue("part B in session 2 has 1 reading(s), others have 2" in refused(hand.dropLast(1)))
        assertTrue("at least 2 readings" in refused(cell("A", "1", 10.0) + cell("B", "1", 11.0)))
        assertTrue("no readings" in refused(emptyList()))
        assertTrue("finite" in refused(cell("A", "1", Double.NaN, 1.0)))
        assertFailsWith<IllegalArgumentException> { GaugeRr.analyse(hand, toleranceMm = 0.0) }
    }

    @Test fun repeatsThatAgreeStillCountASessionToSessionDifference() {
        val r = GaugeRr.analyse(cell("A", "1", 10.0, 10.0) + cell("A", "2", 10.01, 10.01) + cell("B", "1", 11.0, 11.0) + cell("B", "2", 11.01, 11.01))
        assertEquals(0.0, r.variance.repeatability)
        assertEquals(0.00005, assertNotNull(r.variance.reproducibility), 1e-12)
    }

    @Test fun csvMapsColumnsByNameAndNamesTheBadLine() {
        assertEquals(
            listOf(GaugeReading("A", "mon", 10.01)),
            GaugeRrCsv.parse("\uFEFF# note\r\nreading_mm,part,session\r\n10.01,A,mon\r\n"),
        )
        fun message(text: String) = assertNotNull(assertFailsWith<IllegalArgumentException> { GaugeRrCsv.parse(text) }.message)
        assertEquals("line 2: missing reading_mm", message("part,session,reading_mm\nA,1,\n"))
        assertEquals("line 2: bad reading_mm 'x'", message("part,session,reading_mm\nA,1,x"))
        assertTrue(message("part,session,reading_mm\nA,1,10,01").startsWith("line 2: 4 cells"))
        assertTrue("header must name exactly" in message("part,session,operator,reading_mm\nA,1,x,1"))
        assertEquals("no readings after the header", message("part,session,reading_mm\n"))
        assertEquals("empty CSV", message(""))
    }

    @Test fun reportStatesThresholdsAreAssumedAndAvoidsExponentNotation() {
        val text = GaugeRrReport.render(GaugeRr.analyse(hand))
        assertTrue("%GRR (study variation): 28.37" in text && "ndc: 4" in text && "ASSUMED" in text && "n/a (no tolerance width given)" in text, text)
        assertTrue("E-" !in text, text)
    }
}
