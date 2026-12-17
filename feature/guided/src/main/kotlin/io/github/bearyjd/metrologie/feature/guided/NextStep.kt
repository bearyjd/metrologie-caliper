package io.github.bearyjd.metrologie.feature.guided

import io.github.bearyjd.metrologie.session.ExportReadiness
import io.github.bearyjd.metrologie.session.GuidanceItem
import io.github.bearyjd.metrologie.session.GuidanceState
import io.github.bearyjd.metrologie.core.model.ModelStatus

/**
 * What the measure screen offers when no reading is asked right now, so the screen never ends in a dead end.
 * Pure logic (no Compose) so it is tested on the JVM. "Determined" is a completeness statement, not "verified".
 */
sealed interface NextStep {
    /** A reading is asked now (or nothing to add): the ask card is the next step. */
    data object Measure : NextStep

    /** Every dimension is determined (a completeness statement, not verified) and an export would be produced: offer the case. */
    data object SeeCase : NextStep

    /** Every dimension is determined but this template makes no phone case, so no case button is offered (use the Export tab). */
    data object DeterminedNoCase : NextStep

    /** Dimensions are missing. [offer] is a measurement that can still be asked for (null: none left to offer). */
    data class Missing(val labels: List<String>, val offer: GuidanceItem?) : NextStep

    /** All dimensions determined but the export is refused for [reasons] (for example inconsistent readings). */
    data class Blocked(val reasons: List<String>) : NextStep

    companion object {
        fun of(g: GuidanceState, readiness: ExportReadiness, makesCase: Boolean = true, plate: Boolean = false): NextStep {
            val missing = g.parameters.filter { !it.determined }
            if (missing.isEmpty() && g.parameters.isNotEmpty()) {
                return when {
                    g.status == ModelStatus.INCONSISTENT || !readiness.canExport -> Blocked(readiness.blockers.ifEmpty { listOf(g.statusText) })
                    !makesCase -> DeterminedNoCase
                    else -> SeeCase
                }
            }
            if (g.active != null) return Measure
            if (missing.isEmpty()) return Measure // no model parameters at all: nothing to say
            return Missing(missing.map { GuidedMapping.plainLabel(it.label, makesCase, plate) }, g.queue.firstOrNull())
        }
    }
}
