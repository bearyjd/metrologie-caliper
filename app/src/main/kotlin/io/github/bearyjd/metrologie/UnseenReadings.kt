package io.github.bearyjd.metrologie

import io.github.bearyjd.metrologie.core.model.CaptureMethod
import io.github.bearyjd.metrologie.core.model.PlanItemId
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

    /**
     * The unconfirmed caliper readings that are new since the last call and not on the screen, oldest first. Call it for every state,
     * also while everything is shown. What a project holds when it is opened is not new. [shown] tells whether the screen shows a reading.
     */
    fun next(state: SessionViewState, shown: (CaptureView) -> Boolean): List<CaptureView> {
        val id = state.project?.id
        val opened = id != project
        if (opened) { project = id; known.clear() }
        val new = state.captures.filter { known.add(it.id) }
        return if (opened) emptyList() else new.filter { it.method != CaptureMethod.MANUAL_ENTRY && it.status != CaptureStatus.CONFIRMED && !shown(it) }
    }
}

/** Whether [dest] shows [c]. [photoItems]: the dimensions whose readings "Photograph something" shows now; empty while it is closed. */
internal fun showsReading(dest: Dest, photoItems: Set<PlanItemId>, c: CaptureView): Boolean = when (dest) {
    Dest.GUIDED, Dest.REVIEW -> true
    Dest.PROJECTS -> c.planItemId in photoItems
    else -> false
}
