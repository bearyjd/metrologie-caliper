package io.github.bearyjd.metrologie.engine.constraints

import io.github.bearyjd.metrologie.core.model.AssumptionKind
import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.FeatureKind
import io.github.bearyjd.metrologie.core.model.Sha256

/** A template parameter: a continuous unknown (millimetres) with a visual/default prior. */
public data class ParamDef(
    val name: String,
    val label: String,
    /** Prior mean (mm). A template default or visual guess: it never counts toward rank (ADR-0001). */
    val prior: Double,
    /** Prior standard deviation (mm); also the coordinate scale used for rank decisions. */
    val priorSigma: Double,
    val group: String,
    /** If non-null the parameter exists only while the assumption with this id is active (re-parametrisation). */
    val activeWith: String? = null,
) {
    init { require(priorSigma > 0.0 && priorSigma.isFinite()) { "prior sigma of $name must be positive" } }
}

/** What kind of reading a technique is (drives instruction wording and the placeholder sigma). */
public enum class TechniqueKind { OVERALL, DIAMETER, WIDTH, LIGAMENT, SPAN, DEPTH, STEP }

/**
 * A reading recipe: the measurement model [expr] = `h(theta)` over the template's *full* parameter set, the jaw mode
 * and contact surfaces, and the words used to instruct the user. Expressions are written against the relaxed
 * (assumption-free) parameters; active assumptions are substituted by the model, so a technique stays valid when an
 * assumption is toggled.
 */
public data class TechniqueDef(
    val id: String,
    val label: String,
    val kind: TechniqueKind,
    val jaw: ContactMode,
    /** Template-local feature id, e.g. `stock` or `hole[0,1]`. */
    val feature: String,
    val expr: Expr,
    /** Datum or feature label of the first contact, e.g. `datum edge B`. */
    val contactA: String,
    val contactB: String,
    /** One-sentence action in plain English (no jaw-mode prefix; the planner adds it). */
    val action: String,
    val cue: String? = null,
    val caution: String? = null,
    /** Effort placeholder for operator-dependent techniques (inside jaws on small holes). 0 = none. */
    val riskWeight: Double = 0.0,
    /** Dimension the jaws must span (mm), compared with the caliper range. */
    val range: Expr? = null,
    /** Opening the jaws must fit into (mm), compared with the inside-jaw minimum. */
    val minOpening: Expr? = null,
)

/**
 * A toggleable, testable assumption realised as re-parametrisation (CONSTRAINT_ENGINE recommendation 4): while
 * active, the parameters in [substitutions] are eliminated (replaced by the given expressions) and the parameters
 * declared with `activeWith = id` appear. [testTechniques] are redundant readings that would falsify it.
 */
public data class AssumptionDef(
    val id: String,
    val kind: AssumptionKind,
    val label: String,
    val defaultOn: Boolean,
    val substitutions: Map<String, Expr>,
    val testTechniques: List<String>,
    /** Plain-English consequence of relaxing it, shown when its test fails. */
    val relaxHint: String,
)

/** A derived dimension reported with a propagated sigma (e.g. hole pitch). */
public data class OutputDef(val name: String, val label: String, val expr: Expr, val key: Boolean = false)

/** A feature of the template (stock, a hole, a step, ...). */
public data class FeatureDef(val id: String, val kind: FeatureKind, val label: String)

/**
 * A parametric part template as data. [hash] is the SHA-256 of [canonicalText], so a stored `TemplateInstance.templateHash`
 * pins the definition (I-20). The canonical text leaves out the wording (labels, actions, cues, cautions, relax hints);
 * [TemplateJson] holds everything. Changing the canonical text of a shipped template stops saved projects from opening.
 */
public class TemplateDef(
    public val id: String,
    public val version: Int,
    public val label: String,
    /** Datum definitions in plain English, e.g. `A: the largest flat face`. */
    public val datums: List<String>,
    public val params: List<ParamDef>,
    public val assumptions: List<AssumptionDef>,
    public val techniques: List<TechniqueDef>,
    public val outputs: List<OutputDef>,
    public val features: List<FeatureDef>,
) {
    init {
        fun unique(what: String, names: List<String>) = require(names.size == names.toSet().size) { "duplicate $what in template $id" }
        unique("parameter", params.map { it.name })
        unique("technique", techniques.map { it.id })
        unique("assumption", assumptions.map { it.id })
        unique("output", outputs.map { it.name })
        val known = params.map { it.name }.toSet()
        val aids = assumptions.map { it.id }.toSet()
        params.forEach { require(it.activeWith == null || it.activeWith in aids) { "${it.name}: unknown assumption ${it.activeWith}" } }
        techniques.forEach { t -> require(t.expr.params().all { it in known }) { "technique ${t.id} uses unknown parameters" } }
        outputs.forEach { o -> require(o.expr.params().all { it in known }) { "output ${o.name} uses unknown parameters" } }
        assumptions.forEach { a ->
            require(a.substitutions.keys.all { it in known }) { "assumption ${a.id} eliminates unknown parameters" }
            require(a.testTechniques.all { id -> techniques.any { it.id == id } }) { "assumption ${a.id} names unknown test techniques" }
        }
    }

    /** Canonical definition text (hash input). Deterministic. */
    public fun canonicalText(): String = buildString {
        append("template ").append(id).append(" v").append(version).append('\n')
        datums.forEach { append("datum ").append(it).append('\n') }
        params.forEach { append("param ${it.name} ${it.prior} ${it.priorSigma} ${it.group} ${it.activeWith}\n") }
        assumptions.forEach { a ->
            append("assumption ${a.id} ${a.kind} ${a.defaultOn} tests=${a.testTechniques}\n")
            a.substitutions.forEach { (k, v) -> append("  tie $k = $v\n") }
        }
        techniques.forEach { append("technique ${it.id} ${it.kind} ${it.jaw} ${it.feature} ${it.expr} [${it.contactA}|${it.contactB}] risk=${it.riskWeight} range=${it.range} open=${it.minOpening}\n") }
        outputs.forEach { append("output ${it.name} ${it.expr} ${it.key}\n") }
        features.forEach { append("feature ${it.id} ${it.kind}\n") }
    }

    /** SHA-256 hex of [canonicalText]. */
    public val hash: String by lazy { Sha256.hex(canonicalText().encodeToByteArray()) }

    /** Technique by id, or null. */
    public fun technique(id: String): TechniqueDef? = techniques.firstOrNull { it.id == id }
}

/** Builder for [TemplateDef]; use through [template]. */
public class TemplateBuilder internal constructor(private val id: String, private val version: Int, private val label: String) {
    private val datums = mutableListOf<String>()
    private val params = mutableListOf<ParamDef>()
    private val assumptions = mutableListOf<AssumptionDef>()
    private val techniques = mutableListOf<TechniqueDef>()
    private val outputs = mutableListOf<OutputDef>()
    private val features = mutableListOf<FeatureDef>()

    /** Declares a datum in plain English. */
    public fun datum(text: String) { datums += text }

    /** Declares a parameter. */
    public fun param(name: String, prior: Double, sigma: Double, group: String, label: String = name, activeWith: String? = null) {
        params += ParamDef(name, label, prior, sigma, group, activeWith)
    }

    /** Declares a feature. */
    public fun feature(id: String, kind: FeatureKind, label: String) { features += FeatureDef(id, kind, label) }

    /** Declares an assumption with its substitutions and test techniques. */
    public fun assumption(
        id: String, kind: AssumptionKind, label: String, relaxHint: String, defaultOn: Boolean = true,
        tests: List<String> = emptyList(), ties: Map<String, Expr> = emptyMap(),
    ) { assumptions += AssumptionDef(id, kind, label, defaultOn, ties, tests, relaxHint) }

    /** Declares a technique. */
    public fun technique(t: TechniqueDef) { techniques += t }

    /** Declares a derived output dimension. */
    public fun output(name: String, label: String, expr: Expr, key: Boolean = false) { outputs += OutputDef(name, label, expr, key) }

    internal fun build(): TemplateDef = TemplateDef(id, version, label, datums, params, assumptions, techniques, outputs, features)
}

/** Builds a template declaratively. */
public fun template(id: String, version: Int, label: String, block: TemplateBuilder.() -> Unit): TemplateDef =
    TemplateBuilder(id, version, label).apply(block).build()
