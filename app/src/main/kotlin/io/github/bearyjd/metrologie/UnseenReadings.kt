package io.github.bearyjd.metrologie

import androidx.annotation.StringRes
import io.github.bearyjd.metrologie.core.model.CaptureMethod
import io.github.bearyjd.metrologie.feature.guided.GuidedMapping
import io.github.bearyjd.metrologie.feature.projects.PhotoReadingsShown
import io.github.bearyjd.metrologie.session.CaptureId
import io.github.bearyjd.metrologie.session.CaptureStatus
import io.github.bearyjd.metrologie.session.CaptureView
import io.github.bearyjd.metrologie.session.SessionViewState

/**
 * Finds the readings a caliper put into the open project while the screen did not show them, so that the app can say so. A reading
 * goes into the open project whatever screen is up; without a word the user would not know that it was kept, or where.
 */
internal class UnseenReadings {
    private var project: String? = null
    private val known = HashSet<CaptureId>()
    private var before: List<CaptureView> = emptyList()

    /** [replaced]: the unconfirmed reading of the same dimension that [reading] took the place of, or null. */
    data class Unseen(val reading: CaptureView, val replaced: CaptureView?)

    /**
     * The caliper readings that are new since the last call and not on the screen, oldest first; also one that a timed confirmation has
     * accepted by now. Not those the user made on the screen (typed, or a live value captured with a tap). Call it for every state, also
     * while everything is shown. What a project holds when it is opened is not new. [shown] tells whether the screen shows a reading.
     */
    fun next(state: SessionViewState, shown: (CaptureView) -> Boolean): List<Unseen> {
        val id = state.project?.id
        val opened = id != project
        if (opened) { project = id; known.clear(); before = emptyList() } // ids start again in every project
        val new = state.captures.filter { known.add(it.id) }
        val gone = before.filter { b -> b.status == CaptureStatus.AWAITING_CONFIRMATION && state.captures.none { it.id == b.id } }
        before = state.captures
        if (opened) return emptyList()
        return new.filter { it.method != CaptureMethod.MANUAL_ENTRY && it.method != CaptureMethod.STREAM_USER_TAP && !shown(it) }
            .map { c -> Unseen(c, gone.lastOrNull { c.planItemId != null && it.planItemId == c.planItemId }) }
    }
}

/** Whether [dest] shows [c], one of [captures]. [photo]: what "Photograph something" shows now; nothing while it is closed. */
internal fun showsReading(dest: Dest, photo: PhotoReadingsShown, captures: List<CaptureView>, c: CaptureView): Boolean = when (dest) {
    Dest.REVIEW -> true
    // Measure shows one open reading at a time; another one waits behind it.
    Dest.GUIDED -> c.status == CaptureStatus.CONFIRMED || c.id == GuidedMapping.pendingCapture(captures)?.id
    Dest.PROJECTS -> if (c.planItemId == null) photo.unassigned else c.planItemId in photo.items
    else -> false
}

/** The message for one reading: value (1), project (2) and, when it took the place of another one, that value (3). */
@StringRes
internal fun unseenText(u: UnseenReadings.Unseen): Int {
    // Confirmed by the timer, or about to be: "not confirmed" would be wrong a moment later.
    val timed = u.reading.status == CaptureStatus.CONFIRMED || u.reading.autoConfirmInMs != null
    return when {
        timed && u.replaced != null -> R.string.reading_saved_timed_replaced
        timed -> R.string.reading_saved_timed
        u.replaced != null -> R.string.reading_saved_replaced
        else -> R.string.reading_saved_unseen
    }
}
