package io.github.bearyjd.metrologie.calibration

import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CaliperCheckTest {
    private fun rs(nominal: Double, vararg v: Double) = v.map { CheckReading(nominal, it) }

    @Test fun biasAndSdAreHandComputed() {
        // 50 mm: readings 50.01, 50.03 -> mean 50.02, bias 0.02, sd = 0.01*sqrt(2)
        val r = CaliperCheck.analyse(rs(50.0, 50.01, 50.03) + rs(100.0, 100.0, 100.0), 0.01).single()
        val l50 = r.lengths.first { it.nominalMm == 50.0 }
        assertEquals(50.02, l50.meanMm, 1e-12); assertEquals(0.02, l50.biasMm, 1e-12)
        assertEquals(0.01 * sqrt(2.0), l50.sdMm, 1e-12)
        // pooled over both lengths, 1 dof each: sqrt((0.0002 + 0) / 2) = 0.01
        assertEquals(0.01, r.pooledRepeatabilitySdMm, 1e-12)
    }

    @Test fun linearFitRecoversExactSlopeAndIntercept() {
        val data = listOf(10.0, 50.0, 100.0, 150.0).flatMap { l -> rs(l, l + 0.005 + 0.0002 * l) }
        val fit = assertNotNull(CaliperCheck.analyse(data, 0.01).single().fit)
        assertEquals(0.005, fit.interceptMm, 1e-9); assertEquals(0.0002, fit.slope, 1e-12); assertEquals(0.0, fit.residualSdMm, 1e-9)
    }

    @Test fun singleLengthHasNoFitAndReportsIt() {
        val r = CaliperCheck.analyse(rs(50.0, 50.0, 50.01), 0.01).single()
        assertNull(r.fit)
        assertTrue("at least two different lengths" in CheckReport.render(listOf(r)))
    }

    @Test fun uncertaintyCombinesTheStatedTerms() {
        val data = listOf(25.0, 75.0).flatMap { l -> rs(l, l - 0.01, l + 0.01, l - 0.01, l + 0.01) }
        val r = CaliperCheck.analyse(data, 0.01, referenceStdUncertaintyMm = 0.001).single()
        val sd = sqrt(4 * 0.0001 / 3) // per-length sd with 4 readings of +-0.01
        val expected = 2 * sqrt(0.001 * 0.001 + (0.01 / sqrt(12.0)).let { it * it } + sd * sd)
        assertEquals(expected, r.expandedAfterCorrectionMm, 1e-12)
        assertTrue(r.expandedUncorrectedMm >= r.expandedAfterCorrectionMm)
    }

    @Test fun tiltConditionRaisesUncertaintyAndMissingTiltIsStatedNotAssumedZeroMeasured() {
        val base = rs(50.0, 50.0, 50.0) + rs(100.0, 100.0, 100.0)
        val tilt = listOf(CheckReading(50.0, 50.03, "tilt-a"), CheckReading(50.0, 50.03, "tilt-a"))
        val without = CaliperCheck.analyse(base, 0.01).single()
        val with = CaliperCheck.analyse(base + tilt, 0.01).single()
        assertEquals(0.03, assertNotNull(with.tiltEffectMm), 1e-12)
        assertTrue(with.expandedAfterCorrectionMm > without.expandedAfterCorrectionMm)
        assertTrue("no tilt readings supplied" in CheckReport.render(listOf(without)))
    }

    @Test fun modesAreAnalysedSeparately() {
        val data = rs(50.0, 50.0, 50.0) + listOf(CheckReading(25.0, 25.1, mode = "inside"), CheckReading(25.0, 25.1, mode = "inside"))
        val out = CaliperCheck.analyse(data, 0.01)
        assertEquals(setOf("outside", "inside"), out.map { it.mode }.toSet())
        assertEquals(0.1, out.first { it.mode == "inside" }.lengths.single().biasMm, 1e-12)
    }

    @Test fun csvParsesAndRejectsBadLinesWithTheLineNumber() {
        val ok = CheckCsv.parse("# note\nnominal_mm,reading_mm,condition,mode\n50,50.01\n50,50.02,tilt-a,inside\n")
        assertEquals(listOf(CheckReading(50.0, 50.01), CheckReading(50.0, 50.02, "tilt-a", "inside")), ok)
        assertEquals("line 3: bad nominal_mm 'x'", assertFailsWith<IllegalArgumentException> { CheckCsv.parse("nominal_mm,reading_mm\n50,50\nx,1\n") }.message)
        assertFailsWith<IllegalArgumentException> { CheckCsv.parse("a,b\n1,2") }
        assertFailsWith<IllegalArgumentException> { CheckCsv.parse("nominal_mm,reading_mm\n0,1") }
        assertFailsWith<IllegalArgumentException> { CheckCsv.parse("nominal_mm,reading_mm\n5,NaN") }
    }

    @Test fun reportFormatsNegativeBiasAndNeverPrintsNegativeZero() {
        val text = CheckReport.render(CaliperCheck.analyse(rs(10.0, 9.99, 9.99) + rs(20.0, 20.0, 20.0), 0.01))
        assertTrue("-0.0100" in text, text)
        assertTrue("-0.0000" !in text, text)
    }

    @Test fun modeWithOnlyTiltReadingsIsRejected() {
        assertFailsWith<IllegalArgumentException> { CaliperCheck.analyse(listOf(CheckReading(5.0, 5.0, "tilt-a")), 0.01) }
    }

    @Test fun reportNeverUsesExponentNotation() {
        val data = listOf(10.0, 150.0).flatMap { l -> rs(l, l + 0.001 + 0.0000001 * l, l + 0.001 + 0.0000001 * l) }
        val text = CheckReport.render(CaliperCheck.analyse(data, 0.01))
        assertTrue("E-" !in text && "e-" !in text, text)
        assertTrue("0.000000 x length" in text || "0.000000" in text, text)
    }
}
