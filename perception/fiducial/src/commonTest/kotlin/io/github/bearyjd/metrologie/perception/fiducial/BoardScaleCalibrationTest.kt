package io.github.bearyjd.metrologie.perception.fiducial

import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.Uncertainty
import io.github.bearyjd.metrologie.core.model.ValueClass
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class BoardScaleCalibrationTest {
    private val id = InstrumentId("caliper-1")
    private fun r(label: String, axis: BoardAxis, nominal: Double, scale: Double, sigma: Double = 0.03, placeholder: Boolean = true) =
        ReferenceReading(label, axis, nominal, nominal * scale, id,
            if (placeholder) Uncertainty.placeholder(sigma, "caliper") else Uncertainty(sigma, null, emptyList(), io.github.bearyjd.metrologie.core.model.UncertaintyBasis.GAUGE_BLOCK_CHECK, "t"))

    private fun ok(res: ScaleResult) = assertIs<ScaleResult.Ok>(res).calibration

    @Test fun recoversKnownScaleAndPreservesReadings() {
        val rs = listOf(r("bar", BoardAxis.X, 100.0, 0.99), r("pitch-x", BoardAxis.X, 40.0, 0.99), r("pitch-y", BoardAxis.Y, 40.0, 0.99))
        val c = ok(BoardScaleCalibration.compute(rs))
        assertTrue(abs(c.scale - 0.99) < 1e-12)
        assertEquals(rs, c.readings)
        assertEquals(ValueClass.INFERRED, c.valueClass)
        assertTrue(c.maxResidualMm < 1e-9)
    }

    @Test fun placeholderPropagatesAndBlocksVerified() {
        val c = ok(BoardScaleCalibration.compute(listOf(r("a", BoardAxis.X, 100.0, 1.0), r("b", BoardAxis.Y, 80.0, 1.0))))
        assertTrue(c.isPlaceholder); assertTrue(c.scaleUncertainty.isPlaceholder)
        assertFalse(c.canSupportVerifiedClaim)
        assertTrue(c.statusText.contains("PLACEHOLDER")); assertTrue(c.statusText.contains("not camera pose accuracy", ignoreCase = true) || c.statusText.contains("not camera pose"))
        assertTrue(c.correction.isPlaceholder)
    }

    @Test fun nonPlaceholderInputsAreNotPlaceholder() {
        val c = ok(BoardScaleCalibration.compute(listOf(r("a", BoardAxis.X, 100.0, 1.0, placeholder = false), r("b", BoardAxis.Y, 80.0, 1.0, placeholder = false))))
        assertTrue(c.canSupportVerifiedClaim)
    }

    @Test fun uncertaintyIsNotReducedByAveragingAndGrowsWithScatter() {
        val one = ok(BoardScaleCalibration.compute(listOf(r("a", BoardAxis.X, 100.0, 1.0), r("b", BoardAxis.X, 100.0, 1.0))))
        assertEquals(0.03 / 100.0, one.scaleUncertainty.standard, 1e-9) // fully correlated: same as a single 100 mm reading
        val scattered = ok(BoardScaleCalibration.compute(listOf(r("a", BoardAxis.X, 100.0, 1.001), r("b", BoardAxis.X, 100.0, 0.999))))
        assertTrue(scattered.scaleUncertainty.standard > one.scaleUncertainty.standard)
    }

    @Test fun rejectsTooFew() {
        assertEquals(ScaleRejection.TooFewReadings(1), assertIs<ScaleResult.Rejected>(BoardScaleCalibration.compute(listOf(r("a", BoardAxis.X, 100.0, 1.0)))).reason)
        assertIs<ScaleResult.Rejected>(BoardScaleCalibration.compute(emptyList()))
    }

    @Test fun rejectsOutlier() {
        val res = BoardScaleCalibration.compute(listOf(r("a", BoardAxis.X, 100.0, 0.995), r("b", BoardAxis.X, 80.0, 0.995), r("bad", BoardAxis.Y, 40.0, 1.05)))
        assertEquals("bad", assertIs<ScaleRejection.Outlier>(assertIs<ScaleResult.Rejected>(res).reason).label)
    }

    @Test fun rejectsAnisotropicBeyondToleranceButAcceptsWithin() {
        val rs = listOf(r("x", BoardAxis.X, 100.0, 0.998), r("y", BoardAxis.Y, 100.0, 1.002))
        assertIs<ScaleRejection.Anisotropic>(assertIs<ScaleResult.Rejected>(BoardScaleCalibration.compute(rs)).reason)
        ok(BoardScaleCalibration.compute(rs, anisotropyTol = 0.01))
    }

    @Test fun correctionScalesLayoutAndKeepsGrid() {
        val c = ok(BoardScaleCalibration.compute(listOf(r("a", BoardAxis.X, 100.0, 0.98), r("b", BoardAxis.Y, 40.0, 0.98))))
        val corrected = c.correction.apply(BoardLayout.PLACEHOLDER)
        val l = corrected.layout
        assertTrue(corrected.isPlaceholder); assertEquals(ValueClass.INFERRED, corrected.valueClass)
        assertEquals(c.scaleUncertainty, corrected.scaleUncertainty); assertEquals(c.readings, corrected.correction.sources)
        assertEquals(BoardLayout.PLACEHOLDER.cols, l.cols)
        assertEquals(30.0 * 0.98, l.markerMm, 1e-9); assertEquals(40.0 * 0.98, l.pitchMm, 1e-9)
    }

    @Test fun twoDisagreeingReadingsCannotSayWhichIsTheOutlier() {
        val res = BoardScaleCalibration.compute(listOf(r("a", BoardAxis.X, 100.0, 1.0), r("b", BoardAxis.Y, 100.0, 1.05)))
        val rej = assertIs<ScaleRejection.AmbiguousPair>(assertIs<ScaleResult.Rejected>(res).reason)
        assertTrue(rej.text.contains("cannot be determined") && rej.text.contains("third"))
    }

    @Test fun outlierThresholdUsesUncertaintyWithFloor() {
        // 0.8% off: flagged with a small budget, tolerated with a large one (threshold grows with uncertainty).
        fun set(sigma: Double) = listOf(r("a", BoardAxis.X, 40.0, 1.0, sigma), r("b", BoardAxis.X, 40.0, 1.0, sigma), r("c", BoardAxis.Y, 40.0, 1.008, sigma))
        assertIs<ScaleRejection.Outlier>(assertIs<ScaleResult.Rejected>(BoardScaleCalibration.compute(set(0.01))).reason)
        ok(BoardScaleCalibration.compute(set(0.2), anisotropyTol = 1.0))
    }

    @Test fun skipOutlierCheckKeepsAndMarksTheReading() {
        val rs = listOf(r("a", BoardAxis.X, 100.0, 0.995), r("b", BoardAxis.X, 80.0, 0.995), r("bad", BoardAxis.Y, 40.0, 1.05))
        assertEquals(listOf("bad"), ok(BoardScaleCalibration.compute(rs, anisotropyTol = 1.0, skipOutlierCheck = true)).acceptedOutliers)
    }

    @Test fun correlatedInstrumentTermWeightsByNominalLength() {
        // u_corr = sum(L_i / sum(L^2) * u_i) for s = sum(L m) / sum(L^2): unequal lengths and unequal sigmas make the weights matter.
        val rs = listOf(r("long", BoardAxis.X, 100.0, 1.0, sigma = 0.02), r("short", BoardAxis.X, 20.0, 1.0, sigma = 0.08))
        val c = ok(BoardScaleCalibration.compute(rs))
        val expected = (100.0 * 0.02 + 20.0 * 0.08) / (100.0 * 100.0 + 20.0 * 20.0)
        val term = c.scaleUncertainty.terms.first { it.name.startsWith("instrument") }
        assertEquals(expected, term.standard, 1e-12)
        // zero scatter here, so the total equals the correlated term; an equal-weight 1/n average of u_i/L_i would differ
        assertEquals(expected, c.scaleUncertainty.standard, 1e-12)
        assertTrue(abs(expected - (0.02 / 100.0 + 0.08 / 20.0) / 2) > 1e-4)
    }
}
