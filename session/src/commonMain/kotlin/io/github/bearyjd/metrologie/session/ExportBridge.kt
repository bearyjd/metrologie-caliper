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
import io.github.bearyjd.metrologie.export.PlaceholderPolicy

/**
 * Translates a [ModelIR] of the constraint engine's templates into the vocabulary `:export` builds geometry from.
 *
 * `:export` knows `rect_plate_4_holes` (L W T d ex px, and ey py), `rect_block` (L W H) and the cylinders (D L, hollow ones
 * with Di and Hb); the engine's templates are `plate_rect_holes_2x2` (L W T d ex sx ey sy), `block` (L W T) and the cylinders
 * (D H, Di, Hb). A plate with any other number of holes, or with 2 x 2 holes that do not share one diameter and a regular grid, is
 * `rect_plate_hole_grid`. This mapping lives here, in the only module that sees both, rather than in either of them.
 * `stepped_shaft_<n>`, `slot_plate` and `l_bracket` have the same id and names on both sides. Templates without a mapping pass through
 * unchanged and `:export` refuses them with its own "unsupported template" reason.
 */
internal object ExportBridge {
    private class Mapping(val templateId: String, val renames: Map<String, String>, val discrete: Map<String, String> = emptyMap())

    private val plate = Regex("^plate_rect_holes_(\\d+)x(\\d+)$")
    private val pitches = mapOf("sx" to "px", "sy" to "py")

    /** [names]: the parameters the model has. Turning off an assumption takes the ones it shares out of it. */
    private fun mappingOf(templateId: String, names: Set<String>): Mapping? = when (templateId) {
        "block" -> Mapping("rect_block", mapOf("T" to "H"))
        "cylinder", "cylinder_hollow", "cylinder_hollow_blind" -> Mapping(templateId, mapOf("H" to "L"))
        else -> plate.matchEntire(templateId)?.destructured?.let { (nx, ny) ->
            if (nx == "2" && ny == "2" && "d" in names && "ex" in names) Mapping("rect_plate_4_holes", pitches, mapOf("nx" to "2"))
            else Mapping("rect_plate_hole_grid", pitches, mapOf("nx" to nx, "ny" to ny))
        }
    }

    fun adapt(ir: ModelIR, instance: TemplateInstance): Pair<ModelIR, TemplateInstance> {
        val m = mappingOf(ir.templateId, ir.parameters.map { it.name }.toSet()) ?: return ir to instance
        val params = ir.parameters.map { p -> m.renames[p.name]?.let { p.copy(name = it) } ?: p }
        val discrete = instance.discrete + m.discrete.mapValues { DiscreteChoice(it.value, Confirmation.CONFIRMED_BY_USER, ValueSource.USER_ASSUMPTION) }
        return ir.copy(templateId = m.templateId, parameters = params) to instance.copy(discrete = discrete)
    }

    /** Resolves the export model, or the reasons it would be refused. [policy] LABEL never refuses on placeholders. [synthetic] is the project's own mark (I-14); [weakerCheck] is the planner's (ADR-0022). */
    fun model(ir: ModelIR, instance: TemplateInstance, evidence: List<Measurement>, policy: PlaceholderPolicy, synthetic: Boolean = false, weakerCheck: Boolean = false): Result<ExportModel> {
        val (air, ainst) = adapt(ir, instance)
        return try {
            Result.success(ExportModel.from(air, ainst, evidence, policy, synthetic, weakerCheck))
        } catch (e: ExportRefused) {
            Result.failure(e)
        }
    }

    /** Reasons an export of [ir] would be refused now; empty when it would be produced (possibly labelled). */
    fun blockers(ir: ModelIR, instance: TemplateInstance, evidence: List<Measurement>): List<String> =
        (model(ir, instance, evidence, PlaceholderPolicy.LABEL).exceptionOrNull() as? ExportRefused)?.reasons.orEmpty()

    fun statusStatement(status: ModelStatus, placeholder: Boolean): String = when {
        status == ModelStatus.VERIFIED && !placeholder -> "Model status VERIFIED: self-consistent within the stated uncertainty. Not an accuracy claim."
        status == ModelStatus.UNDER_CONSTRAINED -> "Model status: under-constrained, so not every dimension is determined." + placeholderTail(placeholder)
        status == ModelStatus.INCONSISTENT -> "Model status: inconsistent: the readings disagree beyond their stated uncertainty." + placeholderTail(placeholder)
        placeholder -> "Model status: determined, unverified. Uncertainties are PLACEHOLDERS; exports are labelled and make no accuracy claim."
        else -> "Model status: determined, unverified (not an accuracy claim)."
    }

    private fun placeholderTail(placeholder: Boolean) = if (placeholder) " Uncertainties are PLACEHOLDERS; no accuracy is claimed." else " Not an accuracy claim."
}
