package io.github.bearyjd.metrologie.feature.guided

/**
 * Pure rules for the typed-reading field (LF-4). The typed text is provenance and is never rewritten: a single typed
 * key is either accepted or refused, and anything longer than one character (paste, IME replacement) is kept verbatim
 * so the downstream parser (unit suffixes such as "in", ambiguous separators such as "1.2.3") sees exactly what the
 * user supplied and can convert or reject it. No prior-range hint is shown: the planner's expected value is a template
 * default unless the session deems the item informed, and showing it would anchor the user (GUIDED_METROLOGY 7.3).
 */
internal object ManualEntryInput {
    /**
     * Next field text for an edit from [old] to [new]. A one-character insertion is refused unless it is a digit or a
     * first separator ('.' and ',' both count in any locale); deletions are always allowed. Any other change is a
     * multi-character edit and is accepted unchanged, never filtered or merged.
     */
    fun accept(old: String, new: String): String {
        if (new.length != old.length + 1) return new
        val i = new.indices.firstOrNull { it >= old.length || old[it] != new[it] } ?: return new
        if (new.removeRange(i, i + 1) != old) return new // not a plain insertion
        val ch = new[i]
        return when {
            ch in '0'..'9' -> new
            (ch == '.' || ch == ',') && old.none { it == '.' || it == ',' } -> new
            else -> old
        }
    }

    /** What Enter and the IME Done action submit: the trimmed typed text, or null when there is nothing to submit. */
    fun submission(text: String): String? = text.trim().takeIf { it.isNotEmpty() && it.any { c -> c in '0'..'9' } }
}
