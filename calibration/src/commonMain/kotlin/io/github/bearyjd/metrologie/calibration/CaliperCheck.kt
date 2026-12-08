package io.github.bearyjd.metrologie.calibration

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/** One caliper reading against a reference length. [condition] is "normal" or a named jaw-tilt condition; [mode] is outside/inside/depth. */
public data class CheckReading(val nominalMm: Double, val readingMm: Double, val condition: String = NORMAL, val mode: String = "outside") {
    public companion object { public const val NORMAL: String = "normal" }
}

public data class LengthStats(val nominalMm: Double, val n: Int, val meanMm: Double, val biasMm: Double, /** Null when n = 1: a single reading has no measured scatter. */ val sdMm: Double?)

/** Linear fit bias = intercept + slope * length over all normal readings of one mode. */
public data class BiasFit(val interceptMm: Double, val slope: Double, val residualSdMm: Double?)

public data class CheckResult(
    val mode: String,
    val lengths: List<LengthStats>,
    /** Null when no length has repeated readings (zero degrees of freedom): repeatability was not measured. */
    val pooledRepeatabilitySdMm: Double?,
    val pooledDof: Int,
    val fit: BiasFit?,
    /** Largest |mean bias of a tilt condition minus normal bias| at the same length, or null when no usable tilt data. */
    val tiltEffectMm: Double?,
    /** Tilt rows ignored because no normal reading exists at their length. */
    val unusedTiltRows: Int,
    /** Standard uncertainty terms in mm, named. */
    val terms: List<Pair<String, Double>>,
    /** Coverage factor: max(2, Student t for [dofUsed]); null when there are no degrees of freedom. */
    val coverageFactor: Double?,
    val dofUsed: Int,
    /** Expanded uncertainty assuming the fitted correction is applied; null without repeats or without a fit (needs two lengths). */
    val expandedAfterCorrectionMm: Double?,
    /** Expanded uncertainty with no correction applied: U plus the largest |bias| (linear sum, conservative); null without repeats. */
    val expandedUncorrectedMm: Double?,
)

/**
 * Exp 20 / VALIDATION P1 analysis. Pure, deterministic arithmetic on logged readings; it makes no claim beyond them: one operator, one
 * session, the conditions as logged, and the nominal values taken as the reference (their own uncertainty enters only via
 * [referenceStdUncertaintyMm], default 0 = NOT accounted). The combination (design choice, not a standard):
 * u_c^2 = u_ref^2 + u_quant^2 + max(pooled repeatability, fit residual)^2 + u_tilt^2 + u_corr^2, with u_quant = resolution / sqrt(12),
 * u_tilt = tiltEffect / sqrt(3) and u_corr the worst-case standard error of the fitted correction over the measured lengths.
 * k is max(2, Student t 95%) for the degrees of freedom of the repeatability term used. Technique effects not exercised in the
 * data (jaw force on soft parts, temperature, edges) are NOT included. U is withheld when nothing was repeated.
 */
public object CaliperCheck {
    public fun analyse(readings: List<CheckReading>, resolutionMm: Double, referenceStdUncertaintyMm: Double = 0.0): List<CheckResult> {
        require(readings.isNotEmpty()) { "no readings" }
        require(resolutionMm.isFinite() && resolutionMm > 0 && referenceStdUncertaintyMm.isFinite() && referenceStdUncertaintyMm >= 0) { "resolution must be finite and > 0, reference uncertainty finite and >= 0" }
        for (r in readings) require(r.nominalMm.isFinite() && r.nominalMm > 0 && r.readingMm.isFinite()) { "readings must be finite with nominal > 0" }
        return readings.map { it.mode }.distinct().map { analyseMode(it, readings.filter { r -> r.mode == it }, resolutionMm, referenceStdUncertaintyMm) }
    }

    private fun analyseMode(mode: String, all: List<CheckReading>, res: Double, uRef: Double): CheckResult {
        val normal = all.filter { it.condition == CheckReading.NORMAL }
        require(normal.isNotEmpty()) { "mode $mode has no 'normal' readings" }
        val lengths = normal.groupBy { it.nominalMm }.entries.sortedBy { it.key }.map { (l, rs) ->
            val mean = rs.sumOf { it.readingMm } / rs.size
            LengthStats(l, rs.size, mean, mean - l, if (rs.size > 1) sd(rs.map { it.readingMm }) else null)
        }
        var dof = 0; var ss = 0.0
        for (ls in lengths) ls.sdMm?.let { dof += ls.n - 1; ss += (ls.n - 1) * it * it }
        val pooled = if (dof > 0) sqrt(ss / dof) else null
        val fit = fit(normal)
        val (tilt, unused) = tiltEffect(all, lengths)
        val uQuant = res / sqrt(12.0)
        val fitDof = normal.size - 2
        val residual = fit?.residualSdMm
        // The larger of the two scatter estimates is used; its degrees of freedom set k.
        val useFit = residual != null && (pooled == null || residual > pooled)
        val spread = if (useFit) residual!! else pooled
        val dofUsed = if (useFit) fitDof else dof
        val uCorr = if (fit != null && spread != null) correctionStdError(normal, spread) else 0.0
        val uTilt = (tilt ?: 0.0) / sqrt(3.0)
        val terms = listOf("reference (0 unless supplied)" to uRef, "quantisation" to uQuant, "repeatability/fit residual" to (spread ?: 0.0), "jaw tilt" to uTilt, "fitted correction" to uCorr)
        val uc = sqrt(terms.sumOf { it.second * it.second })
        val k = if (spread == null || dofUsed < 1) null else max(2.0, studentT95(dofUsed))
        val maxBias = lengths.maxOf { abs(it.biasMm) }
        return CheckResult(
            mode, lengths, pooled, dof, fit, tilt, unused, terms, k, dofUsed,
            expandedAfterCorrectionMm = if (k != null && fit != null) k * uc else null,
            expandedUncorrectedMm = if (k != null) k * uc + maxBias else null,
        )
    }

    private fun sd(v: List<Double>): Double {
        val m = v.sum() / v.size
        return sqrt(v.sumOf { (it - m) * (it - m) } / (v.size - 1))
    }

    private fun fit(normal: List<CheckReading>): BiasFit? {
        val xs = normal.map { it.nominalMm }
        if (xs.distinct().size < 2) return null
        val ys = normal.map { it.readingMm - it.nominalMm }
        val n = xs.size
        val mx = xs.sum() / n; val my = ys.sum() / n
        val sxx = xs.sumOf { (it - mx) * (it - mx) }
        val sxy = xs.indices.sumOf { (xs[it] - mx) * (ys[it] - my) }
        val b = sxy / sxx; val a = my - b * mx
        val sse = xs.indices.sumOf { val e = ys[it] - (a + b * xs[it]); e * e }
        return BiasFit(a, b, if (n > 2) sqrt(sse / (n - 2)) else null)
    }

    /** Worst standard error of the fitted line over the measured lengths: s * sqrt(1/N + (x - mean)^2 / Sxx). */
    private fun correctionStdError(normal: List<CheckReading>, s: Double): Double {
        val xs = normal.map { it.nominalMm }
        val n = xs.size; val mx = xs.sum() / n
        val sxx = xs.sumOf { (it - mx) * (it - mx) }
        return xs.distinct().maxOf { s * sqrt(1.0 / n + (it - mx) * (it - mx) / sxx) }
    }

    private fun tiltEffect(all: List<CheckReading>, lengths: List<LengthStats>): Pair<Double?, Int> {
        var worst: Double? = null; var unused = 0
        for (rs in all.filter { it.condition != CheckReading.NORMAL }.groupBy { it.condition }.values) {
            for ((l, g) in rs.groupBy { it.nominalMm }) {
                val base = lengths.firstOrNull { abs(it.nominalMm - l) <= 1e-9 * max(1.0, abs(l)) }
                if (base == null) { unused += g.size; continue }
                val d = abs(g.sumOf { it.readingMm } / g.size - base.meanMm)
                if (worst == null || d > worst) worst = d
            }
        }
        return worst to unused
    }

    /** Two-sided 95% Student t, standard table values (linear interpolation in 1/dof between listed rows). */
    internal fun studentT95(dof: Int): Double {
        val rows = listOf(1 to 12.706, 2 to 4.303, 3 to 3.182, 4 to 2.776, 5 to 2.571, 6 to 2.447, 7 to 2.365, 8 to 2.306, 9 to 2.262, 10 to 2.228,
            12 to 2.179, 15 to 2.131, 20 to 2.086, 25 to 2.060, 30 to 2.042, 60 to 2.000, 120 to 1.980)
        if (dof >= 120) return 1.960 + (1.980 - 1.960) * 120.0 / dof
        rows.firstOrNull { it.first == dof }?.let { return it.second }
        val hi = rows.first { it.first > dof }; val lo = rows.last { it.first < dof }
        val w = (1.0 / dof - 1.0 / hi.first) / (1.0 / lo.first - 1.0 / hi.first)
        return hi.second + w * (lo.second - hi.second)
    }
}

/**
 * CSV with a header naming columns (any order): required `nominal_mm`, `reading_mm`; optional `condition` ("normal", the default, or a
 * name starting with "tilt") and `mode` (outside, inside, depth; default outside). Unknown headers, rows with more cells than the
 * header (e.g. a decimal comma), bad values and unknown condition/mode names are errors naming the line. Blank lines and `#` comments are skipped.
 */
public object CheckCsv {
    private val modes = setOf("outside", "inside", "depth")

    public fun parse(text: String): List<CheckReading> {
        val lines = text.removePrefix("\uFEFF").lines().withIndex().filter { it.value.isNotBlank() && !it.value.trimStart().startsWith("#") }
        require(lines.isNotEmpty()) { "empty CSV" }
        val header = lines.first().value.split(',').map { it.trim().lowercase() }.dropLastWhile { it.isEmpty() }
        val known = setOf("nominal_mm", "reading_mm", "condition", "mode")
        val line0 = lines.first().index + 1
        require(header.all { it in known } && header.distinct().size == header.size) { "line $line0: header columns must be among nominal_mm, reading_mm, condition, mode (no repeats)" }
        require("nominal_mm" in header && "reading_mm" in header) { "line $line0: header needs nominal_mm and reading_mm" }
        val rows = lines.drop(1)
        require(rows.isNotEmpty()) { "no readings after the header" }
        return rows.map { (i, raw) ->
            val ln = i + 1
            val c = raw.split(',').map { it.trim() }.dropLastWhile { it.isEmpty() }
            require(c.size <= header.size) { "line $ln: ${c.size} cells but the header has ${header.size} (decimal comma or stray comma?)" }
            fun cell(name: String) = header.indexOf(name).let { idx -> if (idx < 0) null else c.getOrNull(idx)?.takeIf { it.isNotEmpty() } }
            val nominal = cell("nominal_mm")?.toDoubleOrNull() ?: throw IllegalArgumentException("line $ln: bad nominal_mm '${cell("nominal_mm") ?: ""}'")
            val reading = cell("reading_mm")?.toDoubleOrNull() ?: throw IllegalArgumentException("line $ln: bad reading_mm")
            require(nominal.isFinite() && reading.isFinite() && nominal > 0) { "line $ln: values must be finite and nominal > 0" }
            val condition = cell("condition")?.lowercase() ?: CheckReading.NORMAL
            require(condition == CheckReading.NORMAL || condition.startsWith("tilt")) { "line $ln: condition '$condition' must be 'normal' or start with 'tilt'" }
            val mode = cell("mode")?.lowercase() ?: "outside"
            require(mode in modes) { "line $ln: mode '$mode' must be outside, inside or depth" }
            CheckReading(nominal, reading, condition, mode)
        }
    }
}

/** Plain-text report. Numbers are rounded for display only (the analysis keeps full precision). */
public object CheckReport {
    private fun f(v: Double?, d: Int = 4): String {
        if (v == null || !v.isFinite()) return "n/a"
        // Integer arithmetic only: Double.toString switches to exponent notation for small values.
        val scale = pow10(d).toLong()
        if (abs(v) * scale >= 9.0e18) return "n/a"
        val scaled = kotlin.math.round(abs(v) * scale).toLong()
        val frac = (scaled % scale).toString().padStart(d, '0')
        return (if (v < 0 && scaled != 0L) "-" else "") + (scaled / scale).toString() + "." + frac
    }
    private fun pow10(d: Int): Double { var r = 1.0; repeat(d) { r *= 10 }; return r }

    public fun render(results: List<CheckResult>, thresholdMm: Double = 0.05): String = buildString {
        appendLine("Caliper readings vs the nominal values you entered (VALIDATION P1 / Exp 20). Derived from the logged readings only; the nominals are treated as the reference, so this is only as good as they are.")
        for (r in results) {
            appendLine(); appendLine("Mode: ${r.mode}")
            appendLine("nominal_mm  n  mean_mm  bias_mm  sd_mm")
            for (l in r.lengths) appendLine("${f(l.nominalMm, 3)}  ${l.n}  ${f(l.meanMm)}  ${f(l.biasMm)}  ${l.sdMm?.let { f(it) } ?: "n/a (single reading, scatter not measured)"}")
            appendLine("pooled repeatability sd: " + (r.pooledRepeatabilitySdMm?.let { "${f(it)} mm (${r.pooledDof} degrees of freedom)" } ?: "n/a: no length has repeated readings, repeatability was not measured"))
            r.fit?.let { appendLine("bias fit: ${f(it.interceptMm)} mm + ${f(it.slope, 6)} x length, residual sd ${it.residualSdMm?.let { s -> f(s) } ?: "n/a (two points fit exactly)"}") } ?: appendLine("bias fit: needs at least two different lengths")
            appendLine("jaw-tilt effect: " + (r.tiltEffectMm?.let { "${f(it)} mm (largest difference from normal)" } ?: "no usable tilt readings (term is zero because it was not measured)"))
            if (r.unusedTiltRows > 0) appendLine("WARNING: ${r.unusedTiltRows} tilt row(s) ignored: no normal reading at their length.")
            if (r.coverageFactor == null) {
                appendLine("U: not computed. It needs repeated readings (several at each length), otherwise nothing is known about scatter.")
            } else {
                for ((n, u) in r.terms) appendLine("  u($n) = ${f(u)} mm")
                appendLine("coverage factor k = ${f(r.coverageFactor, 2)} (95% Student t for ${r.dofUsed} degrees of freedom, not less than 2)")
                appendLine("U with fitted correction applied: " + (r.expandedAfterCorrectionMm?.let { "${f(it)} mm" } ?: "n/a (a correction needs at least two different lengths)"))
                appendLine("U with no correction applied (U plus largest |bias|): ${f(r.expandedUncorrectedMm)} mm")
                val u = r.expandedAfterCorrectionMm
                appendLine(if (u != null && u <= thresholdMm) "At or below the +-${f(thresholdMm, 3)} mm candidate threshold for these conditions, if the nominals are true (a candidate, not a claim; soft parts, temperature and edges are not covered)."
                else "No U at or below the +-${f(thresholdMm, 3)} mm candidate threshold could be shown from this data.")
            }
        }
    }
}
