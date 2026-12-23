package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.PlanDecisionKind
import io.github.bearyjd.metrologie.core.model.PlanItemId
import io.github.bearyjd.metrologie.core.model.PlanStatus
import io.github.bearyjd.metrologie.core.model.PlannedMeasurement
import io.github.bearyjd.metrologie.engine.planner.ConflictKind
import io.github.bearyjd.metrologie.engine.planner.WeakerCheck

/** `PlanResult` + session state to [GuidanceState]. Pure; the UI never recomputes any of it. */
internal object GuidanceMapper {
    const val PLACEHOLDER_BANNER: String =
        "Uncertainties are PLACEHOLDERS: no calibration record exists for these instruments, so no value is verified " +
            "and no accuracy is claimed. Display resolution is not accuracy."

    const val PARTLY_CHECKED_BANNER: String =
        "Some uncertainties are PLACEHOLDERS: a gauge-block check covers only outside readings sent by that caliper after the check, " +
            "within the block lengths. Nothing is claimed for the others."

    const val WEAKER_CHECK_OPEN: String =
        "Weaker check: a wrong reading is more likely to go unnoticed on this part until the extra checks in the plan are taken and confirmed."

    const val WEAKER_CHECK: String =
        "Weaker check: on this part a wrong reading is more likely to go unnoticed, even when every check in the plan is taken. " +
            "Measure the dimensions that matter to you again yourself."

    fun build(doc: ProjectDoc, revision: Long, settling: Boolean): GuidanceState {
        val plan = doc.plan
        val items = plan.snapshot.items
        val c = plan.completeness
        val pending = doc.pendingItems()
        val pinned = doc.decisions.lastOrNull { it.kind == PlanDecisionKind.PIN_NEXT }?.planItemId
        val live = doc.accepted().map { it.id }.toSet()
        val diag = plan.analysis.readings.associateBy { it.id }
        val tmpl = doc.template

        fun view(pm: PlannedMeasurement, status: PlanStatus): GuidanceItem {
            val tech = tmpl.technique(pm.technique.id)
            val mid = pm.measurementIds.lastOrNull { it in live }
            val d = mid?.let { diag[it] }
            return GuidanceItem(
                id = pm.id, role = pm.role, status = status, label = tech?.label ?: pm.technique.id, featureId = pm.featureId.v,
                techniqueId = pm.technique.id, jaw = pm.technique.jawMode, instruction = pm.instructions.text, voice = pm.instructions.voiceScript,
                contacts = pm.technique.contactSurfaces, why = plan.explanations[pm.id] ?: "",
                expectedMm = pm.expected?.magnitude?.asDouble, predictedSigmaMm = plan.predictedSigmaMm[pm.id],
                detectionLimitMm = plan.detectionLimitMm[pm.id],
                dependsOn = pm.dependencies.map { DependencyView(it.planItemId, it.kind == io.github.bearyjd.metrologie.core.model.DependencyKind.HARD) },
                alternatives = pm.alternatives.map { it.label }, measurementIds = pm.measurementIds,
                value = d?.let { ItemValueView(it.valueMm, it.predictedMm, it.residualMm, it.sigmaMm, it.standardisedResidual, it.redundancyNumber, it.critical, it.flagged, it.placeholder, mid) },
                pinned = pm.id == pinned,
            )
        }

        val byId = items.associateBy { it.id }
        val activeItem = doc.activeId?.let { byId[it] }
        val active = activeItem?.let { view(it, if (it.id in pending) PlanStatus.CAPTURED else PlanStatus.ACTIVE) }
        val queue = plan.queue.filter { it.id != doc.activeId }.map { view(it, PlanStatus.PENDING) }
        val done = setOf(PlanStatus.CAPTURED, PlanStatus.CONFIRMED, PlanStatus.CONFLICT, PlanStatus.WAIVED)
        val completed = items.filter { it.status in done && it.id != doc.activeId }.map { view(it, it.status) }

        val techToItem = items.associate { it.technique.id to it.id }
        val conflicts = plan.conflicts.map { h ->
            ConflictView(
                kind = if (h.kind == ConflictKind.SUSPECT_READING) ConflictKindView.SUSPECT_READING else ConflictKindView.ASSUMPTION_MISFIT,
                readingIds = h.readingIds, captureIds = h.readingIds.mapNotNull { doc.measurement(it)?.let(doc::captureIdOf) }.distinct(),
                assumptionId = h.assumptionId, proposedItemId = h.proposedTechniqueId?.let { techToItem[it] }, message = h.message,
            )
        }
        val assumptions = plan.analysis.assumptions.map { a ->
            val def = tmpl.assumptions.firstOrNull { it.id == a.id }
            AssumptionView(
                id = a.id, label = a.label, active = a.active, decision = doc.assumptions[a.id]?.decision ?: io.github.bearyjd.metrologie.core.model.Confirmation.PROPOSED,
                testStatus = a.status, testItems = def?.testTechniques?.mapNotNull { techToItem[it] }.orEmpty(), relaxHint = a.relaxHint,
                relaxingResolvesConflict = a.relaxingResolvesConflict,
            )
        }
        val specs = doc.model.parameters.associateBy { it.name }
        val parameters = plan.analysis.parameters.map { p ->
            ParameterView(p.name, specs[p.name]?.label ?: p.name, p.posterior.mean, p.posterior.sigma, p.valueClass, p.isDetermined())
        }
        val outputs = plan.inferred.map { o ->
            OutputView(o.name, o.label, o.valueMm, o.uncertainty.standard, o.valueClass, o.determined, o.key, o.uncertainty.basis, o.uncertainty.isPlaceholder)
        }
        val placeholder = doc.placeholderInPlay()

        return GuidanceState(
            revision = revision, status = c.status, statusText = statusText(c.status, c.determinedParameters, c.parameters, c.redundancy, c.verifiedBlockers),
            completeness = CompletenessView(
                summary = "determined ${c.determinedParameters}/${c.parameters} · verified ${c.checksPassed}/${c.checksPlanned}",
                parameters = c.parameters, determinedParameters = c.determinedParameters, dof = c.dof, redundancy = c.redundancy,
                checksPlanned = c.checksPlanned, checksCaptured = c.checksCaptured, checksPassed = c.checksPassed, openConflicts = c.openConflicts,
                unconfirmed = c.unconfirmed, waived = c.waived, activeAssumptions = c.activeAssumptions, assumptionsPassed = c.assumptionsPassed,
                assumptionsFailed = c.assumptionsFailed, lines = c.lines,
            ),
            active = active, settling = settling, queue = queue, completed = completed,
            modeStrip = plan.modeStrip.map { ModeGroupView(it.jaw, it.count) }, conflicts = conflicts, assumptions = assumptions,
            parameters = parameters, outputs = outputs, banner = if (!placeholder) null else if (doc.checks.isEmpty()) PLACEHOLDER_BANNER else PARTLY_CHECKED_BANNER, verifiedBlockers = c.verifiedBlockers,
            weakerCheck = when (plan.weakerCheck) { null -> null; WeakerCheck.EXTRA_CHECKS_OPEN -> WEAKER_CHECK_OPEN; WeakerCheck.NOT_PRACTICAL -> WEAKER_CHECK },
        )
    }

    /** GUIDED_METROLOGY 9.2 wording: "determined" is a completeness statement, "verified" a consistency statement. */
    fun statusText(status: ModelStatus, determined: Int, n: Int, redundancy: Int, blockers: List<String>): String = when (status) {
        ModelStatus.UNDER_CONSTRAINED -> "$determined of $n dimensions determined. Dimensions marked as estimates are visual priors, not measurements."
        ModelStatus.DETERMINED_UNVERIFIED ->
            if (redundancy <= 0) "All $n dimensions determined. Nothing cross-checks them yet. Add checks to verify."
            else "All $n dimensions determined, not verified" + (blockers.firstOrNull()?.let { ": $it" } ?: ".")
        ModelStatus.VERIFIED -> "Verified: redundant readings and assumption tests agree within the stated uncertainty. This is not an accuracy claim."
        ModelStatus.INCONSISTENT -> "Readings disagree by more than their uncertainty. See the suspects."
    }
}
