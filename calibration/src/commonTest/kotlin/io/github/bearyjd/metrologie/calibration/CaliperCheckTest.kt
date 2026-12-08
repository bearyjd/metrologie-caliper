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
    private fun one(data: List<CheckReading>, res: Double = 0.01, uRef: Double = 0.0) = CaliperCheck.analyse(data, res, uRef).single()

    @Test fun biasAndSdAreHandComputed() {
        val r = one(rs(50.0, 50.01, 50.03) + rs(100.0, 100.0, 100.0))
        val l50 = r.lengths.first { it.nominalMm == 50.0 }
        assertEquals(50.02, l50.meanMm, 1e-12); assertEquals(0.02, l50.biasMm, 1e-12)
        assertEquals(0.01 * sqrt(2.0), assertNotNull(l50.sdMm), 1e-12)
        assertEquals(0.01, assertNotNull(r.pooledRepeatabilitySdMm), 1e-12) // sqrt((0.0002 + 0) / 2)
        assertEquals(2, r.pooledDof)
    }

    @Test fun linearFitRecoversExactSlopeAndIntercept() {
        val data = listOf(10.0, 50.0, 100.0, 150.0).flatMap { l -> rs(l, l + 0.005 + 0.0002 * l) }
        val fit = assertNotNull(one(data).fit)
        assertEquals(0.005, fit.interceptMm, 1e-9); assertEquals(0.0002, fit.slope, 1e-12); assertEquals(0.0, assertNotNull(fit.residualSdMm), 1e-9)
    }

    @Test fun oneReadingPerLengthGivesNoUAndSaysScatterWasNotMeasured() {
        // Review finding: two single readings used to give U ~ 0.006 and "at or below threshold".
        val r = one(rs(50.0, 50.03) + rs(100.0, 99.98))
        assertNull(r.pooledRepeatabilitySdMm); assertNull(r.expandedAfterCorrectionMm); assertNull(r.expandedUncorrectedMm); assertNull(r.coverageFactor)
        val text = CheckReport.render(listOf(r))
        assertTrue("U: not computed" in text && "was not measured" in text && "candidate threshold" !in text, text)
        assertTrue("0.0000 mm (" !in text, text)
    }

    @Test fun singleLengthHasNoFitNoCorrectedUButStillReportsRepeatability() {
        val r = one(rs(50.0, 50.0, 50.01, 50.02, 50.0))
        assertNull(r.fit); assertNull(r.expandedAfterCorrectionMm); assertNotNull(r.expandedUncorrectedMm)
        val text = CheckReport.render(listOf(r))
        assertTrue("at least two different lengths" in text && "a correction needs at least two different lengths" in text, text)
    }

    @Test fun uncertaintyCombinesTheStatedTermsWithTheLargerScatterAndCorrectionTerm() {
        // Two lengths, 4 readings of +-0.01 each: pooled sd = sqrt(4*1e-4/3); N=8, fit residual sd = sqrt(SSE/6) is larger.
        val data = listOf(25.0, 75.0).flatMap { l -> rs(l, l - 0.01, l + 0.01, l - 0.01, l + 0.01) }
        val r = one(data, uRef = 0.001)
        val pooled = sqrt(4 * 0.0001 / 3)
        assertEquals(pooled, assertNotNull(r.pooledRepeatabilitySdMm), 1e-12)
        val resid = assertNotNull(r.fit?.residualSdMm) // SSE = 8 * 1e-4 over 6 dof
        assertEquals(sqrt(8 * 0.0001 / 6), resid, 1e-12)
        assertTrue(resid > pooled)
        val sxx = 8 * 25.0 * 25.0
        val uCorr = resid * sqrt(1.0 / 8 + 25.0 * 25.0 / sxx) // worst length is 25 or 75: |x - 50| = 25 at both
        val uc = sqrt(0.001 * 0.001 + (0.01 / sqrt(12.0)).let { it * it } + resid * resid + uCorr * uCorr)
        assertEquals(6, r.dofUsed) // the fit residual (larger) sets the degrees of freedom
        assertEquals(2.447 * uc, assertNotNull(r.expandedAfterCorrectionMm), 1e-12)
        assertEquals(2.447 * uc + 0.0, assertNotNull(r.expandedUncorrectedMm), 1e-12) // all biases are exactly 0
    }

    @Test fun uncorrectedUAddsTheLargestBiasLinearly() {
        val data = listOf(50.0, 100.0).flatMap { l -> rs(l, l + 0.03, l + 0.05, l + 0.03, l + 0.05) } // mean bias 0.04 at both
        val r = one(data)
        assertEquals(assertNotNull(r.expandedAfterCorrectionMm) + 0.04, assertNotNull(r.expandedUncorrectedMm), 1e-9)
    }

    @Test fun fewDegreesOfFreedomUseAStudentTCoverageFactor() {
        val r = one(rs(50.0, 50.0, 50.02) + rs(100.0, 100.0, 100.02)) // 2 dof pooled, N=6 so fit has 4 dof but smaller residual? use whichever is larger
        assertTrue(assertNotNull(r.coverageFactor) > 2.0)
        assertEquals(2.0, CaliperCheck.studentT95(1000).coerceAtLeast(2.0)); assertEquals(4.303, CaliperCheck.studentT95(2), 1e-9)
        assertTrue(CaliperCheck.studentT95(11) in 2.179..2.228)
    }

    @Test fun tiltConditionRaisesUncertaintyAndTheTermIsTheOverThreeRootTermAtItsValue() {
        val base = rs(50.0, 50.0, 50.02, 50.0, 50.02) + rs(100.0, 100.0, 100.02, 100.0, 100.02)
        val tilt = listOf(CheckReading(50.0, 50.04, "tilt-a"), CheckReading(50.0, 50.04, "tilt-a"))
        val without = one(base); val with = one(base + tilt)
        assertEquals(0.03, assertNotNull(with.tiltEffectMm), 1e-12) // mean of normal at 50 is 50.01
        assertEquals(0.03 / sqrt(3.0), with.terms.first { it.first == "jaw tilt" }.second, 1e-12)
        assertTrue(assertNotNull(with.expandedUncorrectedMm) > assertNotNull(without.expandedUncorrectedMm))
        assertTrue("no usable tilt readings" in CheckReport.render(listOf(without)))
    }

    @Test fun tiltRowsAtALengthWithoutNormalReadingsAreCountedAndWarnedNotSilentlyDropped() {
        val data = rs(50.0, 50.0, 50.0) + listOf(CheckReading(75.0, 75.2, "tilt-a"))
        val r = one(data)
        assertNull(r.tiltEffectMm); assertEquals(1, r.unusedTiltRows)
        assertTrue("WARNING: 1 tilt row(s) ignored" in CheckReport.render(listOf(r)))
    }

    @Test fun nonFiniteAndNonPositiveInputsAreRejectedThroughTheApi() {
        assertFailsWith<IllegalArgumentException> { CaliperCheck.analyse(listOf(CheckReading(50.0, Double.NaN)), 0.01) }
        assertFailsWith<IllegalArgumentException> { CaliperCheck.analyse(listOf(CheckReading(-5.0, 1.0)), 0.01) }
        assertFailsWith<IllegalArgumentException> { CaliperCheck.analyse(rs(50.0, 50.0), Double.POSITIVE_INFINITY) }
        assertFailsWith<IllegalArgumentException> { CaliperCheck.analyse(emptyList(), 0.01) }
    }

    @Test fun modesAreAnalysedSeparately() {
        val data = rs(50.0, 50.0, 50.0) + listOf(CheckReading(25.0, 25.1, mode = "inside"), CheckReading(25.0, 25.1, mode = "inside"))
        val out = CaliperCheck.analyse(data, 0.01)
        assertEquals(setOf("outside", "inside"), out.map { it.mode }.toSet())
        assertEquals(0.1, out.first { it.mode == "inside" }.lengths.single().biasMm, 1e-12)
    }

    @Test fun modeWithOnlyTiltReadingsIsRejected() {
        assertFailsWith<IllegalArgumentException> { CaliperCheck.analyse(listOf(CheckReading(5.0, 5.0, "tilt-a")), 0.01) }
    }

    @Test fun csvMapsColumnsByHeaderName() {
        val ok = CheckCsv.parse("# note\nnominal_mm,reading_mm,condition,mode\n50,50.01\n50,50.02,tilt-a,inside\n")
        assertEquals(listOf(CheckReading(50.0, 50.01), CheckReading(50.0, 50.02, "tilt-a", "inside")), ok)
        // review finding: a header without `condition` must not shift `mode` into the condition column
        assertEquals(listOf(CheckReading(50.0, 50.01, "normal", "inside")), CheckCsv.parse("nominal_mm,reading_mm,mode\n50,50.01,inside"))
        assertEquals(listOf(CheckReading(50.0, 50.01)), CheckCsv.parse("reading_mm,nominal_mm\r\n50.01,50\r\n"))
    }

    @Test fun csvRejectsBadInputWithTheLineNumber() {
        assertEquals("line 3: bad nominal_mm 'x'", assertFailsWith<IllegalArgumentException> { CheckCsv.parse("nominal_mm,reading_mm\n50,50\nx,1\n") }.message)
        assertTrue(assertFailsWith<IllegalArgumentException> { CheckCsv.parse("nominal_mm,reading_mm\n50,50,01\n") }.message!!.startsWith("line 2: 3 cells"))
        assertTrue("condition 'nromal'" in assertFailsWith<IllegalArgumentException> { CheckCsv.parse("nominal_mm,reading_mm,condition\n50,50,nromal") }.message!!)
        assertTrue("mode 'bore'" in assertFailsWith<IllegalArgumentException> { CheckCsv.parse("nominal_mm,reading_mm,mode\n50,50,bore") }.message!!)
        assertFailsWith<IllegalArgumentException> { CheckCsv.parse("a,b\n1,2") }
        assertFailsWith<IllegalArgumentException> { CheckCsv.parse("nominal_mm,reading_mm,extra\n1,2,3") }
        assertFailsWith<IllegalArgumentException> { CheckCsv.parse("nominal_mm,reading_mm\n") }
        assertFailsWith<IllegalArgumentException> { CheckCsv.parse("") }
        assertFailsWith<IllegalArgumentException> { CheckCsv.parse("nominal_mm,reading_mm\n0,1") }
        assertFailsWith<IllegalArgumentException> { CheckCsv.parse("nominal_mm,reading_mm\n5,NaN") }
    }

    @Test fun csvToleratesAByteOrderMark() {
        assertEquals(1, CheckCsv.parse("﻿nominal_mm,reading_mm\n50,50.01").size)
    }

    @Test fun reportFormatsNegativeBiasNeverNegativeZeroNeverExponentNotation() {
        val text = CheckReport.render(listOf(one(rs(10.0, 9.99, 9.99) + rs(20.0, 20.0, 20.0))))
        assertTrue("-0.0100" in text, text); assertTrue("-0.0000" !in text, text)
        val tiny = CheckReport.render(listOf(one(listOf(10.0, 150.0).flatMap { l -> rs(l, l + 0.001 + 0.0000001 * l, l + 0.001 + 0.0000001 * l) })))
        assertTrue("E-" !in tiny && "e-" !in tiny, tiny)
        assertTrue("0.000000 x length" in tiny, tiny)
    }
}
