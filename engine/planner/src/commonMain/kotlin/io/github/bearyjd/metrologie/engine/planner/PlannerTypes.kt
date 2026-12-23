package io.github.bearyjd.metrologie.engine.planner

import io.github.bearyjd.metrologie.core.model.ClockStamp
import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.PlanDecision
import io.github.bearyjd.metrologie.core.model.PlanItemId
import io.github.bearyjd.metrologie.core.model.PlanSnapshot
import io.github.bearyjd.metrologie.core.model.PlannedMeasurement
import io.github.bearyjd.metrologie.engine.constraints.Analysis
import io.github.bearyjd.metrologie.engine.constraints.ConstraintModel
import io.github.bearyjd.metrologie.engine.constraints.EstimatorOptions
import io.github.bearyjd.metrologie.engine.constraints.OutputEstimate
import io.github.bearyjd.metrologie.engine.constraints.Reading
import io.github.bearyjd.metrologie.engine.constraints.SigmaProfile

/**
 * What the user can actually do with their instruments. Defaults are placeholders: a 150 mm caliper range is an
 * assumption, not a fact about any instrument, and step mode is off until a profile has verified step offsets
 * (GUIDED_METROLOGY 3.3).
 */
public data class InstrumentInventory(
    val hasInsideJaws: Boolean = true,
    val hasDepthRod: Boolean = true,
    val hasStepMode: Boolean = false,
    val rangeMm: Double = 150.0,
    /** Smallest opening the inside jaws can enter; techniques with a smaller opening are infeasible. */
    val minInsideOpeningMm: Double = 0.0,
)

/** Effort placeholders (all PLAUSIBLE, to be calibrated in user testing; MEASUREMENT_PLANNER 6.3). */
public data class EffortCosts(
    val perReading: Double = 1.0,
    /** Added when the jaw mode differs from the previous reading's. */
    val modeSwitch: Double = 1.5,
    /** Re-orienting the part or re-aiming the phone (no template uses it yet). */
    val handling: Double = 0.0,
    /** Multiplier of a technique's own risk weight. */
    val riskScale: Double = 1.0,
)

/** Planner settings. Every numeric default is a HYPOTHESIS pending Experiment 9. */
public data class PlannerOptions(
    val inventory: InstrumentInventory = InstrumentInventory(),
    val sigmaProfile: SigmaProfile = SigmaProfile(),
    val costs: EffortCosts = EffortCosts(),
    val estimator: EstimatorOptions = EstimatorOptions(),
    /** Weight of the rank-increasing flag in the score (rank gain is 0 or 1). */
    val rankWeight: Double = 1.0,
    /** Upper bound on planned redundancy checks (assumption tests are separate). */
    val maxChecks: Int = 8,
    val maxRefinements: Int = 3,
    /**
     * Extra checks (stage 6) asked for on top of the others so that a wrong reading is likely enough to be flagged (AC-09).
     * If this many are not enough, none is asked for and [PlanResult.weakerCheck] says so. ASSUMED: more is impractical (ADR-0022).
     */
    val maxExtraChecks: Int = 3,
    /** The previous next item is kept unless a same-stage competitor beats it by more than this fraction. */
    val hysteresis: Double = 0.15,
    /** Alternative strategies listed per key output an item touches (best sigma first). */
    val alternativesPerItem: Int = 3,
    /** Largest reading subset considered for an alternative strategy. */
    val maxStrategySize: Int = 3,
    val computeAlternatives: Boolean = true,
)

/**
 * Everything the planner needs. The planner is a pure function of this value (I-19): [createdAt] and
 * [ledgerHeads] are stamped in by the caller and not read from any clock.
 *
 * @property readings all readings known so far, in capture order (also unconfirmed ones; the estimator ignores
 *   those that are not accepted).
 * @property decisions stored [PlanDecision]s (WAIVE, UNWAIVE, PIN_NEXT). Later entries win.
 * @property previousNext the previous plan's active item, for hysteresis.
 */
public data class PlanInput(
    val model: ConstraintModel,
    val readings: List<Reading>,
    val createdAt: ClockStamp,
    val decisions: List<PlanDecision> = emptyList(),
    val previousNext: PlanItemId? = null,
    val ledgerHeads: Map<String, String> = emptyMap(),
    val options: PlannerOptions = PlannerOptions(),
    /** Overrides the content-derived snapshot id. */
    val snapshotId: String? = null,
)

/** Why a wrong reading is more likely to go unnoticed on this part than AC-09 allows (ADR-0022). */
public enum class WeakerCheck {
    /** The part is determined and the planned extra checks would be enough, but they have not all been taken and confirmed. */
    EXTRA_CHECKS_OPEN,

    /** Not even [PlannerOptions.maxExtraChecks] more checks than usual would be enough on this part. */
    NOT_PRACTICAL,
}

/** Kind of [ConflictHint]. */
public enum class ConflictKind { SUSPECT_READING, ASSUMPTION_MISFIT }

/**
 * What to do about inconsistent readings (MEASUREMENT_PLANNER 6.4). The planner never drops a reading silently:
 * it names suspects, says whether relaxing an assumption would resolve the conflict and proposes a disambiguating
 * technique.
 */
public data class ConflictHint(
    val kind: ConflictKind,
    val readingIds: List<MeasurementId>,
    val assumptionId: String? = null,
    /** A not-yet-taken technique most sensitive to the suspect reading's direction, or null. */
    val proposedTechniqueId: String? = null,
    val message: String,
)

/** A run of consecutive planned readings in one jaw mode (the viewfinder's mode strip, e.g. `Outside x3 > Inside x1`). */
public data class ModeGroup(val jaw: ContactMode, val count: Int)

/**
 * Two counts, never one percent (GUIDED_METROLOGY 9.3). "Determined" is a completeness statement, "verified" a
 * consistency statement; neither means accurate.
 */
public data class Completeness(
    val parameters: Int,
    val rank: Int,
    val dof: Int,
    val determinedParameters: Int,
    val determinedFraction: Double,
    val redundancy: Int,
    val checksPlanned: Int,
    val checksCaptured: Int,
    val checksPassed: Int,
    val openConflicts: Int,
    val unconfirmed: Int,
    val waived: Int,
    val activeAssumptions: Int,
    val assumptionsPassed: Int,
    val assumptionsFailed: Int,
    val outputsWithTarget: Int,
    val outputsInTarget: Int,
    val status: ModelStatus,
    val verifiedBlockers: List<String>,
    /** Plain-English lines, e.g. `determined 8/8 (DOF 0)`; never a single percent. */
    val lines: List<String>,
)

/**
 * The planner's output. [snapshot] is the hashable, serialisable record (`PlanSnapshot`); the rest is derived
 * detail for the viewfinder that has no slot in the snapshot types yet.
 *
 * @property explanations the `explain` string for every plan item: why this item, at this stage, with these numbers.
 *   (A copy is also the last `overlayHints` entry of the item, prefixed `why: `.)
 * @property predictedSigmaMm standard deviation of what the model expects each item to read, `sqrt(a Sigma a')`.
 * @property detectionLimitMm for planned checks: the smallest discrepancy the check can reveal (lambda times the
 *   standard deviation of the expected difference).
 */
public data class PlanResult(
    val snapshot: PlanSnapshot,
    val analysis: Analysis,
    val next: PlannedMeasurement?,
    val queue: List<PlannedMeasurement>,
    val explanations: Map<PlanItemId, String>,
    val predictedSigmaMm: Map<PlanItemId, Double>,
    val detectionLimitMm: Map<PlanItemId, Double>,
    val inferred: List<OutputEstimate>,
    val completeness: Completeness,
    val conflicts: List<ConflictHint>,
    val modeStrip: List<ModeGroup>,
    /** Parameters that no feasible technique can determine with the declared inventory (empty normally). */
    val unreachable: List<String>,
    /** Non-null when the user must be warned that a wrong reading is more likely to go unnoticed. Unconfirmed readings and pinned items do not end it. */
    val weakerCheck: WeakerCheck? = null,
)
