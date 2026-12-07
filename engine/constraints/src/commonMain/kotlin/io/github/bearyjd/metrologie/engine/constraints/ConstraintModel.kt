package io.github.bearyjd.metrologie.engine.constraints

import io.github.bearyjd.metrologie.core.model.Assumption
import io.github.bearyjd.metrologie.core.model.AssumptionId
import io.github.bearyjd.metrologie.core.model.AssumptionTestStatus
import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.Estimate
import io.github.bearyjd.metrologie.core.model.ParamRef
import io.github.bearyjd.metrologie.core.model.TemplateInstance
import io.github.bearyjd.metrologie.core.model.ValueSource

/** Value and gradient (with respect to the effective parameters, in their order) of a measurement model. */
public class Linearisation(public val value: Double, public val gradient: DoubleArray)

/** An effective (currently estimated) parameter with its prior. */
public data class ParamSpec(val name: String, val label: String, val group: String, val prior: Estimate)

/**
 * A template instance with its assumptions resolved: the effective parameter vector, the re-parametrisation
 * (eliminated parameters and the expressions that replace them) and measurement models in effective coordinates.
 * Immutable; toggling an assumption returns a new model ([withAssumption]).
 *
 * Priors (visual estimates) are carried here only to condition the estimator and scale coordinates. They never
 * count toward rank or "determined" (ADR-0001, I-8).
 */
public class ConstraintModel(
    public val template: TemplateDef,
    public val instance: TemplateInstance,
    assumptions: List<Assumption>,
    priorOverrides: Map<String, Estimate> = emptyMap(),
) {
    init {
        require(instance.templateId == template.id) { "instance ${instance.id} is for template ${instance.templateId}, not ${template.id}" }
        require(instance.templateHash == template.hash) { "template hash mismatch for ${template.id} (I-20)" }
    }

    /** Assumption records by template assumption id. A record's id is matched as `id` or `<anything>/id`. */
    public val assumptions: List<Assumption> = template.assumptions.map { def ->
        assumptions.firstOrNull { it.id.v == def.id || it.id.v.endsWith("/" + def.id) } ?: defaultAssumption(instance.id, def)
    }
    private val priorOverrides = priorOverrides

    private fun isActive(def: AssumptionDef): Boolean {
        val a = assumptions.first { it.id.v == def.id || it.id.v.endsWith("/" + def.id) }
        return a.active && a.decision != Confirmation.REJECTED && a.decision != Confirmation.SUPERSEDED
    }

    /** Active assumption definitions, in template order. */
    public val activeAssumptions: List<AssumptionDef> = template.assumptions.filter { isActive(it) }

    /** True if the template assumption [defId] is active. */
    public fun isAssumptionActive(defId: String): Boolean = activeAssumptions.any { it.id == defId }

    /** The effective parameters: base parameters not eliminated, plus those introduced by active assumptions. */
    public val parameters: List<ParamSpec>

    /** Eliminated parameter name to the id of the assumption that ties it. */
    public val eliminatedBy: Map<String, String>

    private val substitutionMap: Map<String, Expr>
    private val index: Map<String, Int>
    private val resolved = HashMap<String, Expr>()

    init {
        val present = template.params.filter { it.activeWith == null || isAssumptionActive(it.activeWith) }.map { it.name }.toSet()
        val subs = linkedMapOf<String, Expr>()
        val by = linkedMapOf<String, String>()
        for (a in activeAssumptions) for ((k, e) in a.substitutions) if (k in present && k !in subs) { subs[k] = e; by[k] = a.id }
        substitutionMap = subs
        eliminatedBy = by
        parameters = template.params.filter { it.name in present && it.name !in subs }.map { pd ->
            val o = priorOverrides[pd.name]
            ParamSpec(pd.name, pd.label, pd.group, o ?: Estimate(pd.prior, pd.priorSigma, ValueSource.TEMPLATE_DEFAULT, "template default prior"))
        }
        index = parameters.mapIndexed { i, ps -> ps.name to i }.toMap()
        parameters.forEach { require(it.prior.sigma > 0.0 && it.prior.sigma.isFinite()) { "prior sigma of ${it.name} must be positive" } }
    }

    /** Number of effective parameters. */
    public val n: Int get() = parameters.size

    /** Index of an effective parameter, or -1. */
    public fun indexOf(name: String): Int = index[name] ?: -1

    /** Prior means of the effective parameters. */
    public fun priorMeans(): DoubleArray = DoubleArray(n) { parameters[it].prior.mean }

    /** Prior standard deviations of the effective parameters. */
    public fun priorSigmas(): DoubleArray = DoubleArray(n) { parameters[it].prior.sigma }

    /** Rewrites a full-parameter expression in effective parameters (applies active ties to a fixed point). */
    public fun resolve(e: Expr): Expr {
        var cur = e
        repeat(12) {
            if (cur.params().all { it in index }) return cur
            cur = cur.substitute(substitutionMap)
        }
        require(cur.params().all { it in index }) { "unresolvable parameters in $e" }
        return cur
    }

    /** Resolved model of a technique (effective coordinates). */
    public fun techniqueExpr(id: String): Expr {
        val t = template.technique(id) ?: throw IllegalArgumentException("unknown technique $id")
        return resolved.getOrPut(id) { resolve(t.expr) }
    }

    /** Value and gradient of a (full-parameter) expression at [theta] (effective coordinates). */
    public fun linearise(expr: Expr, theta: DoubleArray): Linearisation {
        val e = resolve(expr)
        val n = n
        val d = e.dual({ name ->
            val i = index[name] ?: throw IllegalStateException("parameter $name not effective")
            Dual(theta[i], DoubleArray(n).also { g -> g[i] = 1.0 })
        }, n)
        return Linearisation(d.v, d.d)
    }

    /** Value and gradient of a technique's model at [theta]. */
    public fun linearise(techniqueId: String, theta: DoubleArray): Linearisation = linearise(techniqueExpr(techniqueId), theta)

    /** The same instance with assumption [defId] switched on or off (records its toggle as a user decision elsewhere). */
    public fun withAssumption(defId: String, active: Boolean): ConstraintModel {
        require(template.assumptions.any { it.id == defId }) { "unknown assumption $defId" }
        val updated = assumptions.map { if (it.id.v == defId || it.id.v.endsWith("/$defId")) it.copy(active = active) else it }
        return ConstraintModel(template, instance, updated, priorOverrides)
    }

    /** The same model with visual prior overrides for some parameters (ESTIMATED values; never counted toward rank). */
    public fun withPriors(overrides: Map<String, Estimate>): ConstraintModel =
        ConstraintModel(template, instance, assumptions, priorOverrides + overrides)

    public companion object {
        /** Default assumption records for a freshly instantiated [def] (PROPOSED by the template, test UNTESTED). */
        public fun defaultAssumption(instanceId: String, def: AssumptionDef): Assumption = Assumption(
            id = AssumptionId(def.id), revision = 1, kind = def.kind, active = def.defaultOn,
            targets = def.substitutions.keys.sorted().map { ParamRef(instanceId, it) }, decision = Confirmation.PROPOSED,
            testStatus = AssumptionTestStatus.UNTESTED, proposedBy = ValueSource.TEMPLATE_DEFAULT,
        )

        /** Instantiates [template] as instance [instanceId] with the template's default assumptions. */
        public fun of(template: TemplateDef, instanceId: String = "ti-1"): ConstraintModel {
            val instance = TemplateInstance(
                id = instanceId, revision = 1, templateId = template.id, templateHash = template.hash,
                assumptions = template.assumptions.map { AssumptionId(it.id) },
            )
            return ConstraintModel(template, instance, template.assumptions.map { defaultAssumption(instanceId, it) })
        }
    }
}
