package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.drivers.decoders.NumberParse
import io.github.bearyjd.metrologie.drivers.decoders.NumericText
import io.github.bearyjd.metrologie.drivers.decoders.TextUnit
import kotlin.math.abs
import kotlin.math.round

/** One dimension of the open model that a reading of its print can be held against. */
public data class ComparableDimension(
    val name: String,
    val label: String,
    /** The model's value, rounded to the 0.001 mm it is shown with, so that the shown numbers add up. */
    val valueMm: Double,
    val valueClass: ValueClass,
    /** False for hole centres and pitches: no jaw touches a centre, so the number to type has to be worked out from wall readings. */
    val readDirectly: Boolean,
)

/** Where a number of the comparison that is not the model's comes from. The model's own numbers carry their [ValueClass]. */
public enum class PrintValueOrigin {
    /** Typed by the user as a reading of the print. Not a `Measurement`: it has no value class, id or ledger entry. */
    TYPED_PRINT_READING,

    /** Calculated: typed reading minus model value. */
    CALCULATED_DIFFERENCE,
}

public enum class PrintDifference { PRINT_LARGER, PRINT_SMALLER, SAME }

public sealed interface PrintComparisonResult {
    /** Nothing typed. */
    public data object Empty : PrintComparisonResult

    /** The text is not a usable length. [reason] is for the user. */
    public data class NotUsable(val reason: String) : PrintComparisonResult

    /** [differenceMm] is print minus model: positive when the print is larger. Both numbers are rounded to 0.001 mm. */
    public data class Difference(val printMm: Double, val differenceMm: Double) : PrintComparisonResult {
        val kind: PrintDifference
            get() = if (differenceMm > 0) PrintDifference.PRINT_LARGER else if (differenceMm < 0) PrintDifference.PRINT_SMALLER else PrintDifference.SAME
        val printOrigin: PrintValueOrigin get() = PrintValueOrigin.TYPED_PRINT_READING
        val differenceOrigin: PrintValueOrigin get() = PrintValueOrigin.CALCULATED_DIFFERENCE
    }
}

/**
 * "Compare print to model" (BACKLOG E5-9): typed readings of a printed part minus the model's dimensions. For information only,
 * not a validation: no limit, no pass or fail, and no uncertainty is claimed for the difference.
 *
 * Pure functions of what is already on the screen. Nothing here is a [UserEvent], so a typed value has no way to the ledger, the
 * estimator or the part's readings. Readings that a connected caliper sends meanwhile are kept out by [UserEvent.SetPrintComparison].
 */
public object PrintComparison {
    /** Longest print reading accepted (ASSUMED: far beyond any caliper or printer; it only catches a slipped digit). */
    public const val MAX_READING_MM: Double = 10_000.0

    /** The dimensions the readings fix. One that is not determined is a template guess, so there is nothing to compare a print with. */
    public fun dimensions(g: GuidanceState): List<ComparableDimension> = g.outputs.filter { it.determined }.map {
        ComparableDimension(it.name, it.label, microns(it.valueMm) / 1000.0, it.valueClass, !isCentreOrPitch(it.name))
    }

    /** Labels of the dimensions left out of [dimensions]. */
    public fun undetermined(g: GuidanceState): List<String> = g.outputs.filterNot { it.determined }.map { it.label }

    /** [typed] is read like any typed reading (mm unless it names inches), then compared with [dimension]. */
    public fun compare(dimension: ComparableDimension, typed: String): PrintComparisonResult {
        if (typed.isBlank()) return PrintComparisonResult.Empty
        val n = when (val p = NumericText.parse(typed)) {
            is NumberParse.Fail -> return PrintComparisonResult.NotUsable(p.reason)
            is NumberParse.Ok -> p.number
        }
        val mm = when (n.unit) {
            null, TextUnit.MM -> n.value.asDouble
            TextUnit.INCH -> n.value.asDouble * 25.4
            TextUnit.DEG -> return PrintComparisonResult.NotUsable("a length is needed")
        }
        if (mm <= 0.0) return PrintComparisonResult.NotUsable("a length above zero is needed")
        if (mm > MAX_READING_MM) return PrintComparisonResult.NotUsable("too long for a caliper reading")
        val print = microns(mm)
        return PrintComparisonResult.Difference(print / 1000.0, (print - microns(dimension.valueMm)) / 1000.0)
    }

    private fun microns(mm: Double): Long = (if (mm < 0) -round(abs(mm) * 1000) else round(mm * 1000)).toLong()

    private val centreOrPitch = Regex("^(hole_[xy]_\\d+_\\d+|pitch_[xy])$")
    private fun isCentreOrPitch(name: String) = centreOrPitch.matches(name)
}
