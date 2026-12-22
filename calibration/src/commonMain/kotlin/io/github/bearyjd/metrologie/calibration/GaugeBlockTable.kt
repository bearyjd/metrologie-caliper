package io.github.bearyjd.metrologie.calibration

import kotlin.math.abs
import kotlin.math.sqrt

/** A length as typed: its exact text, its value and how many decimals were typed. */
public data class TypedLength(val text: String, val mm: Double, val decimals: Int)

/** One gauge block of the table and every reading taken on it, re-seating the jaws each time. */
public data class GaugeBlockReadings(val nominal: TypedLength, val readings: List<TypedLength>)

/**
 * The limits a gauge-block table must meet before a record may replace a placeholder. All of them are ASSUMED judgements (none is
 * measured or taken from a standard); VALIDATION P1 asks for more (six lengths, ten readings each) and stays the recommendation.
 */
public object GaugeBlockLimits {
    public const val MIN_LENGTHS: Int = 3
    public const val MIN_READINGS_PER_LENGTH: Int = 3

    /** Shortest to longest block: a scale error over a few millimetres is only noise. */
    public const val MIN_SPAN_MM: Double = 20.0

    /** A reading further than this from its block is a typing slip or another block, not a caliper error. */
    public const val MAX_ERROR_MM: Double = 0.5

    /** Largest minus smallest reading of one block. */
    public const val MAX_SPREAD_MM: Double = 0.1

    /**
     * Largest minus smallest mean error (reading minus block) over the blocks. It bounds what a straight line does not explain and also the
     * line's own slope: with few blocks one wrong row at the end looks like a scale error, so a residual limit alone would let it through.
     */
    public const val MAX_BIAS_DIFFERENCE_MM: Double = 0.1

    /**
     * Largest U (uncorrected) that may replace a placeholder. The part readings are cross-checked against this same uncertainty, so a table
     * with a larger one, even a consistent one, would hide disagreements between them.
     */
    public const val MAX_EXPANDED_MM: Double = 0.2
    public const val MAX_RESOLUTION_MM: Double = 0.1
    public const val MAX_BLOCK_TOLERANCE_MM: Double = 0.05
    public const val MAX_NOMINAL_MM: Double = 1000.0
    public const val MAX_LENGTHS: Int = 50
    public const val MAX_READINGS_PER_LENGTH: Int = 100
}

/** What an accepted table shows about outside readings between [minMm] and [maxMm]. Lengths in mm. */
public class GaugeBlockSummary(
    public val analysis: CheckResult,
    public val zeroOffsetMm: Double,
    public val scaleErrorPpm: Double,
    public val repeatabilitySdMm: Double,
    public val maxBiasMm: Double,
    public val residualSdMm: Double,
    public val maxResidualMm: Double,
    public val readings: Int,
    public val minMm: Double,
    public val maxMm: Double,
    /** Expanded uncertainty of a reading used as it is, with no correction ([CheckResult.expandedUncorrectedMm]). */
    public val expandedUncorrectedMm: Double,
)

public sealed interface GaugeBlockOutcome {
    public class Accepted(public val summary: GaugeBlockSummary) : GaugeBlockOutcome
    public class Refused(public val reasons: List<String>) : GaugeBlockOutcome
}

/** Checks a typed gauge-block table and analyses it with [CaliperCheck]. Outside jaws, normal seating only. */
public object GaugeBlockTable {
    /**
     * [resolution] is the display step; [blockToleranceMm] is the blocks' stated plus-or-minus limit, taken as the half-width of a
     * rectangular distribution. It is required: leaving it out would drop a term from the budget without saying so.
     */
    public fun evaluate(blocks: List<GaugeBlockReadings>, resolution: TypedLength, blockToleranceMm: Double): GaugeBlockOutcome {
        val l = GaugeBlockLimits
        val why = mutableListOf<String>()
        val res = resolution.mm
        if (!(res.isFinite() && res > 0.0 && res <= l.MAX_RESOLUTION_MM)) why += "the display step must be above 0 and at most ${l.MAX_RESOLUTION_MM} mm"
        if (!(blockToleranceMm.isFinite() && blockToleranceMm > 0.0 && blockToleranceMm <= l.MAX_BLOCK_TOLERANCE_MM))
            why += "the block tolerance must be above 0 and at most ${l.MAX_BLOCK_TOLERANCE_MM} mm"
        if (blocks.size > l.MAX_LENGTHS || blocks.any { it.readings.size > l.MAX_READINGS_PER_LENGTH })
            why += "at most ${l.MAX_LENGTHS} blocks with ${l.MAX_READINGS_PER_LENGTH} readings each"
        val badNominal = blocks.filterNot { it.nominal.mm.isFinite() && it.nominal.mm > 0.0 && it.nominal.mm <= l.MAX_NOMINAL_MM }
        if (badNominal.isNotEmpty()) why += "a block length must be above 0 and at most ${l.MAX_NOMINAL_MM.toInt()} mm: ${badNominal.joinToString { it.nominal.text }}"
        if (blocks.any { b -> b.readings.any { !it.mm.isFinite() } }) why += "every reading must be a number"
        if (why.isNotEmpty()) return GaugeBlockOutcome.Refused(why)

        val repeated = blocks.groupBy { it.nominal.mm }.filterValues { it.size > 1 }.values.map { it.first().nominal.text }
        if (repeated.isNotEmpty()) why += "block ${repeated.joinToString()} mm is in the table twice: put all its readings in one row"
        if (blocks.size < l.MIN_LENGTHS) why += "too few blocks: ${blocks.size}, at least ${l.MIN_LENGTHS} different lengths are needed"
        for (b in blocks) if (b.readings.size < l.MIN_READINGS_PER_LENGTH)
            why += "too few readings of the ${b.nominal.text} mm block: ${b.readings.size}, at least ${l.MIN_READINGS_PER_LENGTH} are needed"
        val min = blocks.minOfOrNull { it.nominal.mm } ?: 0.0
        val max = blocks.maxOfOrNull { it.nominal.mm } ?: 0.0
        if (blocks.size >= l.MIN_LENGTHS && max - min < l.MIN_SPAN_MM)
            why += "the blocks are too close in length: the longest must be at least ${l.MIN_SPAN_MM.toInt()} mm longer than the shortest"
        for (b in blocks) {
            val far = b.readings.filter { abs(it.mm - b.nominal.mm) > l.MAX_ERROR_MM }
            if (far.isNotEmpty()) why += "${far.joinToString { it.text }} is more than ${l.MAX_ERROR_MM} mm from the ${b.nominal.text} mm block: a typing slip or another block?"
            else if (b.readings.isNotEmpty() && b.readings.maxOf { it.mm } - b.readings.minOf { it.mm } > l.MAX_SPREAD_MM + EPS)
                why += "the readings of the ${b.nominal.text} mm block differ by more than ${l.MAX_SPREAD_MM} mm: clean the jaws and the block and measure it again"
        }
        val all = blocks.flatMap { it.readings }
        val finer = all.filter { r -> (r.mm / res).let { abs(it - kotlin.math.round(it)) > 1e-4 } }
        if (finer.isNotEmpty()) why += "${finer.first().text} is not a whole number of ${resolution.text} mm steps: check the display step"
        if (all.isNotEmpty() && all.maxOf { it.decimals } < resolution.decimals)
            why += "no reading is typed with ${resolution.decimals} decimals: type the readings as the display shows them, or correct the display step"
        if (why.isNotEmpty()) return GaugeBlockOutcome.Refused(why)

        val errors = blocks.map { b -> b to b.readings.sumOf { it.mm - b.nominal.mm } / b.readings.size }
        if (errors.maxOf { it.second } - errors.minOf { it.second } > l.MAX_BIAS_DIFFERENCE_MM + EPS) return GaugeBlockOutcome.Refused(listOf(
            "the blocks contradict each other: their mean errors (${errors.joinToString { (b, e) -> "${b.nominal.text} mm block: ${shown(e)} mm" }}) differ by more than " +
                "${l.MAX_BIAS_DIFFERENCE_MM} mm. Check the block lengths, clean the jaws and the blocks and measure them again",
        ))

        val rows = blocks.flatMap { b -> b.readings.map { CheckReading(b.nominal.mm, it.mm) } }
        val r = CaliperCheck.analyse(rows, res, blockToleranceMm / sqrt(3.0)).single()
        val fit = r.fit
        val u = r.expandedUncorrectedMm
        val sd = r.pooledRepeatabilitySdMm
        val rsd = fit?.residualSdMm
        if (fit == null || u == null || sd == null || rsd == null) return GaugeBlockOutcome.Refused(listOf("the readings do not give an uncertainty"))
        if (u > l.MAX_EXPANDED_MM + EPS) return GaugeBlockOutcome.Refused(listOf(
            "the uncertainty from these readings is ${shown(u)} mm, more than ${l.MAX_EXPANDED_MM} mm (largest mean error ${shown(r.lengths.maxOf { abs(it.biasMm) })} mm): " +
                "too large to notice a wrong reading of the part. Clean and zero the jaws and measure the blocks again",
        ))
        return GaugeBlockOutcome.Accepted(
            GaugeBlockSummary(
                r, fit.interceptMm, fit.slope * 1e6, sd, r.lengths.maxOf { abs(it.biasMm) }, rsd,
                rows.maxOf { abs(it.readingMm - it.nominalMm - fit.interceptMm - fit.slope * it.nominalMm) }, rows.size, min, max, u,
            ),
        )
    }

    /** Three decimals, for the reasons only. */
    private fun shown(mm: Double): String = (kotlin.math.round(mm * 1000) / 1000 + 0.0).toString()

    private const val EPS = 1e-9
}
