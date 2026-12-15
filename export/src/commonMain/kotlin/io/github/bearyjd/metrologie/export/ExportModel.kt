package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.AccuracyClass
import io.github.bearyjd.metrologie.core.model.isAccepted
import io.github.bearyjd.metrologie.core.model.StandardHardware
import io.github.bearyjd.metrologie.core.model.HardwareSize
import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.Assumption
import io.github.bearyjd.metrologie.core.model.AssumptionKind
import io.github.bearyjd.metrologie.core.model.Measurement
import io.github.bearyjd.metrologie.core.model.ModelIR
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.ParameterState
import io.github.bearyjd.metrologie.core.model.TemplateInstance
import io.github.bearyjd.metrologie.core.model.UncertaintyBasis
import io.github.bearyjd.metrologie.core.model.isSimulated
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.core.model.EvidenceKind
import kotlin.math.abs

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
) {
    /** One-line provenance used in comments and drawing text. */
    public fun provenanceText(): String = buildString {
        append(valueClass.name).append(", sigma ").append(Fmt.num(sigmaMm)).append(" mm")
        append(", instrument ").append(instrument ?: "none")
        if (evidence.isNotEmpty()) append(", evidence ").append(evidence.joinToString("+"))
        append(", uncertainty ").append(if (placeholder) "PLACEHOLDER (unverified)" else uncertaintyBasis?.name ?: "UNKNOWN")
    }
}

/**
 * An accepted standard size in this model: [parameters] carry the table value of [size] as ASSUMED. [readingMm] is the
 * reading [readingId] it was accepted for; [differenceMm] is that reading minus the nominal.
 */
public data class AcceptedSize(
    val parameters: List<String>,
    val size: HardwareSize,
    val readingId: String,
    val readingMm: Double,
    val differenceMm: Double,
    val acceptedBy: Confirmation,
) {
    public fun statement(): String = "ASSUMED standard size, not measured: " + parameters.joinToString(", ") + " = " +
        Fmt.num(size.nominalMm) + " mm (" + size.label + "), accepted " +
        (if (acceptedBy == Confirmation.AUTO_ACCEPTED) "by an automated replay" else "by the user") +
        "; reading " + Fmt.num(readingMm) + " mm, reading minus nominal " + Fmt.num(differenceMm) + " mm. The sigma is that of " +
        "the readings, not of the size. Table: " + size.source.repository + " " + size.source.commit + " " + size.source.file +
        " (" + size.source.licence + ")."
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
    /** True when any cited reading was simulated: the numbers were invented, not measured. */
    public val synthetic: Boolean,
    public val standardSizes: List<AcceptedSize>,
    /** One sentence for each accepted standard size that this model does not use, with the reason. */
    public val sizesNotApplied: List<String>,
) {
    public fun param(name: String): ExportParam = params.firstOrNull { it.name == name }
        ?: throw ExportRefused(listOf("template '$templateId' needs parameter '$name' which the model does not contain"))

    public val placeholderParams: List<ExportParam> get() = params.filter { it.placeholder }
    public val hasPlaceholder: Boolean get() = placeholderParams.isNotEmpty()

    /** The shape the geometry takes for granted because the template has no parameter for it; null when there is none to state. */
    public val geometryAssumption: String? get() = when (templateId) {
        PartGeometry.CYLINDER_HOLLOW ->
            "ASSUMED geometry: the bore is coaxial with the outside and goes through (neither was measured)."
        PartGeometry.CYLINDER_HOLLOW_BLIND -> "ASSUMED geometry: the bore is coaxial with the outside, has a flat floor and " +
            "opens at the top face z = L (none of these was measured)."
        PartGeometry.SLOT_PLATE -> "ASSUMED geometry: the slot has semicircular ends, runs straight along x and goes " +
            "through the plate (none of these was measured)."
        in PartGeometry.steppedShaftTemplates -> "ASSUMED geometry: the steps are round and coaxial and meet at flat square " +
            "shoulders with no chamfer, fillet or groove (none of this was measured)."
        PartGeometry.L_BRACKET -> "ASSUMED geometry: the two legs are flat, meet at a right angle in sharp corners, are " +
            "both Wd wide and have no fillet, chamfer, gusset or hole (none of this was measured)."
        else -> null
    }

    /** File-name safe stem. */
    public val stem: String get() = modelId.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }.joinToString("")

    /** Status sentence; "determined, unverified" unless the model is VERIFIED and carries no placeholder. */
    public fun statusLine(): String = when {
        status == ModelStatus.VERIFIED && !hasPlaceholder -> "model status VERIFIED" + (accuracyClass?.let { " (accuracy class $it)" } ?: "")
        else -> "model status: determined, unverified (not an accuracy claim)"
    }

    /**
     * Banner lines shared by every human-readable format. Always states units and sigma convention; states the
     * PLACEHOLDER warning whenever any parameter rests on placeholder uncertainty.
     */
    public fun bannerLines(): List<String> = buildList {
        add("Metrologie export: model $modelId, template $templateId")
        add(statusLine())
        if (synthetic) add("SYNTHETIC DATA: readings were simulated or replayed from an invented trace; these are not measurements of a real part.")
        add("Units: millimetres. sigma = standard uncertainty (k = 1). Display resolution is not accuracy.")
        if (hasPlaceholder) {
            add("WARNING: PLACEHOLDER uncertainty. The sigma of " + placeholderParams.joinToString(", ") { it.name } +
                " rests on a PLACEHOLDER budget and is unverified; do not rely on these dimensions for fit or tolerance.")
        } else add("Uncertainty budgets of all parameters are non-placeholder; this is still not an accuracy claim.")
        if (assumptions.isNotEmpty()) add("Assumptions: " + assumptions.joinToString("; "))
        standardSizes.forEach { add(it.statement()) }
        sizesNotApplied.forEach { add("Not used: $it") }
        geometryAssumption?.let { add(it) }
        add("Estimator " + estimatorVersion + ", generated " + generatedAtWall + ", geometry program " + geometryProgramHash)
    }

    public companion object {
        private val IDENTIFIER = Regex("[A-Za-z][A-Za-z0-9_]{0,31}")
        private val IDENTIFIER_OR_ID = Regex("[A-Za-z0-9_-]{1,64}")
        // What may be written into generated source. No space, '=' or backslash, so that no string can name a source
        // encoding (PEP 263) or spell an escape; the model id, which is on the first line of a script, has no ':' either.
        private val TOKEN = Regex("[A-Za-z0-9._+-]{1,128}")
        private val EVIDENCE_ID = Regex("[A-Za-z0-9._:-]{1,128}")

        /**
         * Resolve [ir] for export. [measurements] must contain the measurements cited as evidence so their uncertainty
         * basis can be checked; a cited measurement that is missing counts as placeholder (fail safe).
         *
         * Throws [ExportRefused] when the model is UNDER_CONSTRAINED or INCONSISTENT, when a parameter is not
         * determined or has no finite positive sigma, when the template is unsupported, or (policy [PlaceholderPolicy.REFUSE])
         * when any parameter rests on placeholder uncertainty.
         */
        public fun from(
            ir: ModelIR,
            instance: TemplateInstance? = null,
            measurements: List<Measurement> = emptyList(),
            policy: PlaceholderPolicy = PlaceholderPolicy.LABEL,
            sizesNotApplied: List<String> = emptyList(),
            /** The project is labelled synthetic (I-14), whatever the sources of the readings that stand now. */
            synthetic: Boolean = false,
        ): ExportModel {
            val byId = measurements.associateBy { it.id.v }
            val reasons = ArrayList<String>()
            if (ir.status == ModelStatus.UNDER_CONSTRAINED || ir.status == ModelStatus.INCONSISTENT) reasons += "model status is ${ir.status}"
            if (ir.templateId !in PartGeometry.supportedTemplates) reasons += "unsupported template '${ir.templateId}' (supported: ${PartGeometry.supportedTemplates.joinToString()})"
            // Names become identifiers in generated source, and a model can arrive in an imported package.
            for (p in ir.parameters) if (!IDENTIFIER.matches(p.name)) reasons += "parameter name is not a plain identifier"
            // So do the other strings of the model, in comments and file names.
            if (!IDENTIFIER_OR_ID.matches(ir.id)) reasons += "the model id is not a plain identifier"
            for ((what, text) in listOf("template hash" to ir.templateHash, "estimator version" to ir.estimatorVersion, "geometry program hash" to ir.geometryProgramHash))
                if (!TOKEN.matches(text)) reasons += "the model's $what is not a plain token"
            if (ir.parameters.any { p -> p.evidence.any { !EVIDENCE_ID.matches(it.id) } }) reasons += "an evidence id is not a plain identifier"
            if (ir.assumptions.any { a -> a.targets.any { !IDENTIFIER.matches(it.name) } }) reasons += "an assumption names something that is not a plain identifier"
            for ((name, same) in ir.parameters.groupBy { it.name }) if (same.size > 1) reasons += "parameter '$name' appears ${same.size} times"
            // Each becomes one comment line in generated source.
            if (sizesNotApplied.any { s -> s.any { it !in ' '..'~' } }) reasons += "a note about a standard size is not plain text"
            val params = ir.parameters.map { p -> resolve(p, byId, reasons) }
            val discrete = instance?.discrete?.mapValues { (_, c) -> c.value + " (" + c.decision.name + ")" }?.let { m -> m.entries.sortedBy { e -> e.key }.associate { e -> e.key to e.value } } ?: emptyMap()
            val standardSizes = ir.assumptions.filter { it.active && it.kind == AssumptionKind.STANDARD_SIZE }
                .mapNotNull { acceptedSize(it, ir, byId, reasons) }
            val model = ExportModel(
                modelId = ir.id, templateId = ir.templateId, templateHash = ir.templateHash, status = ir.status,
                accuracyClass = ir.accuracyClass, params = params,
                assumptions = ir.assumptions.filter { it.active }.map { it.kind.name + " on " + it.targets.joinToString("/") { t -> t.name } + " (" + it.testStatus.name + ")" },
                discrete = discrete, ledgerHeads = ir.ledgerHeads.entries.sortedBy { it.key }.associate { it.key to it.value }, estimatorVersion = ir.estimatorVersion,
                geometryProgramHash = ir.geometryProgramHash, generatedAtWall = ir.generatedAt.wall.toString(), policy = policy,
                synthetic = synthetic || ir.parameters.flatMap { it.evidence }.any { byId[it.id]?.isSimulated == true },
                standardSizes = standardSizes, sizesNotApplied = sizesNotApplied,
            )
            if (policy == PlaceholderPolicy.REFUSE && model.hasPlaceholder)
                reasons += "parameters " + model.placeholderParams.joinToString(", ") { it.name } + " rest on PLACEHOLDER uncertainty (policy REFUSE)"
            if (reasons.isNotEmpty()) throw ExportRefused(reasons)
            return model
        }

        /** Room for the rounding of a subtraction, nothing more. */
        private const val DIFFERENCE_TOLERANCE_MM = 1e-9

        /**
         * A record can arrive in an imported package, so every word written about it comes from the table, the model must
         * hold the table's value as ASSUMED, and the reading must be one of the supplied measurements with the value the
         * record gives. Anything else refuses the export.
         */
        private fun acceptedSize(a: Assumption, ir: ModelIR, byId: Map<String, Measurement>, reasons: MutableList<String>): AcceptedSize? {
            val choice = a.standardSize
            val size = choice?.let { StandardHardware.byId(it.sizeId) }
            val holding = ir.parameters.filter { p -> p.evidence.any { it.kind == EvidenceKind.ASSUMPTION && it.id == a.id.v } }
            val reading = choice?.let { byId[it.measurementId.v] }
            val agrees = size != null && a.nominal == size.nominal && a.decision.isAccepted && holding.isNotEmpty() &&
                holding.all { it.valueClass == ValueClass.ASSUMED && it.posterior.mean == size.nominalMm } &&
                reading != null && choice.readingMm == reading.value.magnitude.asDouble &&
                abs(choice.differenceMm - (choice.readingMm - size.nominalMm)) <= DIFFERENCE_TOLERANCE_MM &&
                IDENTIFIER_OR_ID.matches(choice.measurementId.v)
            if (!agrees) {
                reasons += "a standard size record does not agree with the table and the model"
                return null
            }
            return AcceptedSize(holding.map { it.name }, size, choice.measurementId.v, choice.readingMm, choice.differenceMm, a.decision)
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
            )
        }
    }
}
