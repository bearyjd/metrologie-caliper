package io.github.bearyjd.metrologie.ui.design

import io.github.bearyjd.metrologie.core.model.ValueClass

/**
 * Pure text formatting for values (VIEWFINDER_UX 3.3). The text of a value changes with its class, so the class is
 * never carried by colour alone: MEASURED plain, INFERRED in parentheses, ESTIMATED with a tilde, ASSUMED with `=`.
 * Digits come from the caller verbatim; nothing is rounded here (display resolution is not accuracy).
 */
object ValueFormat {
    fun forClass(valueText: String, unit: String, cls: ValueClass): String {
        val u = if (unit.isEmpty()) "" else " $unit"
        return when (cls) {
            ValueClass.MEASURED -> "$valueText$u"
            ValueClass.INFERRED -> "($valueText)$u"
            ValueClass.ESTIMATED -> "≈ $valueText$u"
            ValueClass.ASSUMED -> "$valueText$u ="
        }
    }

    /** `0.01 mm` from a displayed reading such as `12.34`, or null when the text has no decimal digits to count. */
    fun resolutionFromDisplay(text: String, unit: String): String? {
        val t = text.trim().removePrefix("+").removePrefix("-")
        if (t.isEmpty() || !t.all { it.isDigit() || it == '.' } || t.count { it == '.' } > 1) return null
        val decimals = if ('.' in t) t.substringAfter('.').length else 0
        val step = if (decimals == 0) "1" else "0." + "0".repeat(decimals - 1) + "1"
        return if (unit.isEmpty()) step else "$step $unit"
    }

    /** Applies the status text channel: `? ` after a captured value, `! ` before a conflicting one. */
    fun withStatus(valueText: String, status: StatusKind): String = status.valuePrefix + valueText + status.valueSuffix

    /** Millimetres with a fixed number of decimals (used only for derived numbers such as sigma, never for readings). */
    fun mm(v: Double, decimals: Int = 3): String {
        val neg = v < 0
        var scale = 1L
        repeat(decimals) { scale *= 10 }
        val n = kotlin.math.round(kotlin.math.abs(v) * scale).toLong()
        val ip = n / scale
        val fp = (n % scale).toString().padStart(decimals, '0')
        return (if (neg && n != 0L) "-" else "") + ip + (if (decimals > 0) ".$fp" else "")
    }
}
