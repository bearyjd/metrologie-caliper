package io.github.bearyjd.metrologie.feature.guided

/**
 * Pure rules for the typed-reading field (LF-4). The typed text is provenance: it is stored exactly as the user typed it
 * (after this filter, which only removes characters that could never be part of a number). No prior-range hint is shown: the planner's expected value is a template default unless the session deems the item informed, and showing it would anchor the user (GUIDED_METROLOGY 7.3).
 */
internal object ManualEntryInput {
    /**
     * Keeps digits and at most one decimal separator. Both '.' and ',' count as the separator regardless of locale (the
     * keyboard layout need not match the system locale and the downstream parser accepts both), so a typed or pasted
     * "12,5" is never turned into "125". A second separator, and every other character, is dropped.
     */
    fun filter(raw: String): String {
        val sb = StringBuilder()
        var sep = false
        for (ch in raw) {
            when {
                ch in '0'..'9' -> sb.append(ch)
                (ch == '.' || ch == ',') && !sep -> { sb.append(ch); sep = true }
            }
        }
        return sb.toString()
    }

    /** What Enter and the IME Done action submit: the trimmed typed text, or null when there is nothing to submit. */
    fun submission(text: String): String? = text.trim().takeIf { it.isNotEmpty() && it.any { c -> c in '0'..'9' } }
}
