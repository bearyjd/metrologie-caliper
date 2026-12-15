package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.DiscreteChoice
import io.github.bearyjd.metrologie.core.model.Measurement
import io.github.bearyjd.metrologie.core.model.ModelIR
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.TemplateInstance
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.export.ExportModel
import io.github.bearyjd.metrologie.export.ExportRefused
import io.github.bearyjd.metrologie.export.PartGeometry
import io.github.bearyjd.metrologie.export.PlaceholderPolicy

/**
 * Translates a [ModelIR] of the constraint engine's templates into the vocabulary `:export` builds geometry from.
 *
 * `:export` knows `rect_plate_4_holes` (L W T d ex px), `rect_plate_hole_grid` (the engine's plate names, any grid),
 * `rect_block` (L W H), `cylinder` (D L), `cylinder_hollow` (D L Di) and `cylinder_hollow_blind` (D L Di Hb); the engine's
 * templates are `plate_rect_holes_<nx>x<ny>`, `block` (L W T), `cylinder` (D H) and the two bored cylinders under the same
 * ids (D H Di, and Hb). A 2x2 plate with a shared diameter and a regular grid is the four-hole plate; every other plate
 * keeps its names and is the hole grid. `slot_plate` (L W T sw sl ex ey), `stepped_shaft_<n>` (D_k l_k) and `l_bracket`
 * (A B Wd t1 t2) are the same in both, so they need no mapping.
 * This mapping lives here, in the only module that sees both, rather than in either of them. Templates without a mapping
 * pass through unchanged, and `:export` refuses those it does not know with its own "unsupported template" reason.
 */
internal object ExportBridge {
    private class Mapping(val templateId: String, val renames: Map<String, String>, val discrete: Map<String, String> = emptyMap())

    private val PLATE = Regex("^plate_rect_holes_(\\d+)x(\\d+)$")

    /** The parameters the four-hole plate is built from; a relaxed assumption takes some of them out of the model. */
    private val FOUR_HOLE_GRID = listOf("d", "ex", "ey", "sx", "sy")

    private fun plateMapping(nx: String, ny: String, names: Set<String>): Mapping {
        val discrete = mapOf("nx" to nx, "ny" to ny)
        return if (nx == "2" && ny == "2" && names.containsAll(FOUR_HOLE_GRID)) {
            Mapping("rect_plate_4_holes", mapOf("sx" to "px", "sy" to "py"), discrete)
        } else Mapping("rect_plate_hole_grid", emptyMap(), discrete)
    }

    private fun mappingOf(templateId: String, names: Set<String>): Mapping? = when (templateId) {
        "block" -> Mapping("rect_block", mapOf("T" to "H"))
        "cylinder", "cylinder_hollow", "cylinder_hollow_blind" -> Mapping(templateId, mapOf("H" to "L"))
        else -> PLATE.matchEntire(templateId)?.let { plateMapping(it.groupValues[1], it.groupValues[2], names) }
    }

    fun adapt(ir: ModelIR, instance: TemplateInstance): Pair<ModelIR, TemplateInstance> {
        val m = mappingOf(ir.templateId, ir.parameters.mapTo(HashSet()) { it.name }) ?: return ir to instance
        val params = ir.parameters.map { p -> m.renames[p.name]?.let { p.copy(name = it) } ?: p }
        val discrete = instance.discrete + m.discrete.mapValues { DiscreteChoice(it.value, Confirmation.CONFIRMED_BY_USER, ValueSource.USER_ASSUMPTION) }
        return ir.copy(templateId = m.templateId, parameters = params) to instance.copy(discrete = discrete)
    }

    /** Whether a model of this engine template is exported as a block, the only part that gets a phone case. */
    fun hasPhoneCase(templateId: String): Boolean = mappingOf(templateId, emptySet())?.templateId == PartGeometry.BLOCK

    /** The engine's name of each parameter of [ir] that an export writes under another one, by the exported name. */
    fun engineNames(ir: ModelIR): Map<String, String> =
        mappingOf(ir.templateId, ir.parameters.mapTo(HashSet()) { it.name })?.renames?.entries?.associate { (engine, exported) -> exported to engine }.orEmpty()

    /** Resolves the export model, or the reasons it would be refused. [policy] LABEL never refuses on placeholders. */
    fun model(
        ir: ModelIR, instance: TemplateInstance, evidence: List<Measurement>, policy: PlaceholderPolicy,
        sizesNotApplied: List<String> = emptyList(), synthetic: Boolean = false,
    ): Result<ExportModel> {
        val (air, ainst) = adapt(ir, instance)
        return try {
            Result.success(ExportModel.from(air, ainst, evidence, policy, sizesNotApplied, synthetic))
        } catch (e: ExportRefused) {
            Result.failure(e)
        }
    }

    /** Reasons an export of [ir] would be refused now; empty when it would be produced (possibly labelled). */
    fun blockers(ir: ModelIR, instance: TemplateInstance, evidence: List<Measurement>): List<String> =
        (model(ir, instance, evidence, PlaceholderPolicy.LABEL).exceptionOrNull() as? ExportRefused)?.reasons.orEmpty()

    /** Why no solid can be built from [ir]; empty when one can. */
    fun geometryRefusal(ir: ModelIR, instance: TemplateInstance, evidence: List<Measurement>): List<String> = try {
        PartGeometry.from(model(ir, instance, evidence, PlaceholderPolicy.LABEL).getOrThrow())
        emptyList()
    } catch (e: ExportRefused) {
        e.reasons
    }

    fun statusStatement(status: ModelStatus, placeholder: Boolean): String = when {
        status == ModelStatus.VERIFIED && !placeholder -> "Model status VERIFIED: self-consistent within the stated uncertainty. Not an accuracy claim."
        status == ModelStatus.UNDER_CONSTRAINED -> "Model status: under-constrained, so not every dimension is determined." + placeholderTail(placeholder)
        status == ModelStatus.INCONSISTENT -> "Model status: inconsistent: the readings disagree beyond their stated uncertainty." + placeholderTail(placeholder)
        placeholder -> "Model status: determined, unverified. Uncertainties are PLACEHOLDERS; exports are labelled and make no accuracy claim."
        else -> "Model status: determined, unverified (not an accuracy claim)."
    }

    private fun placeholderTail(placeholder: Boolean) = if (placeholder) " Uncertainties are PLACEHOLDERS; no accuracy is claimed." else " Not an accuracy claim."
}
