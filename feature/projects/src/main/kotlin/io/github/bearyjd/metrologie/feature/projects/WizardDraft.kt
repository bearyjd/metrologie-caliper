package io.github.bearyjd.metrologie.feature.projects

import io.github.bearyjd.metrologie.session.ProjectListItem

/**
 * The phone wizard's typed entries and position, kept outside the wizard dialog so Back, Cancel-less dismissal, rotation and
 * process death do not lose them (LF-6). Entries are the user's own typed guesses (USER_ASSUMPTION priors); this holds no
 * reading, and nothing here is ever copied from another phone. The photo sketch is not part of the draft (it is not saved).
 */
data class WizardDraft(
    val step: Int = 0,
    val name: String = "",
    val length: String = "",
    val width: String = "",
    val thickness: String = "",
    val typeOnly: Boolean = false,
) {
    /** True when there is nothing worth resuming. */
    val isEmpty: Boolean get() = this == EMPTY || (step == 0 && name.isBlank() && length.isBlank() && width.isBlank() && thickness.isBlank() && !typeOnly)

    /** Flat form for the saved-state bundle (rotation, process death). */
    fun encode(): List<String> = listOf(step.toString(), name, length, width, thickness, typeOnly.toString())

    companion object {
        val EMPTY = WizardDraft()

        /** Defensive: anything malformed yields [EMPTY]; the step is clamped to the wizard's range. */
        fun decode(saved: List<String>?): WizardDraft {
            if (saved == null || saved.size != 6) return EMPTY
            val step = saved[0].toIntOrNull() ?: return EMPTY
            return WizardDraft(step.coerceIn(0, WIZARD_STEPS - 1), saved[1].take(MAX_NAME_LENGTH), saved[2].take(7), saved[3].take(7), saved[4].take(7), saved[5] == "true")
        }
    }
}

/**
 * The step a draft reopens at. The photo sketch and the chosen caliper are not kept, so a draft never resumes past the photo
 * step (the Go step would then start a project without the sketch the user drew). Resuming at the photo step shows the
 * photo step again.
 */
fun resumeStep(step: Int): Int = step.coerceIn(0, STEP_PHOTO)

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
