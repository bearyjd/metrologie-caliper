package io.github.bearyjd.metrologie.calibration

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/** One caliper reading against a reference length. [condition] is "normal" or a named jaw-tilt condition; [mode] is outside/inside/depth. */
public data class CheckReading(val nominalMm: Double, val readingMm: Double, val condition: String = NORMAL, val mode: String = "outside") {
    public companion object { public const val NORMAL: String = "normal" }
}

public data class LengthStats(val nominalMm: Double, val n: Int, val meanMm: Double, val biasMm: Double, val sdMm: Double)

/** Linear fit bias = intercept + slope * length over all normal readings of one mode. */
public data class BiasFit(val interceptMm: Double, val slope: Double, val residualSdMm: Double)

public data class CheckResult(
    val mode: String,
    val lengths: List<LengthStats>,
    val pooledRepeatabilitySdMm: Double,
    val fit: BiasFit?,
    /** Largest |mean bias of a tilt condition minus normal bias| at the same length, or null when no tilt data. */
    val tiltEffectMm: Double?,
    /** Standard uncertainty terms in mm, named. */
    val terms: List<Pair<String, Double>>,
    /** Expanded uncertainty (k = 2) assuming the fitted correction is applied. */
    val expandedAfterCorrectionMm: Double,
    /** Expanded uncertainty (k = 2) with no correction: the largest |bias| is added as a rectangular term. */
    val expandedUncorrectedMm: Double,
)

/**
 * Exp 20 / VALIDATION P1 analysis. Pure, deterministic arithmetic on logged readings; it makes no claim beyond them: one operator, one
 * session, the conditions as logged. The combination (design choice, not a standard): u_c^2 = u_ref^2 + u_quant^2 +
 * max(pooled repeatability, fit residual)^2 + u_tilt^2, where u_quant = resolution / sqrt(12), u_tilt = tiltEffect / sqrt(3).
 * Technique effects not exercised in the data (jaw force on soft parts, temperature, edges) are NOT included.
 */
public object CaliperCheck {
    public fun analyse(readings: List<CheckReading>, resolutionMm: Double, referenceStdUncertaintyMm: Double = 0.0): List<CheckResult> {
        require(resolutionMm > 0 && referenceStdUncertaintyMm >= 0)
        return readings.map { it.mode }.distinct().map { analyseMode(it, readings.filter { r -> r.mode == it }, resolutionMm, referenceStdUncertaintyMm) }
    }

    private fun analyseMode(mode: String, all: List<CheckReading>, res: Double, uRef: Double): CheckResult {
        val normal = all.filter { it.condition == CheckReading.NORMAL }
        require(normal.isNotEmpty()) { "mode $mode has no 'normal' readings" }
        val lengths = normal.groupBy { it.nominalMm }.toSortedMap().map { (l, rs) ->
            val mean = rs.sumOf { it.readingMm } / rs.size
            LengthStats(l, rs.size, mean, mean - l, sd(rs.map { it.readingMm }))
        }
        var dof = 0; var ss = 0.0
        for (ls in lengths) if (ls.n > 1) { dof += ls.n - 1; ss += (ls.n - 1) * ls.sdMm * ls.sdMm }
        val pooled = if (dof > 0) sqrt(ss / dof) else 0.0
        val fit = fit(normal)
        val tilt = tiltEffect(all, lengths)
        val uQuant = res / sqrt(12.0)
        val spread = max(pooled, fit?.residualSdMm ?: 0.0)
        val uTilt = (tilt ?: 0.0) / sqrt(3.0)
        val terms = listOf("reference" to uRef, "quantisation" to uQuant, "repeatability/fit residual" to spread, "jaw tilt" to uTilt)
        val uc = sqrt(terms.sumOf { it.second * it.second })
        val maxBias = lengths.maxOf { abs(it.biasMm) }
        val ucUncorr = sqrt(uc * uc + (maxBias / sqrt(3.0)) * (maxBias / sqrt(3.0)))
        return CheckResult(mode, lengths, pooled, fit, tilt, terms, 2 * uc, 2 * ucUncorr)
    }

    private fun sd(v: List<Double>): Double {
        if (v.size < 2) return 0.0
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
        return BiasFit(a, b, if (n > 2) sqrt(sse / (n - 2)) else 0.0)
    }

    private fun tiltEffect(all: List<CheckReading>, lengths: List<LengthStats>): Double? {
        var worst: Double? = null
        for ((cond, rs) in all.filter { it.condition != CheckReading.NORMAL }.groupBy { it.condition }) {
            for ((l, g) in rs.groupBy { it.nominalMm }) {
                val base = lengths.firstOrNull { it.nominalMm == l } ?: continue
                val d = abs(g.sumOf { it.readingMm } / g.size - base.meanMm)
                if (worst == null || d > worst) worst = d
            }
            @Suppress("UNUSED_VARIABLE") val unused = cond
        }
        return worst
    }
}

/** CSV with header `nominal_mm,reading_mm[,condition[,mode]]`; blank lines and `#` comments are skipped. Errors name the line. */
public object CheckCsv {
    public fun parse(text: String): List<CheckReading> {
        val lines = text.lines().withIndex().filter { it.value.isNotBlank() && !it.value.trimStart().startsWith("#") }
        require(lines.isNotEmpty()) { "empty CSV" }
        val header = lines.first().value.split(',').map { it.trim().lowercase() }
        require(header.size >= 2 && header[0] == "nominal_mm" && header[1] == "reading_mm") { "line ${lines.first().index + 1}: header must start nominal_mm,reading_mm" }
        return lines.drop(1).map { (i, raw) ->
            val c = raw.split(',').map { it.trim() }
            val nominal = c[0].toDoubleOrNull() ?: throw IllegalArgumentException("line ${i + 1}: bad nominal_mm '${c[0]}'")
            val reading = c.getOrNull(1)?.toDoubleOrNull() ?: throw IllegalArgumentException("line ${i + 1}: bad reading_mm")
            require(nominal.isFinite() && reading.isFinite() && nominal > 0) { "line ${i + 1}: values must be finite and nominal > 0" }
            CheckReading(nominal, reading, c.getOrNull(2)?.takeIf { it.isNotEmpty() }?.lowercase() ?: CheckReading.NORMAL, c.getOrNull(3)?.takeIf { it.isNotEmpty() }?.lowercase() ?: "outside")
        }
    }
}

/** Plain-text report. Numbers are rounded for display only (the analysis keeps full precision). */
public object CheckReport {
    private fun f(v: Double, d: Int = 4): String {
        // Integer arithmetic only: Double.toString switches to exponent notation for small values.
        val scale = pow10(d).toLong()
        val scaled = kotlin.math.round(abs(v) * scale).toLong()
        val frac = (scaled % scale).toString().padStart(d, '0')
        return (if (v < 0 && scaled != 0L) "-" else "") + (scaled / scale).toString() + "." + frac
    }
    private fun pow10(d: Int): Double { var r = 1.0; repeat(d) { r *= 10 }; return r }

    public fun render(results: List<CheckResult>, thresholdMm: Double = 0.05): String = buildString {
        appendLine("Caliper check vs reference lengths (VALIDATION P1 / Exp 20). Derived from the logged readings only; no claim beyond them.")
        for (r in results) {
            appendLine(); appendLine("Mode: ${r.mode}")
            appendLine("nominal_mm  n  mean_mm  bias_mm  sd_mm")
            for (l in r.lengths) appendLine("${f(l.nominalMm, 3)}  ${l.n}  ${f(l.meanMm)}  ${f(l.biasMm)}  ${f(l.sdMm)}")
            appendLine("pooled repeatability sd: ${f(r.pooledRepeatabilitySdMm)} mm")
            r.fit?.let { appendLine("bias fit: ${f(it.interceptMm)} mm + ${f(it.slope, 6)} x length, residual sd ${f(it.residualSdMm)} mm") } ?: appendLine("bias fit: needs at least two different lengths")
            appendLine("jaw-tilt effect: " + (r.tiltEffectMm?.let { "${f(it)} mm (largest difference from normal)" } ?: "no tilt readings supplied (term is zero, not measured)"))
            for ((n, u) in r.terms) appendLine("  u($n) = ${f(u)} mm")
            appendLine("U (k=2) with fitted correction applied: ${f(r.expandedAfterCorrectionMm)} mm")
            appendLine("U (k=2) with no correction: ${f(r.expandedUncorrectedMm)} mm")
            appendLine(if (r.expandedAfterCorrectionMm <= thresholdMm) "At or below the +-${f(thresholdMm, 3)} mm candidate threshold for these conditions (a candidate, not a claim; soft parts, temperature and edges are not covered)."
            else "Above the +-${f(thresholdMm, 3)} mm candidate threshold.")
        }
    }
}
