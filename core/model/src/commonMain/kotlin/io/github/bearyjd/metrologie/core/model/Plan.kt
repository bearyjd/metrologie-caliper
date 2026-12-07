package io.github.bearyjd.metrologie.core.model

import kotlinx.serialization.Serializable

@Serializable
public enum class PlanRole { REQUIRED, REFINEMENT, CHECK, ASSUMPTION_TEST }

/** Derived plan progress; a different vocabulary from [Confirmation] (I-7). */
@Serializable
public enum class PlanStatus { PENDING, ACTIVE, CAPTURED, CONFIRMED, WAIVED, SUPERSEDED, CONFLICT }

@Serializable
public enum class CaptureHint { BUTTON, AUTO_STABLE, VOICE, MANUAL }

@Serializable
public enum class DependencyKind { HARD, SOFT }

// ---- SPECULATIVE helper types: the template DSL is not a validated schema (MEASUREMENT_PLANNER 3.2, DATA_MODEL
// open questions). Shapes are minimal and will change; do not build persistence on them beyond snapshots.

/** SPECULATIVE. Template technique id plus jaw mode and contact surfaces. */
@Serializable
public data class TechniqueRef(val id: String, val jawMode: ContactMode, val contactSurfaces: List<String> = emptyList())

/** SPECULATIVE. Endpoints or reference surfaces in the object or part frame. */
@Serializable
public data class ContactGeometry(val frame: FrameRef, val aMm: Vec3? = null, val bMm: Vec3? = null, val sigmaMm: Double? = null)

/** SPECULATIVE. Hash of the h(theta) expression plus the current Jacobian row by parameter name. */
@Serializable
public data class FunctionalRef(val exprHash: String, val jacobianRow: Map<String, Double> = emptyMap())

/** SPECULATIVE. Instrument recommendation. */
@Serializable
public data class InstrumentRec(val kind: InstrumentType, val jawMode: ContactMode, val rangeNeededMm: Double? = null, val minFeatureSizeMm: Double? = null, val why: String)

/** SPECULATIVE. */
@Serializable
public data class Dependency(val planItemId: PlanItemId, val kind: DependencyKind)

/** SPECULATIVE. */
@Serializable
public data class ScoreBreakdown(
    val rankGain: Double, val infoGain: Double, val goalGain: Double,
    val interpretability: Double, val cost: Double, val redundancyNumber: Double? = null,
)

/** SPECULATIVE. */
@Serializable
public data class Instructions(val text: String, val voiceScript: String? = null, val overlayHints: List<String> = emptyList())

/** SPECULATIVE. */
@Serializable
public data class AlternativeStrategy(
    val id: String, val label: String, val items: List<TechniqueRef>,
    val resultingSigma: Map<String, Double> = emptyMap(), val cost: Double, val preferWhen: String,
)

/**
 * The planner's output: a pure function of template instance, active readings, assumptions, priors, options and
 * planner version (I-19). Not authoritative; only [PlanDecision] is stored. [id] is [PlanItemId.stable] of
 * (template hash, feature, technique, [targets]).
 */
@Serializable
public data class PlannedMeasurement(
    val id: PlanItemId,
    val featureId: FeatureId,
    val role: PlanRole,
    val quantity: MeasuredQuantity,
    val technique: TechniqueRef,
    /** Parameters the technique's Jacobian row touches (input to [PlanItemId.stable]). */
    val targets: List<ParamRef> = emptyList(),
    val geometry: ContactGeometry,
    val modelExpr: FunctionalRef,
    val instrument: InstrumentRec,
    val expected: Quantity? = null,
    val expectedUncertainty: Uncertainty,
    /** Repeats are allowed (I-16). */
    val measurementIds: List<MeasurementId> = emptyList(),
    val dependencies: List<Dependency> = emptyList(),
    val priority: Double,
    val score: ScoreBreakdown,
    val status: PlanStatus,
    val instructions: Instructions,
    val capture: CaptureHint,
    val alternatives: List<AlternativeStrategy> = emptyList(),
)

@Serializable
public enum class PlanDecisionKind { WAIVE, PIN_NEXT, UNWAIVE }

/** The only plan state that is authoritative and ledgered. */
@Serializable
public data class PlanDecision(
    val planItemId: PlanItemId, val kind: PlanDecisionKind, val reason: String? = null, val decidedBy: ActorInfo, val at: ClockStamp,
)

/**
 * Hashed record of what the app recommended and why. [templateHash] is an addition to the DATA_MODEL sketch: it is
 * needed to re-derive [PlanItemId.stable] when validating (I-19).
 */
@Serializable
public data class PlanSnapshot(
    val id: String,
    val templateHash: String,
    val ledgerHeads: Map<String, String>,
    val plannerVersion: String,
    val items: List<PlannedMeasurement>,
    val model: ModelStatus,
    val createdAt: ClockStamp,
)
