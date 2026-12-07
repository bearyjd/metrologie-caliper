package io.github.bearyjd.metrologie.ui.design

import androidx.annotation.StringRes
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.PlanStatus
import io.github.bearyjd.metrologie.core.model.ValueClass

/**
 * Non-colour glyph vocabulary (VIEWFINDER_UX 3.2, 3.3, 6.1). Every status and every provenance class has its own
 * glyph, so none of them depends on colour alone. Drawn by [GlyphIcon].
 */
enum class Glyph {
    CHECK_CIRCLE, PLAY, EMPTY_CIRCLE, WARNING, HALF_CIRCLE, SLASHED_CIRCLE, QUESTION_CIRCLE, SHIELD_CHECK,
    TILDE, FX, LOCK,
}

/** Colour slot of a token. Resolved against [MetrologieColors] so light, dark and high-contrast all work. */
enum class Tone { CONFIRMED, NEXT, PENDING, CONFLICT, UNVERIFIED, WAIVED, ESTIMATED, MEASURED, INFERRED, ASSUMED }

enum class Terminator { FILLED_ARROW, OPEN_ARROW, HOLLOW, NONE }

/**
 * Line geometry that carries meaning besides colour. [dash] is on/off in dp (null = solid); [strokeDp] is the
 * base stroke width; [double] draws two parallel strokes; [zigzag] breaks the line; [dotted] is a dotted line.
 */
data class LineStyle(
    val dash: List<Float>? = null,
    val strokeDp: Float = 2f,
    val double: Boolean = false,
    val zigzag: Boolean = false,
    val wavy: Boolean = false,
    val terminator: Terminator = Terminator.FILLED_ARROW,
)

/**
 * Workflow status of one plan item (what the user should do). Separate axis from provenance ([ProvenanceKind]).
 * Green is reserved for [CONFIRMED] (rule G1).
 */
enum class StatusKind(
    val glyph: Glyph,
    val tone: Tone,
    @StringRes val label: Int,
    val line: LineStyle,
    /** Text shown beside the value so the status survives greyscale: `?` after the value, `!` before, etc. */
    val valuePrefix: String,
    val valueSuffix: String,
) {
    CONFIRMED(Glyph.CHECK_CIRCLE, Tone.CONFIRMED, R.string.status_confirmed, LineStyle(strokeDp = 2f), "", ""),
    NEXT(Glyph.PLAY, Tone.NEXT, R.string.status_next, LineStyle(strokeDp = 4f), "", ""),
    CAPTURED(Glyph.QUESTION_CIRCLE, Tone.NEXT, R.string.status_captured, LineStyle(strokeDp = 1.5f), "", " ?"),
    PENDING(Glyph.EMPTY_CIRCLE, Tone.PENDING, R.string.status_pending, LineStyle(dash = listOf(6f, 4f), strokeDp = 1.5f, terminator = Terminator.OPEN_ARROW), "", ""),
    CONFLICT(Glyph.WARNING, Tone.CONFLICT, R.string.status_conflict, LineStyle(strokeDp = 2f, zigzag = true, terminator = Terminator.OPEN_ARROW), "! ", ""),
    UNVERIFIED(Glyph.HALF_CIRCLE, Tone.UNVERIFIED, R.string.status_unverified, LineStyle(strokeDp = 2f), "", ""),
    WAIVED(Glyph.SLASHED_CIRCLE, Tone.WAIVED, R.string.status_waived, LineStyle(dash = listOf(1f, 3f), strokeDp = 1.5f, terminator = Terminator.NONE), "", ""),
    ;

    companion object {
        /** Pure mapping of the planner's status. [PlanStatus.SUPERSEDED] is shown as pending (it will be retaken). */
        fun of(status: PlanStatus): StatusKind = when (status) {
            PlanStatus.PENDING, PlanStatus.SUPERSEDED -> PENDING
            PlanStatus.ACTIVE -> NEXT
            PlanStatus.CAPTURED -> CAPTURED
            PlanStatus.CONFIRMED -> CONFIRMED
            PlanStatus.WAIVED -> WAIVED
            PlanStatus.CONFLICT -> CONFLICT
        }
    }
}

/**
 * What a number is (ESTIMATED / MEASURED / INFERRED / ASSUMED), separate from workflow status and from confirmation.
 * Four non-colour channels: line pattern, terminator, value text format, badge glyph (VIEWFINDER_UX 3.3).
 */
enum class ProvenanceKind(
    val glyph: Glyph,
    val tone: Tone,
    @StringRes val label: Int,
    @StringRes val hint: Int,
    val line: LineStyle,
) {
    ESTIMATED(Glyph.TILDE, Tone.ESTIMATED, R.string.prov_estimated, R.string.prov_estimated_hint, LineStyle(dash = listOf(2f, 3f), wavy = true, terminator = Terminator.HOLLOW)),
    MEASURED(Glyph.CHECK_CIRCLE, Tone.MEASURED, R.string.prov_measured, R.string.prov_measured_hint, LineStyle()),
    INFERRED(Glyph.FX, Tone.INFERRED, R.string.prov_inferred, R.string.prov_inferred_hint, LineStyle(double = true)),
    ASSUMED(Glyph.LOCK, Tone.ASSUMED, R.string.prov_assumed, R.string.prov_assumed_hint, LineStyle()),
    ;

    companion object {
        fun of(c: ValueClass): ProvenanceKind = when (c) {
            ValueClass.ESTIMATED -> ESTIMATED
            ValueClass.MEASURED -> MEASURED
            ValueClass.INFERRED -> INFERRED
            ValueClass.ASSUMED -> ASSUMED
        }
    }
}

/** The four model states of the status line (VIEWFINDER_UX 6.1). Not a percent. */
enum class ModelStatusStyle(val glyph: Glyph, val tone: Tone, @StringRes val label: Int) {
    UNDER_CONSTRAINED(Glyph.EMPTY_CIRCLE, Tone.PENDING, R.string.model_under_constrained),
    DETERMINED_UNVERIFIED(Glyph.HALF_CIRCLE, Tone.UNVERIFIED, R.string.model_determined_unverified),
    VERIFIED(Glyph.SHIELD_CHECK, Tone.CONFIRMED, R.string.model_verified),
    INCONSISTENT(Glyph.WARNING, Tone.CONFLICT, R.string.model_inconsistent),
    ;

    companion object {
        fun of(s: ModelStatus): ModelStatusStyle = when (s) {
            ModelStatus.UNDER_CONSTRAINED -> UNDER_CONSTRAINED
            ModelStatus.DETERMINED_UNVERIFIED -> DETERMINED_UNVERIFIED
            ModelStatus.VERIFIED -> VERIFIED
            ModelStatus.INCONSISTENT -> INCONSISTENT
        }
    }
}
