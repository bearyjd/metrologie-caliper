package io.github.bearyjd.metrologie.feature.export

import androidx.annotation.StringRes
import io.github.bearyjd.metrologie.session.PrintComparisonResult
import io.github.bearyjd.metrologie.session.PrintDifference
import io.github.bearyjd.metrologie.session.PrintValueOrigin
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.ui.design.ValueFormat

/** Plain logic of the "Compare print to model" screen (unit tested). */

/** The difference with its sign always written: `+0.120`, `-0.080`, `0.000`. */
internal fun signedMm(mm: Double): String = ValueFormat.mm(mm, 3).let { if (mm > 0) "+$it" else it }

/** The words beside the signed number, so the direction never rests on the sign alone. */
@StringRes
internal fun differenceText(d: PrintComparisonResult.Difference): Int = when (d.kind) {
    PrintDifference.PRINT_LARGER -> R.string.compare_larger
    PrintDifference.PRINT_SMALLER -> R.string.compare_smaller
    PrintDifference.SAME -> R.string.compare_same
}

/** The provenance label of a number that is not the model's (the model's numbers carry a value-class chip). */
@StringRes
internal fun originText(o: PrintValueOrigin): Int = when (o) {
    PrintValueOrigin.TYPED_PRINT_READING -> R.string.compare_origin_typed
    PrintValueOrigin.CALCULATED_DIFFERENCE -> R.string.compare_origin_calculated
}

/**
 * Whether what gets printed may be a case around the object: then the model's sizes are not the print's. True for every block
 * (each block export also holds a case), a tapped outline, and a bundle with case files.
 */
internal fun caseNoteNeeded(state: SessionViewState): Boolean =
    state.project?.templateId == "block" || state.outline != null || caseShare(state.export.last) != null
