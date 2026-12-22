package io.github.bearyjd.metrologie.feature.projects

import io.github.bearyjd.metrologie.session.ProjectListItem

/**
 * The phone wizard's typed entries and position, kept outside the wizard dialog so Back, Cancel-less dismissal, rotation and
 * process death do not lose them (LF-6). Entries are the user's own typed guesses (USER_ASSUMPTION priors); this holds no
 * reading, and nothing here is ever copied from another phone. [sketch] is the geometry of
 * the photo sketch; the photo itself is never part of the draft.
 */
data class WizardDraft(
    val step: Int = 0,
    val name: String = "",
    val length: String = "",
    val width: String = "",
    val thickness: String = "",
    val typeOnly: Boolean = false,
    val sketch: SketchDraft? = null,
) {
    /** True when there is nothing worth resuming. */
    val isEmpty: Boolean get() = this == EMPTY || (step == 0 && name.isBlank() && length.isBlank() && width.isBlank() && thickness.isBlank() && !typeOnly && sketch == null)

    /** Moves the wizard to another step, forward or Back. Everything entered stays, the sketch too. */
    internal fun goTo(step: Int): WizardDraft = copy(step = step.coerceIn(0, WIZARD_STEPS - 1))

    /**
     * The sketch in the scale of the length and width typed now; null without a sketch, and null while there is no usable length and
     * width: the photo step cannot show the sketch then, and a sketch the user cannot see is not put into a project.
     */
    internal fun sketchNow(): SketchDraft? {
        val l = sizeMm(length); val w = sizeMm(width)
        return if (l == null || w == null) null else sketch?.forSize(l, w)
    }

    /** Flat form for the saved-state bundle (rotation, process death): six entries, then the sketch's when there is one. */
    fun encode(): List<String> = listOf(step.toString(), name, length, width, thickness, typeOnly.toString()) + sketch?.encode().orEmpty()

    companion object {
        val EMPTY = WizardDraft()

        private const val ENTRIES = 6

        /**
         * Defensive: anything malformed yields [EMPTY]; the step is clamped to the wizard's range. A draft from before the sketch was kept
         * has six entries and loads without one; a malformed sketch is left out and the typed entries stay.
         */
        fun decode(saved: List<String>?): WizardDraft {
            if (saved == null || saved.size < ENTRIES) return EMPTY
            val step = saved[0].toIntOrNull() ?: return EMPTY
            return WizardDraft(step.coerceIn(0, WIZARD_STEPS - 1), saved[1].take(MAX_NAME_LENGTH), saved[2].take(7), saved[3].take(7), saved[4].take(7), saved[5] == "true",
                if (saved.size == ENTRIES) null else SketchDraft.decode(saved.drop(ENTRIES)))
        }
    }
}

/**
 * The step a draft reopens at from Home. Never past the photo step: the sketch cannot be changed once the project exists, so the
 * user sees what was kept of it before starting. (A rotation does not reopen the draft; the wizard stays on its step.)
 */
fun resumeStep(step: Int): Int = step.coerceIn(0, STEP_PHOTO)

/** A typed size in millimetres, comma or point; null unless it is a finite number above zero. */
internal fun sizeMm(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }

/** A "continue where you left off" entry on Home. */
sealed interface ResumeCard {
    /** An unfinished phone-case wizard; [name] is blank when the phone was not named yet. */
    data class Draft(val name: String, val step: Int) : ResumeCard
    /** A project that is open in the session. */
    data class OpenProject(val title: String) : ResumeCard
    /** An unfinished "Photograph something" (ADR-0018); [points] is how many outline points were tapped so far. */
    data class Photo(val points: Int) : ResumeCard
}

/** Cards to show on Home, draft first. Empty when nothing is in progress. */
fun resumeCards(draft: WizardDraft, openProject: ProjectListItem?, photo: PhotoDraft = PhotoDraft.EMPTY): List<ResumeCard> = buildList {
    if (!draft.isEmpty) add(ResumeCard.Draft(draft.name.trim(), resumeStep(draft.step)))
    if (!photo.isEmpty) add(ResumeCard.Photo(photo.outline?.taps?.size ?: 0))
    // The photographed part's own project is the same piece of work as its draft: one card, not two.
    if (openProject != null && (photo.isEmpty || photo.projectId != openProject.id)) add(ResumeCard.OpenProject(openProject.title))
}
