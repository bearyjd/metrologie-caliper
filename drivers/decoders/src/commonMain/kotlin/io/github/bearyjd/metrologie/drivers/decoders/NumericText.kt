package io.github.bearyjd.metrologie.drivers.decoders

import io.github.bearyjd.metrologie.core.model.Decimal
import io.github.bearyjd.metrologie.core.model.Dimension
import io.github.bearyjd.metrologie.core.model.DisplayFormat
import io.github.bearyjd.metrologie.core.model.Magnitude
import io.github.bearyjd.metrologie.core.model.Quantity

/** Unit named in text from an instrument or typed by the user. */
enum class TextUnit(val label: String) { MM("mm"), INCH("in"), DEG("deg") }

/**
 * A number parsed from text, in the unit it was written in. [decimals] is the number of fraction digits written
 * (what the instrument displayed), [unit] is null when the text had no unit.
 */
data class ParsedNumber(val value: Decimal, val decimals: Int, val unit: TextUnit?, val consumed: String)

sealed interface NumberParse {
    data class Ok(val number: ParsedNumber) : NumberParse
    data class Fail(val reason: String) : NumberParse
}

/**
 * Locale-tolerant number-with-optional-unit parser used by the HID wedge and manual entry.
 * Rules (HYPOTHESIS until the real caliper's output is logged): one separator kind alone is the decimal mark
 * (so `1,234` is 1.234, the caliper context); with both kinds present the last one is the decimal mark;
 * several of the same kind is rejected as ambiguous. Never throws.
 */
object NumericText {
    private val unitWords = mapOf(
        "mm" to TextUnit.MM, "in" to TextUnit.INCH, "inch" to TextUnit.INCH, "inches" to TextUnit.INCH,
        "\"" to TextUnit.INCH, "”" to TextUnit.INCH, "''" to TextUnit.INCH,
        "deg" to TextUnit.DEG, "°" to TextUnit.DEG, "degree" to TextUnit.DEG, "degrees" to TextUnit.DEG,
    )

    fun parse(input: String, altMinus: Set<Char> = emptySet()): NumberParse {
        val s = buildString {
            for (c in input) append(
                when {
                    c == '−' || c == '–' -> '-'
                    c in altMinus -> '-'
                    c.code < 32 || c == ' ' || c == ' ' -> ' '
                    else -> c
                },
            )
        }.trim()
        if (s.isEmpty()) return NumberParse.Fail("empty text")
        var i = 0
        var neg = false
        if (s[i] == '-' || s[i] == '+') { neg = s[i] == '-'; i++ }
        while (i < s.length && s[i] == ' ') i++
        val start = i
        while (i < s.length && (s[i].isAsciiDigit() || s[i] == '.' || s[i] == ',')) i++
        val token = s.substring(start, i).trimEnd('.', ',')
        if (token.none { it.isAsciiDigit() }) return NumberParse.Fail("no number in '${s.take(40)}'")
        val rest = s.substring(i).trim().trimEnd('.', ',').trim()
        val dots = token.count { it == '.' }
        val commas = token.count { it == ',' }
        val decimalChar: Char? = when {
            dots == 0 && commas == 0 -> null
            dots > 0 && commas > 0 -> if (token.lastIndexOf('.') > token.lastIndexOf(',')) '.' else ','
            dots == 1 -> '.'
            commas == 1 -> ','
            else -> return NumberParse.Fail("ambiguous separators in '$token'")
        }
        val grouping = if (decimalChar == '.') ',' else '.'
        val cleaned = if (dots > 0 && commas > 0) token.replace(grouping.toString(), "") else token
        val normalized = if (decimalChar == null) cleaned else cleaned.replace(decimalChar, '.')
        if (normalized.count { it == '.' } > 1 || normalized.startsWith(".") && normalized.length == 1) {
            return NumberParse.Fail("ambiguous separators in '$token'")
        }
        val text = (if (normalized.startsWith(".")) "0$normalized" else normalized)
        val dec = try { Decimal.parse((if (neg) "-" else "") + text) } catch (e: IllegalArgumentException) {
            return NumberParse.Fail("number out of range: '$token'")
        }
        val unit = if (rest.isEmpty()) null else unitWords[rest.lowercase()] ?: return NumberParse.Fail("unrecognised text after number: '${rest.take(20)}'")
        return NumberParse.Ok(ParsedNumber(dec, dec.scale, unit, s))
    }

    private fun Char.isAsciiDigit() = this in '0'..'9'
}

/** Exact unit conversion to canonical units (mm, degrees). */
object Units {
    /** inch x 25.4 = x254 / 10, exact. Null on overflow. */
    fun inchToMm(d: Decimal): Decimal? {
        if (d.scale + 1 > 18) return null
        if (d.unscaled > Long.MAX_VALUE / 254 || d.unscaled < Long.MIN_VALUE / 254) return null
        return Decimal(d.unscaled * 254, d.scale + 1)
    }

    /** Canonical quantity and display format for a parsed number; null if it cannot be represented. */
    fun canonical(d: Decimal, unit: TextUnit, decimals: Int = d.scale): Pair<Quantity, DisplayFormat>? = when (unit) {
        TextUnit.MM -> Quantity(Magnitude.Exact(d), Dimension.LENGTH) to DisplayFormat("mm", decimals)
        TextUnit.INCH -> inchToMm(d)?.let { Quantity(Magnitude.Exact(it), Dimension.LENGTH) to DisplayFormat("in", decimals) }
        TextUnit.DEG -> Quantity(Magnitude.Exact(d), Dimension.ANGLE) to DisplayFormat("deg", decimals)
    }
}
