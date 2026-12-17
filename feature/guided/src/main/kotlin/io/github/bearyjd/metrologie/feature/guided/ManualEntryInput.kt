package io.github.bearyjd.metrologie.feature.guided

import io.github.bearyjd.metrologie.ui.design.ValueFormat

/**
 * Pure rules for the typed-reading field (LF-4). The typed text is provenance: it is stored exactly as the user typed it
 * (after this filter, which only removes characters that could never be part of a number).
 */
internal object ManualEntryInput {
    /**
     * Keeps digits and at most one decimal separator. The separator is '.' always and [localeSeparator] too (so a comma
     * is accepted only where the locale uses one). A second separator, and every other character, is dropped.
     */
    fun filter(raw: String, localeSeparator: Char = '.'): String {
        val sb = StringBuilder()
        var sep = false
        for (ch in raw) {
            when {
                ch in '0'..'9' -> sb.append(ch)
                (ch == '.' || ch == localeSeparator) && !sep -> { sb.append(ch); sep = true }
            }
        }
        return sb.toString()
    }

    /** What Enter and the IME Done action submit: the trimmed typed text, or null when there is nothing to submit. */
    fun submission(text: String): String? = text.trim().takeIf { it.isNotEmpty() && it.any { c -> c in '0'..'9' } }

    /** Half-width of the shown prior range in standard deviations of the prediction (HYPOTHESIS: a display choice, not a bound). */
    const val PRIOR_K = 3.0

    /**
     * The range hint, or null. Only a real prior (the session supplied both an expected value and a finite positive sigma)
     * produces one; a template default never reaches here (GUIDED_METROLOGY 7.2 note). It is a prior (ESTIMATED), not a reading.
     */
    fun priorRange(expectedMm: Double?, sigmaMm: Double?): String? {
        if (expectedMm == null || sigmaMm == null) return null
        if (!expectedMm.isFinite() || !sigmaMm.isFinite() || sigmaMm <= 0.0) return null
        val lo = (expectedMm - PRIOR_K * sigmaMm).coerceAtLeast(0.0)
        val hi = expectedMm + PRIOR_K * sigmaMm
        return ValueFormat.mm(lo, 1) + " to " + ValueFormat.mm(hi, 1)
    }
}
