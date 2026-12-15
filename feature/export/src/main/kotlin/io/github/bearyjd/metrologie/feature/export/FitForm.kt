package io.github.bearyjd.metrologie.feature.export

import io.github.bearyjd.metrologie.core.model.FitProfile
import io.github.bearyjd.metrologie.export.CaseDesign
import io.github.bearyjd.metrologie.export.FitCoupon

/** Plain logic of the phone-case fit fields (unit tested). Nothing is filled in or suggested (DECISIONS D12). */

/** The fit fields as typed. */
internal data class FitForm(
    val printer: String = "",
    val material: String = "",
    /** Clearance of the case, millimetres per side. */
    val fit: String = "",
    val wall: String = "",
    val lip: String = "",
    /** The coupon's clearances, separated by spaces or semicolons. */
    val coupon: String = "",
)

/** What [FitForm] asks for. With any [problems], nothing is asked for and each one says why. */
internal data class FitChoice(val profile: FitProfile?, val couponMm: List<Double>?, val problems: List<String>)

/**
 * A plain decimal with a point or a comma: no exponent, suffix, NaN or infinity, all of which `toDouble` would take.
 * `[0-9]`, not `\d`: on Android `\d` also matches the digits of other scripts, which `toDouble` throws on.
 */
internal val DECIMAL = Regex("[+-]?([0-9]+([.,][0-9]+)?|[.,][0-9]+)")
private val SEPARATORS = Regex("[\\s;]+")

/**
 * Reads the fit fields for an export of [groups]. The bounds are those of the writers ([CaseDesign.problems],
 * [FitCoupon.problems]); they are not repeated here.
 */
internal fun readFit(form: FitForm, groups: Set<ExportGroup>): FitChoice {
    val problems = mutableListOf<String>()
    fun number(what: String, typed: String): Double? {
        val text = typed.trim()
        if (text.isEmpty()) return null
        if (DECIMAL.matches(text)) return text.replace(',', '.').toDouble()
        problems += "$what: '$text' is not a number"
        return null
    }

    var profile: FitProfile? = null
    if (listOf(form.printer, form.material, form.fit, form.wall, form.lip).any { it.isNotBlank() }) {
        val fit = number("case clearance", form.fit)
        val wall = number("wall", form.wall)
        val lip = number("lip", form.lip)
        if (form.fit.isBlank())
            problems += "type the case clearance: it is part of a fit profile, with the printer, material, wall and lip"
        // Without a usable clearance the other fields are still checked, against a clearance that is always accepted.
        val typed = FitProfile(form.printer.trim(), form.material.trim(), fit ?: 0.0, wall, lip)
        problems += CaseDesign.problems(typed)
        if (ExportGroup.SCRIPTS !in groups && ExportGroup.MESHES !in groups)
            problems += "a fit profile changes the case files: select Scripts or Meshes"
        profile = typed.takeIf { fit != null }
    }

    var coupon: List<Double>? = null
    if (form.coupon.isNotBlank()) {
        val tokens = form.coupon.split(SEPARATORS).filter { it.isNotEmpty() }
        val numbers = tokens.mapNotNull { number("coupon clearance", it) }
        if (numbers.size < tokens.size) problems += "separate the coupon's clearances with spaces or semicolons"
        else problems += FitCoupon.problems(numbers)
        if (ExportGroup.MESHES !in groups) problems += "a fit coupon is printed from its STL: select Meshes"
        coupon = numbers
    }

    return if (problems.isEmpty()) FitChoice(profile, coupon, problems) else FitChoice(null, null, problems)
}

/** Each coupon piece as (number of holes through it, its clearance), in the order of the request. */
internal fun couponPieces(piecesMm: List<Double>): List<Pair<Int, String>> =
    piecesMm.mapIndexed { i, mm -> i + 1 to mm.toString().removeSuffix(".0") }
