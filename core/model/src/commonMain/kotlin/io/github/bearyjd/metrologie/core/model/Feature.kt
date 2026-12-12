package io.github.bearyjd.metrologie.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
public enum class FeatureKind { PLATE, BLOCK, CYLINDER, BORE, HOLE_THROUGH, HOLE_BLIND, SLOT, STEP, FACE, EDGE, CHAMFER, FILLET, PATTERN, SYMMETRY, OTHER }

@Serializable
public enum class FeatureOrigin { TEMPLATE, DETECTOR, TAP_TO_FIT, USER_DRAWN, COMPANION_JOB }

/** The stored decision. MEASURED / CONSISTENT / CONFLICTING are analysis results and are not storable (I-7). */
@Serializable
public enum class FeatureDecision { PROPOSED, CONFIRMED, REJECTED }

/** Derived view: the stored [FeatureDecision] plus analysis results. */
public enum class FeatureStatus { PROPOSED, CONFIRMED, REJECTED, MEASURED, CONSISTENT, CONFLICTING }

/** Geometry in the board or part frame, millimetres. JSON discriminator is `type`. */
@Serializable
public sealed interface FeatureGeometry {
    @Serializable @SerialName("Plane") public data class Plane(val pointMm: Vec3, val normal: Vec3) : FeatureGeometry
    @Serializable @SerialName("Cylinder") public data class Cylinder(val axisPointMm: Vec3, val axisDir: Vec3, val radiusMm: Double, val lengthMm: Double? = null) : FeatureGeometry
    @Serializable @SerialName("Circle2D") public data class Circle2D(val centerMm: Vec3, val normal: Vec3, val diameterMm: Double) : FeatureGeometry
    @Serializable @SerialName("Outline2D") public data class Outline2D(val pointsMm: List<Vec3>, val planeNormal: Vec3) : FeatureGeometry
    @Serializable @SerialName("Segment") public data class Segment(val aMm: Vec3, val bMm: Vec3) : FeatureGeometry
}

/**
 * A recognised or template-owned feature. Confirmation changes the decision, never the [valueClass] of values inside
 * it (FEATURE_RECOGNITION section 5 rule 4). A rejected proposal is kept as an observation, never deleted.
 */
@Serializable
public data class Feature(
    val id: FeatureId,
    val revision: Int,
    val supersedes: FeatureId? = null,
    val kind: FeatureKind,
    val templateRole: String? = null,
    val origin: FeatureOrigin,
    val decision: FeatureDecision,
    /** Board or Part only (I-11). */
    val frame: FrameRef,
    val geometry: FeatureGeometry? = null,
    val geometryUncertainty: Uncertainty? = null,
    val valueClass: ValueClass,
    val basis: String,
    val score: Double? = null,
    val corrected: Boolean = false,
    val params: List<ParamRef> = emptyList(),
    val photoRefs: List<String> = emptyList(),
)

// ---- template instance, parameter state, ModelIR

@Serializable
public data class DiscreteChoice(val value: String, val decision: Confirmation, val proposedBy: ValueSource)

/** A template instantiated in a project. The exact template JSON is stored by [templateHash] (I-20). */
@Serializable
public data class TemplateInstance(
    val id: String,
    val revision: Int,
    val templateId: String,
    val templateHash: String,
    val discrete: Map<String, DiscreteChoice> = emptyMap(),
    val partFrame: String? = null,
    val features: List<FeatureId> = emptyList(),
    val assumptions: List<AssumptionId> = emptyList(),
    /**
     * Visual prior overrides by template parameter name (mm), for example from a photo of the part (ADR-0013). ESTIMATED values,
     * source VISION or USER_ASSUMPTION: they condition the estimator and make the plausibility check informed, but never count
     * toward "determined" and are never MEASURED. Empty means template defaults.
     */
    val priors: Map<String, Estimate> = emptyMap(),
)

@Serializable
public data class Estimate(val mean: Double, val sigma: Double, val source: ValueSource, val basis: String)

@Serializable
public enum class EvidenceKind { MEASUREMENT, ASSUMPTION, ESTIMATE }

/** Reference to what supports a parameter value. Only MEASUREMENT and ASSUMPTION evidence counts toward rank (I-8). */
@Serializable
public data class EvidenceRef(val kind: EvidenceKind, val id: String)

/** Derived by the analyzer after every revision of the inputs. [nullSpaceFraction] 0 means determined. */
@Serializable
public data class ParameterState(
    val name: String,
    val dimension: Dimension,
    val prior: Estimate? = null,
    val posterior: Estimate,
    val valueClass: ValueClass,
    val evidence: List<EvidenceRef> = emptyList(),
    val nullSpaceFraction: Double,
) {
    /** Determined iff the null-space projector diagonal is below [tol]. */
    public fun isDetermined(tol: Double = DETERMINED_TOLERANCE): Boolean = nullSpaceFraction <= tol

    public companion object { public const val DETERMINED_TOLERANCE: Double = 1e-9 }
}

@Serializable
public data class RedundancySummary(
    val dof: Int,
    val readings: Int,
    /** Smallest redundancy number over active readings; null if none. */
    val minRedundancyNumber: Double? = null,
    val threshold: Double,
    /** True if the user explicitly waived the low-redundancy check (reason lives in a PlanDecision). */
    val waived: Boolean = false,
) {
    public val meetsThreshold: Boolean get() = waived || (minRedundancyNumber != null && minRedundancyNumber > threshold)
}

@Serializable
public data class ChiSquare(val value: Double, val dof: Int, val pValue: Double? = null)

/** Derived snapshot for exports and companion jobs; carries [ledgerHeads] so staleness is detectable. */
@Serializable
public data class ModelIR(
    val id: String,
    val templateId: String,
    val templateHash: String,
    val parameters: List<ParameterState>,
    val assumptions: List<Assumption> = emptyList(),
    val geometryProgramHash: String,
    val status: ModelStatus,
    val accuracyClass: AccuracyClass? = null,
    /** Whether the accuracy-class targets were met; required for VERIFIED (I-8). */
    val accuracyTargetsMet: Boolean = false,
    val redundancy: RedundancySummary,
    val chiSquare: ChiSquare? = null,
    val ledgerHeads: Map<String, String>,
    val estimatorVersion: String,
    val generatedAt: ClockStamp,
)

// ---- derived artefacts

@Serializable
public enum class ArtifactKind { POINT_CLOUD, MESH, STEP, FCSTD, SCRIPT_OPENSCAD, SCRIPT_CADQUERY, SCRIPT_BUILD123D, DXF, SVG, STL, THREE_MF, CSV, JSON_EXPORT, SPLAT }

@Serializable
public data class Producer(
    val tool: String, val version: String, val containerDigest: String? = null,
    val paramsHash: String, val jobId: String? = null, val actor: ActorInfo,
)

/** Companion or exporter output. Never edits a [Measurement] (I-15); stale when [inputsLedgerHeads] moved. */
@Serializable
public data class DerivedArtifact(
    val id: String,
    val kind: ArtifactKind,
    val blob: BlobRef,
    val producedBy: Producer,
    val inputsManifestHash: String,
    val inputsLedgerHeads: Map<String, String> = emptyMap(),
    val valueClass: ValueClass? = null,
    val supersedes: String? = null,
) {
    /** Stale if any consumed ledger's head changed (or vanished) since the artefact was produced. */
    public fun isStale(currentHeads: Map<String, String>): Boolean =
        inputsLedgerHeads.any { (ledger, head) -> currentHeads[ledger] != head }
}
