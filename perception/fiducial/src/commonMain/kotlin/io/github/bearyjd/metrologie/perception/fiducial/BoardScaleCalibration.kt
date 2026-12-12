package io.github.bearyjd.metrologie.perception.fiducial

import io.github.bearyjd.metrologie.core.model.Distribution
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.TermType
import io.github.bearyjd.metrologie.core.model.Uncertainty
import io.github.bearyjd.metrologie.core.model.UncertaintyBasis
import io.github.bearyjd.metrologie.core.model.UncertaintyTerm
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.core.model.ValueSource
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.sqrt

/** Direction of a printed reference length on the sheet (board frame x = along the sheet's width, y = down). */
public enum class BoardAxis { X, Y }

/**
 * One reading of a printed reference length, as given by the user ([source] defaults to [ValueSource.MANUAL_ENTRY]: typed or
 * read off a display). Per docs/DATA_MODEL.md a value is MEASURED only when it is a confirmed measurement from a known
 * instrument; nothing here confirms that, so the reading is a user-entered, UNCONFIRMED value and is never labelled MEASURED.
 * [measuredMm] is kept exactly as entered ([rawText] is the typed text, when there was one); [nominalMm] is the DESIGN value
 * printed on the sheet ([BoardSvg] caption). [instrument] is null when no instrument identity is confirmed (DATA_MODEL:
 * null only for MANUAL_ENTRY). [uncertainty] is the budget assumed for this reading (PLACEHOLDER until Exp 20; it propagates).
 */
public data class ReferenceReading(
    val label: String,
    val axis: BoardAxis,
    val nominalMm: Double,
    val measuredMm: Double,
    val instrument: InstrumentId?,
    val uncertainty: Uncertainty,
    val source: ValueSource = ValueSource.MANUAL_ENTRY,
    val rawText: String? = null,
) {
    init {
        require(nominalMm > 0 && nominalMm.isFinite()) { "nominal length must be positive" }
        require(measuredMm > 0 && measuredMm.isFinite()) { "measured length must be positive" }
        require(uncertainty.standard > 0 && uncertainty.standard.isFinite()) { "uncertainty must be finite and > 0" }
    }
}

/** Why a set of readings was refused. Never partially applied. */
public sealed interface ScaleRejection {
    public val text: String
    public data class TooFewReadings(val count: Int) : ScaleRejection { override val text: String get() = "need at least 2 readings, have $count" }
    public data class Outlier(val label: String, val ratio: Double, val medianRatio: Double) : ScaleRejection {
        override val text: String get() = "reading '$label' disagrees with the others (ratio ${r6(ratio)} vs median ${r6(medianRatio)}); re-measure it"
    }
    /** Exactly two readings disagree: with no third reading it cannot be determined which one is wrong. */
    public data class AmbiguousPair(val labelA: String, val labelB: String, val ratioA: Double, val ratioB: Double) : ScaleRejection {
        override val text: String get() = "readings '$labelA' and '$labelB' disagree (ratio ${r6(ratioA)} vs ${r6(ratioB)}); with only two readings which one is the outlier cannot be determined: add a third reading"
    }
    public data class Anisotropic(val scaleX: Double, val scaleY: Double) : ScaleRejection {
        override val text: String get() = "x and y scale differ (${r6(scaleX)} vs ${r6(scaleY)}): the print is anisotropic; check printer scaling settings and reprint"
    }
    public data class ImplausibleScale(val scale: Double) : ScaleRejection { override val text: String get() = "printed at ${pct(scale)}% of nominal: reprint at 100% (turn off 'fit to page' / scaling in the print dialog)" }
}

private fun r6(v: Double): Double = round(v * 1e6) / 1e6
private fun pct(scale: Double): Double = round(scale * 1000) / 10

/** Success or a [ScaleRejection]. */
public sealed interface ScaleResult {
    public data class Ok(val calibration: BoardScaleCalibration) : ScaleResult
    public data class Rejected(val reason: ScaleRejection) : ScaleResult
}

/**
 * Printed-scale calibration of a board from caliper readings (E8-1). INFERRED from the user-entered readings (kept unchanged in
 * [readings], with their source and raw text; not MEASURED until an instrument is confirmed): the least-squares factor s in `measured = s * nominal`, so the printed board is s times its design size.
 * [scaleUncertainty] is the standard uncertainty of s (dimensionless, k = 1); instrument terms are summed as fully
 * correlated (a jaw offset is common to all readings, so averaging does not reduce it) and combined with the scatter.
 *
 * What this is NOT: an accuracy of the camera pose, a camera calibration, or a verification of the print. While any
 * reading's uncertainty is PLACEHOLDER (ADR-0001) [scaleUncertainty] is PLACEHOLDER and [canSupportVerifiedClaim] is false.
 * Evidence: DEMONSTRATED on synthetic readings only; no printed board has been measured.
 */
public data class BoardScaleCalibration(
    val scale: Double,
    val scaleX: Double?,
    val scaleY: Double?,
    val scaleUncertainty: Uncertainty,
    val readings: List<ReferenceReading>,
    /** Largest |measured - scale * nominal| over the readings, mm: a consistency indicator, not an error bound. */
    val maxResidualMm: Double,
    /** Labels of readings that failed the outlier test but were kept because the user chose "accept anyway": the result is marked. */
    val acceptedOutliers: List<String> = emptyList(),
) {
    public val valueClass: ValueClass get() = ValueClass.INFERRED
    public val isPlaceholder: Boolean get() = scaleUncertainty.isPlaceholder
    /** False whenever the uncertainty is PLACEHOLDER (ADR-0001, I-6): "verified printed size" may not be claimed then. */
    public val canSupportVerifiedClaim: Boolean get() = !isPlaceholder
    public val statusText: String
        get() = "Printed scale ${r6(scale)} x design (u = ${r6(scaleUncertainty.standard)}). " +
            (if (isPlaceholder) "PLACEHOLDER uncertainty: not verified. " else "") +
            (if (abs(scale - 1.0) > REPRINT_DEVIATION) "Printed at ${pct(scale)}% of nominal: reprint at 100% scale. " else "") +
            (if (acceptedOutliers.isNotEmpty()) "Accepted despite disagreeing readings (${acceptedOutliers.joinToString()}): marked, treat with suspicion. " else "") +
            "Describes the print only, not camera pose accuracy."

    /** The correction as a typed value consumers apply to a layout. */
    public val correction: BoardScaleCorrection get() = BoardScaleCorrection(scale, scaleUncertainty, valueClass, isPlaceholder, readings)

    public companion object {
        public const val MODEL_VERSION: String = "board-scale-1"

        /**
         * Default tolerances (design choices, not measured limits). [DEFAULT_OUTLIER_TOL] is the FLOOR of the outlier threshold
         * on the ratio (measured / nominal); [DEFAULT_OUTLIER_K] scales the combined reading uncertainty (a choice, not
         * derived from a distribution). [DEFAULT_ANISOTROPY_TOL] is the largest x/y scale disagreement.
         */
        public const val DEFAULT_OUTLIER_TOL: Double = 0.005
        public const val DEFAULT_OUTLIER_K: Double = 3.0
        public const val DEFAULT_ANISOTROPY_TOL: Double = 0.003
        /** Scale deviation from 1 beyond which the status advises reprinting at 100% (a design choice, not a measured limit). */
        public const val REPRINT_DEVIATION: Double = 0.05

        /**
         * Readings failing `|r_i - median| > max(floor, k * sqrt(u_i^2 + u_med^2))`, with r = measured / nominal, u = reading
         * uncertainty / nominal and u_med the median of the u_i; each paired with its excess over threshold (worst first).
         */
        private fun outliers(readings: List<ReferenceReading>, ratios: List<Double>, med: Double, floor: Double, k: Double): List<Pair<Int, Double>> {
            val us = readings.map { it.uncertainty.standard / it.nominalMm }
            val uMed = median(us)
            return ratios.indices.mapNotNull { i ->
                val threshold = maxOf(floor, k * sqrt(us[i] * us[i] + uMed * uMed))
                val excess = abs(ratios[i] - med) / threshold
                if (excess > 1.0) i to excess else null
            }.sortedByDescending { it.second }
        }

        /**
         * [skipOutlierCheck] is the user's explicit "accept anyway": the readings that would have been flagged are kept and
         * listed in [BoardScaleCalibration.acceptedOutliers].
         */
        public fun compute(
            readings: List<ReferenceReading>,
            outlierTol: Double = DEFAULT_OUTLIER_TOL,
            anisotropyTol: Double = DEFAULT_ANISOTROPY_TOL,
            outlierK: Double = DEFAULT_OUTLIER_K,
            skipOutlierCheck: Boolean = false,
        ): ScaleResult {
            if (readings.size < 2) return ScaleResult.Rejected(ScaleRejection.TooFewReadings(readings.size))
            val ratios = readings.map { it.measuredMm / it.nominalMm }
            val med = median(ratios)
            val flagged = outliers(readings, ratios, med, outlierTol, outlierK)
            if (flagged.isNotEmpty() && !skipOutlierCheck) {
                if (readings.size == 2) return ScaleResult.Rejected(ScaleRejection.AmbiguousPair(readings[0].label, readings[1].label, ratios[0], ratios[1]))
                val worst = flagged.first().first
                return ScaleResult.Rejected(ScaleRejection.Outlier(readings[worst].label, ratios[worst], med))
            }

            val s = fit(readings)
            if (s < 0.5 || s > 2.0) return ScaleResult.Rejected(ScaleRejection.ImplausibleScale(s))
            val xs = readings.filter { it.axis == BoardAxis.X }; val ys = readings.filter { it.axis == BoardAxis.Y }
            val sx = if (xs.isNotEmpty()) fit(xs) else null; val sy = if (ys.isNotEmpty()) fit(ys) else null
            if (sx != null && sy != null && abs(sx - sy) > anisotropyTol) return ScaleResult.Rejected(ScaleRejection.Anisotropic(sx, sy))

            val sumL2 = readings.sumOf { it.nominalMm * it.nominalMm }
            val uCorr = readings.sumOf { it.nominalMm / sumL2 * it.uncertainty.standard }
            val resid = readings.map { it.measuredMm - s * it.nominalMm }
            val uScatter = sqrt(resid.sumOf { it * it } / (readings.size - 1)) / sqrt(sumL2)
            val u = sqrt(uCorr * uCorr + uScatter * uScatter)
            val placeholder = readings.any { it.uncertainty.isPlaceholder }
            val unc = Uncertainty(
                standard = u,
                terms = listOf(
                    UncertaintyTerm("instrument (correlated)", TermType.TYPE_B, Distribution.NORMAL, uCorr, uCorr,
                        if (placeholder) Uncertainty.PLACEHOLDER_PREFIX + ": instrument budget" else "instrument budget"),
                    UncertaintyTerm("scatter", TermType.TYPE_A, Distribution.NORMAL, uScatter, uScatter, "readings"),
                ),
                basis = if (placeholder) UncertaintyBasis.PLACEHOLDER else readings.minOf { it.uncertainty.basis },
                modelVersion = MODEL_VERSION,
            )
            // A degenerate zero-scatter, zero-instrument case cannot occur: reading uncertainties are required > 0.
            return ScaleResult.Ok(BoardScaleCalibration(s, sx, sy, unc, readings, resid.maxOf { abs(it) }, if (skipOutlierCheck) flagged.map { readings[it.first].label } else emptyList()))
        }

        private fun fit(r: List<ReferenceReading>): Double = r.sumOf { it.nominalMm * it.measuredMm } / r.sumOf { it.nominalMm * it.nominalMm }

        private fun median(v: List<Double>): Double { val s = v.sorted(); val n = s.size; return if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / 2 }
    }
}

/**
 * The correction consumers apply: [scale] = printed size / design size. [valueClass] INFERRED from the user-entered [sources]
 * (preserved). Applying it gives the layout of the board as actually printed; it never changes the SVG that was printed.
 */
public data class BoardScaleCorrection(
    val scale: Double,
    val uncertainty: Uncertainty,
    val valueClass: ValueClass,
    val isPlaceholder: Boolean,
    val sources: List<ReferenceReading>,
) {
    /** Marker side and pitch scaled to the printed size (cols/rows unchanged), with the correction's provenance kept. */
    public fun apply(layout: BoardLayout): CorrectedBoardLayout =
        CorrectedBoardLayout(BoardLayout(layout.cols, layout.rows, layout.markerMm * scale, layout.pitchMm * scale, layout.ring), this)
}

/**
 * A [BoardLayout] corrected to the printed size, together with the [correction] that produced it. Consumers must not drop it:
 * [isPlaceholder] stays true while any input uncertainty was PLACEHOLDER (ADR-0001), and the sizes are INFERRED ([valueClass]),
 * never MEASURED, because they follow from user-entered readings through a fitted scale.
 */
public data class CorrectedBoardLayout(val layout: BoardLayout, val correction: BoardScaleCorrection) {
    public val valueClass: ValueClass get() = correction.valueClass
    public val isPlaceholder: Boolean get() = correction.isPlaceholder
    /** Standard uncertainty of the scale factor (dimensionless), not of the scaled lengths. */
    public val scaleUncertainty: Uncertainty get() = correction.uncertainty
}
