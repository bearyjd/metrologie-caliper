package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.AccuracyClass
import io.github.bearyjd.metrologie.core.model.Measurement
import io.github.bearyjd.metrologie.core.model.ModelIR
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.ParameterState
import io.github.bearyjd.metrologie.core.model.TemplateInstance
import io.github.bearyjd.metrologie.core.model.UncertaintyBasis
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.core.model.EvidenceKind
import io.github.bearyjd.metrologie.core.model.isSimulated

/** What to do with output derived from PLACEHOLDER uncertainty (MVP claims policy, DATA_MODEL I-6). */
public enum class PlaceholderPolicy {
    /** Produce the output and label it loudly in every format (default). */
    LABEL,
    /** Refuse: [ExportModel.from] throws [ExportRefused]. */
    REFUSE,
}

/** An export was refused; [reasons] lists every cause in words. */
public class ExportRefused(public val reasons: List<String>) : RuntimeException("export refused: " + reasons.joinToString("; "))

/**
 * One resolved template parameter as the exporters see it: value and standard uncertainty (k = 1) in millimetres,
 * value class, and where the uncertainty came from. [placeholder] is true when the uncertainty rests on a
 * PLACEHOLDER budget, or when no budget could be resolved for the parameter (fail safe).
 */
public data class ExportParam(
    val name: String,
    val valueMm: Double,
    val sigmaMm: Double,
    val valueClass: ValueClass,
    val uncertaintyBasis: UncertaintyBasis?,
    val placeholder: Boolean,
    val instrument: String?,
    val evidence: List<String>,
    /** At least one cited reading came from a simulator. [valueClass] is still the model's class, so every text says SIMULATED next to it or in its place. */
    val synthetic: Boolean = false,
) {
    /** One-line provenance used in comments and drawing text. */
    public fun provenanceText(): String = buildString {
        append(if (synthetic) "SIMULATED, not measured (class ${valueClass.name} in the model)" else valueClass.name).append(", sigma ").append(Fmt.num(sigmaMm)).append(" mm")
        append(", instrument ").append(instrument ?: "none")
        if (evidence.isNotEmpty()) append(", evidence ").append(evidence.joinToString("+"))
        append(", uncertainty ").append(if (placeholder) "PLACEHOLDER (unverified)" else uncertaintyBasis?.name ?: "UNKNOWN")
    }
}

/**
 * Everything an exporter needs, taken from a [ModelIR] (and optionally its [TemplateInstance] and the
 * [Measurement]s it cites): template id, resolved parameters with sigma, class and provenance, status.
 * Build it with [from]; that function enforces the refusal rules.
 */
public class ExportModel private constructor(
    public val modelId: String,
    public val templateId: String,
    public val templateHash: String,
    public val status: ModelStatus,
    public val accuracyClass: AccuracyClass?,
    public val params: List<ExportParam>,
    public val assumptions: List<String>,
    public val discrete: Map<String, String>,
    public val ledgerHeads: Map<String, String>,
    public val estimatorVersion: String,
    public val geometryProgramHash: String,
    public val generatedAtWall: String,
    public val policy: PlaceholderPolicy,
    /** Simulated data is in the project or behind a parameter: every output says so ([SYNTHETIC_STATEMENT]). */
    public val synthetic: Boolean,
    /** A wrong reading is more likely to go unnoticed on this part (MVP AC-09, ADR-0022): the banner and `export.json` say so ([WEAKER_CHECK_STATEMENT]). */
    public val weakerCheck: Boolean,
) {
    public fun param(name: String): ExportParam = params.firstOrNull { it.name == name }
        ?: throw ExportRefused(listOf("template '$templateId' needs parameter '$name' which the model does not contain"))

    public val placeholderParams: List<ExportParam> get() = params.filter { it.placeholder }
    public val hasPlaceholder: Boolean get() = placeholderParams.isNotEmpty()

    /** What the part's shape takes for granted ([PartGeometry.assumedShape]); null for a shape that says nothing, or that is refused. */
    public val assumedShape: String? get() = try { PartGeometry.from(this).assumedShape } catch (e: ExportRefused) { null }

    /** File-name safe stem. */
    public val stem: String get() = modelId.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }.joinToString("")

    /** Status sentence; "determined, unverified" unless the model is VERIFIED and carries no placeholder.
     * [photoShape]: the file also uses a shape marked on a photo (sketch or tapped outline), which never has a measured budget. */
    public fun statusLine(photoShape: Boolean = false): String = when {
        status == ModelStatus.VERIFIED && !hasPlaceholder && !photoShape -> "model status VERIFIED" + (accuracyClass?.let { " (accuracy class $it)" } ?: "")
        else -> "model status: determined, unverified (not an accuracy claim)"
    }

    /**
     * Banner lines shared by every human-readable format. Always states units and sigma convention; states the
     * PLACEHOLDER warning whenever any parameter rests on placeholder uncertainty.
     */
    public fun bannerLines(photoShape: Boolean = false): List<String> = buildList {
        add("Metrologie export: model $modelId, template $templateId")
        add(statusLine(photoShape))
        add("Units: millimetres. sigma = standard uncertainty (k = 1). Display resolution is not accuracy.")
        if (synthetic) add(SYNTHETIC_STATEMENT)
        if (weakerCheck) add(WEAKER_CHECK_STATEMENT)
        if (hasPlaceholder) {
            add("WARNING: PLACEHOLDER uncertainty. The sigma of " + placeholderParams.joinToString(", ") { it.name } +
                " rests on a PLACEHOLDER budget and is unverified; do not rely on these dimensions for fit or tolerance.")
        } else if (photoShape) {
            add("WARNING: PLACEHOLDER uncertainty. Only the readings " + params.joinToString(", ") { it.name } +
                " have a non-placeholder budget; what was marked on a photo (outline, corner radius, cut-outs) is ESTIMATED, unverified and not to be relied on for fit or tolerance.")
        } else add("Uncertainty budgets of all parameters are non-placeholder; this is still not an accuracy claim.")
        assumedShape?.let { add("ASSUMED shape, not measured: $it.") }
        if (assumptions.isNotEmpty()) add("Assumptions: " + assumptions.joinToString("; "))
        add("Estimator " + estimatorVersion + ", generated " + generatedAtWall + ", geometry program " + geometryProgramHash)
    }

    public companion object {
        /** What every file of an export with simulated readings says. */
        public const val SYNTHETIC_STATEMENT: String =
            "SYNTHETIC DATA: this project holds simulated readings, which no instrument took. Parameters marked SIMULATED rest on them; do not use them as sizes of a real part."

        /** What the human-readable files of an export with [weakerCheck] say. No percentage: none is known for a real caliper. */
        public const val WEAKER_CHECK_STATEMENT: String =
            "WARNING: WEAKER CHECK. The readings of this part check each other less well than usual, so a wrong reading is more likely to have gone unnoticed. Measure the dimensions that matter again."

        private val IDENTIFIER = Regex("[A-Za-z][A-Za-z0-9_]{0,31}")
        // Written into the first comment line of a script, where Python would obey "coding: <name>": no colon, '=' or space.
        private val MODEL_ID = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")

        /**
         * Resolve [ir] for export. [measurements] must contain the measurements cited as evidence so their uncertainty
         * basis can be checked; a cited measurement that is missing counts as placeholder (fail safe).
         *
         * Throws [ExportRefused] when the model is UNDER_CONSTRAINED or INCONSISTENT, when a parameter is not
         * determined or has no finite positive sigma, when the model id or a parameter name is not safe to write into source code, when the template is unsupported, or (policy [PlaceholderPolicy.REFUSE])
         * when any parameter rests on placeholder uncertainty.
         *
         * [synthetic] is the project's own mark (manifest `synthetic`, I-14). The model is also synthetic when any of [measurements] is simulated.
         * [weakerCheck] comes from the planner; it is not derivable from the [ir].
         */
        public fun from(
            ir: ModelIR,
            instance: TemplateInstance? = null,
            measurements: List<Measurement> = emptyList(),
            policy: PlaceholderPolicy = PlaceholderPolicy.LABEL,
            synthetic: Boolean = false,
            weakerCheck: Boolean = false,
        ): ExportModel {
            val byId = measurements.associateBy { it.id.v }
            val reasons = ArrayList<String>()
            if (ir.status == ModelStatus.UNDER_CONSTRAINED || ir.status == ModelStatus.INCONSISTENT) reasons += "model status is ${ir.status}"
            if (ir.templateId !in PartGeometry.supportedTemplates) reasons += "unsupported template '${ir.templateId}' (supported: ${PartGeometry.supportedTemplates.joinToString()})"
            // Names become identifiers in generated source, and a model can come from an imported package. The bad name is not repeated.
            if (!MODEL_ID.matches(ir.id)) reasons += "the model id is not a plain identifier"
            for (p in ir.parameters) if (!IDENTIFIER.matches(p.name)) reasons += "a parameter name is not a plain identifier"
            for ((name, same) in ir.parameters.groupBy { it.name }) if (same.size > 1 && IDENTIFIER.matches(name)) reasons += "parameter '$name' appears ${same.size} times"
            val params = ir.parameters.map { p -> resolve(p, byId, reasons) }
            val discrete = instance?.discrete?.mapValues { (_, c) -> c.value + " (" + c.decision.name + ")" }?.let { m -> m.entries.sortedBy { e -> e.key }.associate { e -> e.key to e.value } } ?: emptyMap()
            val model = ExportModel(
                modelId = ir.id, templateId = ir.templateId, templateHash = ir.templateHash, status = ir.status,
                accuracyClass = ir.accuracyClass, params = params,
                assumptions = ir.assumptions.filter { it.active }.map { it.kind.name + " on " + it.targets.joinToString("/") { t -> t.name } + " (" + it.testStatus.name + ")" },
                discrete = discrete, ledgerHeads = ir.ledgerHeads.entries.sortedBy { it.key }.associate { it.key to it.value }, estimatorVersion = ir.estimatorVersion,
                geometryProgramHash = ir.geometryProgramHash, generatedAtWall = ir.generatedAt.wall.toString(), policy = policy,
                synthetic = synthetic || measurements.any { it.isSimulated }, weakerCheck = weakerCheck,
            )
            if (policy == PlaceholderPolicy.REFUSE && model.hasPlaceholder)
                reasons += "parameters " + model.placeholderParams.joinToString(", ") { it.name } + " rest on PLACEHOLDER uncertainty (policy REFUSE)"
            if (reasons.isNotEmpty()) throw ExportRefused(reasons)
            return model
        }

        private fun resolve(p: ParameterState, byId: Map<String, Measurement>, reasons: MutableList<String>): ExportParam {
            if (!p.isDetermined()) reasons += "parameter '${p.name}' is not determined (null-space fraction ${p.nullSpaceFraction})"
            val sigma = p.posterior.sigma
            if (!(sigma.isFinite() && sigma > 0.0)) reasons += "parameter '${p.name}' has no finite positive sigma"
            if (!p.posterior.mean.isFinite()) reasons += "parameter '${p.name}' has a non-finite value"
            val cited = p.evidence.filter { it.kind == EvidenceKind.MEASUREMENT }
            val resolved = cited.mapNotNull { byId[it.id] }
            val placeholder = cited.isEmpty() || resolved.size < cited.size || resolved.any { it.uncertainty.isPlaceholder }
            val basis = if (cited.isEmpty() || resolved.size < cited.size) null else resolved.minOf { it.uncertainty.basis }
            val instruments = resolved.mapNotNull { m ->
                m.instrument?.let { listOfNotNull(it.make, it.model).joinToString(" ").ifEmpty { it.id.v } + (it.serial?.let { s -> " ($s)" } ?: "") }
            }.distinct()
            return ExportParam(
                p.name, p.posterior.mean, if (sigma.isFinite()) sigma else 0.0, p.valueClass, basis, placeholder,
                instruments.joinToString("; ").ifEmpty { null }, p.evidence.map { it.id },
                synthetic = resolved.any { it.isSimulated },
            )
        }
    }
}
