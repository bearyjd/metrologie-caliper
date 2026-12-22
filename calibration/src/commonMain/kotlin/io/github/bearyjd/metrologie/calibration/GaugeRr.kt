package io.github.bearyjd.metrologie.calibration

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sqrt

/** One reading of [part] taken in [session]. All readings must come from one operator and one instrument. */
public data class GaugeReading(val part: String, val session: String, val readingMm: Double)

/** ANOVA mean squares of the balanced crossed design. [session] and [interaction] are null when there is only one session. */
public data class GaugeMeanSquares(val part: Double, val session: Double?, val interaction: Double?, val repeatability: Double)

/** Variance components in mm^2. [session] and [interaction] are null when there is only one session: not measured, not zero. */
public data class GaugeVariance(val repeatability: Double, val session: Double?, val interaction: Double?, val part: Double) {
    val reproducibility: Double? get() = if (session == null || interaction == null) null else session + interaction
    val gaugeRr: Double get() = repeatability + (reproducibility ?: 0.0)
    val total: Double get() = gaugeRr + part
}

public data class GaugeRrResult(
    val parts: Int,
    val sessions: Int,
    val repeats: Int,
    val meanSquares: GaugeMeanSquares,
    val variance: GaugeVariance,
    /** 100 * sd(gauge R&R) / sd(total variation of this study). */
    val percentGrr: Double,
    /** 100 * 6 * sd(gauge R&R) / tolerance width; null when no tolerance was given. */
    val percentTolerance: Double?,
    /** sqrt(2) * sd(part) / sd(gauge R&R), truncated, and 1 when below 1. */
    val ndc: Int,
)

/**
 * Gauge repeatability and reproducibility by two-way random-effects ANOVA, parts crossed with sessions (one operator, so "session"
 * takes the place of "operator"). The interaction term is always kept (no pooling); negative components are reported as zero.
 * Formulas, derivation and sources: docs/GAUGE_RR.md. The figures describe the logged readings only; display resolution is not
 * added as a term and nothing here is an accuracy statement (no reference values are used, so bias is not seen).
 */
public object GaugeRr {
    public fun analyse(readings: List<GaugeReading>, toleranceMm: Double? = null): GaugeRrResult {
        require(readings.isNotEmpty()) { "no readings" }
        require(toleranceMm == null || (toleranceMm.isFinite() && toleranceMm > 0)) { "tolerance width must be finite and > 0" }
        require(readings.all { it.readingMm.isFinite() }) { "readings must be finite" }
        val parts = readings.map { it.part }.distinct()
        val sessions = readings.map { it.session }.distinct()
        require(parts.size >= 2) { "only one part (${parts.single()}): part-to-part variation needs at least two parts" }
        val cells = readings.groupBy({ it.part to it.session }, { it.readingMm })
        for (p in parts) for (s in sessions) require((p to s) in cells) { "missing cell: part $p has no reading in session $s" }
        val repeats = cells.values.maxOf { it.size }
        for ((key, v) in cells) require(v.size == repeats) {
            "missing cell: part ${key.first} in session ${key.second} has ${v.size} reading(s), others have $repeats (the design must be balanced)"
        }
        require(repeats >= 2) { "each part needs at least 2 readings in each session, otherwise repeatability is not measured" }
        // Checked exactly, on the readings: rounding in the sums of squares must not turn "no variation" into a tiny variance.
        require(readings.groupBy { it.part }.values.any { g -> g.any { it.readingMm != g.first().readingMm } }) {
            "zero gauge variance: every part read the same value every time, so the variation is below what the display shows; " +
                "%GRR and ndc cannot be computed"
        }

        val p = parts.size
        val s = sessions.size
        val grand = mean(readings.map { it.readingMm })
        val cellMean = cells.mapValues { mean(it.value) }
        val partMean = parts.associateWith { part -> mean(sessions.map { cellMean.getValue(part to it) }) }
        val sessionMean = sessions.associateWith { session -> mean(parts.map { cellMean.getValue(it to session) }) }

        val msPart = s * repeats * parts.sumOf { sq(partMean.getValue(it) - grand) } / (p - 1)
        val msRepeat = cells.entries.sumOf { (key, v) -> v.sumOf { sq(it - cellMean.getValue(key)) } } / (p * s * (repeats - 1))
        val msSession = if (s < 2) null else p * repeats * sessions.sumOf { sq(sessionMean.getValue(it) - grand) } / (s - 1)
        val msInteraction = if (s < 2) null else {
            var ss = 0.0
            for (part in parts) for (session in sessions) {
                ss += sq(cellMean.getValue(part to session) - partMean.getValue(part) - sessionMean.getValue(session) + grand)
            }
            repeats * ss / ((p - 1) * (s - 1))
        }
        val ms = GaugeMeanSquares(msPart, msSession, msInteraction, msRepeat)
        return fromMeanSquares(ms, p, s, repeats, toleranceMm)
    }

    /** Components and ratios from the ANOVA mean squares (balanced design). */
    internal fun fromMeanSquares(ms: GaugeMeanSquares, parts: Int, sessions: Int, repeats: Int, toleranceMm: Double? = null): GaugeRrResult {
        val session = ms.session
        val interaction = ms.interaction
        val variance = if (session == null || interaction == null) {
            GaugeVariance(ms.repeatability, null, null, max(0.0, (ms.part - ms.repeatability) / (sessions * repeats)))
        } else {
            GaugeVariance(
                repeatability = ms.repeatability,
                session = max(0.0, (session - interaction) / (parts * repeats)),
                interaction = max(0.0, (interaction - ms.repeatability) / repeats),
                part = max(0.0, (ms.part - interaction) / (sessions * repeats)),
            )
        }
        require(variance.gaugeRr > 0) { "zero gauge variance: %GRR and ndc cannot be computed" }
        val sdGrr = sqrt(variance.gaugeRr)
        val categories = floor(sqrt(2.0) * sqrt(variance.part) / sdGrr)
        return GaugeRrResult(
            parts, sessions, repeats, ms, variance,
            percentGrr = 100.0 * sdGrr / sqrt(variance.total),
            percentTolerance = toleranceMm?.let { 100.0 * 6.0 * sdGrr / it },
            ndc = max(1.0, categories).toInt(),
        )
    }

    private fun mean(v: List<Double>): Double = v.sum() / v.size

    private fun sq(v: Double): Double = v * v
}

/**
 * CSV with a header naming columns (any order), all required: `part`, `session`, `reading_mm`. One row per reading; repeats are the
 * rows that share a part and session. Unknown headers, extra cells, empty cells and bad numbers are errors naming the line.
 * Blank lines and `#` comments are skipped. Quoted fields are not supported.
 */
public object GaugeRrCsv {
    private val columns = listOf("part", "session", "reading_mm")

    public fun parse(text: String): List<GaugeReading> {
        val lines = text.removePrefix("\uFEFF").lines().withIndex().filter { it.value.isNotBlank() && !it.value.trimStart().startsWith("#") }
        require(lines.isNotEmpty()) { "empty CSV" }
        val header = lines.first().value.split(',').map { it.trim().lowercase() }.dropLastWhile { it.isEmpty() }
        require(header.sorted() == columns.sorted()) { "line ${lines.first().index + 1}: header must name exactly part, session, reading_mm" }
        val rows = lines.drop(1)
        require(rows.isNotEmpty()) { "no readings after the header" }
        return rows.map { (i, raw) ->
            val ln = i + 1
            val c = raw.split(',').map { it.trim() }.dropLastWhile { it.isEmpty() }
            require(c.size <= header.size) { "line $ln: ${c.size} cells but the header has ${header.size} (decimal comma or stray comma?)" }
            fun cell(name: String): String = c.getOrNull(header.indexOf(name))?.takeIf { it.isNotEmpty() }
                ?: throw IllegalArgumentException("line $ln: missing $name")
            val reading = cell("reading_mm").toDoubleOrNull()?.takeIf { it.isFinite() }
                ?: throw IllegalArgumentException("line $ln: bad reading_mm '${cell("reading_mm")}'")
            GaugeReading(cell("part"), cell("session"), reading)
        }
    }
}

/** Plain-text report. Numbers are rounded for display only. */
public object GaugeRrReport {
    public fun render(r: GaugeRrResult): String = buildString {
        val v = r.variance
        appendLine("Gauge R&R, one operator: ${r.parts} parts x ${r.sessions} session(s) x ${r.repeats} repeats. Derived from the logged readings only; bias is not seen.")
        fun line(name: String, variance: Double?) {
            appendLine("$name: " + (variance?.let { "sd ${fixed(sqrt(it), 5)} mm, ${fixed(100 * sqrt(it / v.total), 2)} % of study variation" } ?: "not measured (needs at least two sessions)"))
        }
        line("repeatability", v.repeatability)
        line("reproducibility between sessions", v.reproducibility)
        line("  session", v.session)
        line("  part x session", v.interaction)
        line("gauge R&R", v.gaugeRr)
        line("part to part", v.part)
        appendLine("%GRR (study variation): ${fixed(r.percentGrr, 2)}")
        appendLine("%GRR (tolerance, 6 sd): " + (r.percentTolerance?.let { fixed(it, 2) } ?: "n/a (no tolerance width given)"))
        appendLine("ndc: ${r.ndc}")
        if (r.sessions < 2) appendLine("WARNING: one session only. %GRR and ndc contain repeatability alone and are likely optimistic.")
        appendLine("%GRR (study variation) and ndc depend on how different the parts are: parts spread far wider than the tolerance of interest make both look better.")
        appendLine("ASSUMED guidance thresholds (not checked against the AIAG manual): %GRR under 10 good, 10 to 30 marginal, over 30 unacceptable; ndc 5 or more.")
    }

    // Integer arithmetic only: Double.toString switches to exponent notation for small values. Inputs are never negative.
    private fun fixed(v: Double, decimals: Int): String {
        var scale = 1L
        repeat(decimals) { scale *= 10 }
        if (!v.isFinite() || v * scale >= 9.0e18) return "n/a"
        val n = kotlin.math.round(v * scale).toLong()
        return "${n / scale}.${(n % scale).toString().padStart(decimals, '0')}"
    }
}
