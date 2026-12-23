package io.github.bearyjd.metrologie.engine.constraints

import io.github.bearyjd.metrologie.core.numerics.chiSquareCriticalValue
import io.github.bearyjd.metrologie.core.numerics.chiSquareSurvival
import kotlin.math.sqrt

/**
 * How likely the consistency test of [analyse] is to name a wrong reading, worked out from which readings there are and
 * not from their values (AC-09, ADR-0022).
 *
 * The number holds only for the noise model: independent Gaussian errors with the stated sigmas, which are PLACEHOLDER
 * today. It decides what the planner asks for and when a warning is shown. It is never shown to the user, because it
 * says nothing about a real caliper.
 */
public object GrossErrorCheck {
    /** Readings with less redundancy than this are not checked by the others at all, so AC-09 does not count them. */
    public const val CHECKED: Double = 1e-6

    /**
     * Lower bound of the probability that one error of [EstimatorOptions.grossErrorMm] on a reading is flagged, averaged
     * over the readings that have any redundancy (AC-09 draws the wrong reading evenly from those). It is the power of
     * the per-reading test alone at the level [analyse] gives it; the chi-square test over all readings can only add to
     * it. Null if no reading is checked.
     *
     * @param redundancy redundancy number of each reading.
     * @param sigmaMm standard uncertainty of each reading, in the same order.
     * @param distinctTests number of different residual tests among them.
     */
    public fun flagProbability(redundancy: DoubleArray, sigmaMm: DoubleArray, distinctTests: Int, options: EstimatorOptions): Double? {
        require(redundancy.size == sigmaMm.size) { "one sigma per reading" }
        val critical = sqrt(chiSquareCriticalValue(1.0 - options.readingLevel(distinctTests), 1))
        var sum = 0.0
        var checked = 0
        for (i in redundancy.indices) if (redundancy[i] > CHECKED) {
            // The standardised residual of the wrong reading is N(shift, 1). The far tail is left out.
            val x = critical - options.grossErrorMm * sqrt(redundancy[i]) / sigmaMm[i]
            val tail = 0.5 * chiSquareSurvival(x * x, 1)
            sum += if (x > 0.0) tail else 1.0 - tail
            checked++
        }
        return if (checked == 0) null else sum / checked
    }
}

/** False-alarm level of each per-reading test: with one distinct test it is the same test as the global one and gets the whole budget. */
internal fun EstimatorOptions.readingLevel(distinctTests: Int): Double =
    if (distinctTests <= 1) falseAlarmRate else falseAlarmRate / 2.0 / distinctTests
