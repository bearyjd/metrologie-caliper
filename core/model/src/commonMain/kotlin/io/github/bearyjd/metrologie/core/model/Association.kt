package io.github.bearyjd.metrologie.core.model

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

@Serializable
public enum class AssociationMethod { PLANNED_ACTIVE, USER_ASSIGNED, SUGGESTION_ACCEPTED, AUTO_TRACKED, IMPORTED }

@Serializable
public data class AssociationCandidate(val planItemId: PlanItemId? = null, val featureId: FeatureId? = null, val score: Double, val mahalanobis: Double? = null)

/**
 * Append-only, revisioned binding of a [Measurement] to a plan item / feature / parameters. The single source of
 * truth for links (X-6). A measurement used in estimation has exactly one live (non-superseded) association (I-10).
 */
@Serializable
public data class Association(
    val id: String,
    val revision: Int,
    val supersedes: String? = null,
    val measurementId: MeasurementId,
    val planItemId: PlanItemId? = null,
    val techniqueId: String? = null,
    val featureId: FeatureId? = null,
    val targets: List<ParamRef> = emptyList(),
    val method: AssociationMethod,
    val candidates: List<AssociationCandidate> = emptyList(),
    val registration: RegistrationQuality? = null,
    val decidedBy: ActorInfo,
    val decidedAt: ClockStamp,
)

@Serializable
public enum class AggregateRule { MEAN, MEDIAN, LAST }

/**
 * Repeated readings of one technique, aggregated for the estimator (I-16). Technique bias is shared and does not
 * average down: sigma^2 = sigmaRepeat^2 / n + sigmaTechnique^2.
 */
@Serializable
public data class ReadingGroup(
    val id: String,
    val techniqueId: String,
    val members: List<MeasurementId>,
    val aggregate: AggregateRule,
    val sigmaRepeat: Double,
    val sigmaTechnique: Double,
) {
    /** Combined standard uncertainty of the aggregate, per the formula above. */
    public fun combinedSigma(): Double {
        val n = members.size.coerceAtLeast(1)
        return kotlin.math.sqrt(sigmaRepeat * sigmaRepeat / n + sigmaTechnique * sigmaTechnique)
    }
}

// ---- assumptions and constraints

@Serializable
public enum class AssumptionKind { EQUAL_DIAMETER, REGULAR_GRID, CENTRED_PATTERN, AXIS_ALIGNED, RIGHT_ANGLE, STANDARD_SIZE, USER_NOMINAL, DISCRETE_CHOICE }

@Serializable
public enum class AssumptionTestStatus { UNTESTED, PASSED, FAILED, WAIVED }

/** First-class, toggleable, testable assumption (MEASUREMENT_PLANNER recommendation 5). */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
public data class Assumption(
    val id: AssumptionId,
    val revision: Int,
    val supersedes: AssumptionId? = null,
    val kind: AssumptionKind,
    val active: Boolean,
    val targets: List<ParamRef> = emptyList(),
    val nominal: Quantity? = null,
    val decision: Confirmation,
    val testPlanItems: List<PlanItemId> = emptyList(),
    val testStatus: AssumptionTestStatus,
    val waiveReason: String? = null,
    val proposedBy: ValueSource,
    val decidedBy: ActorInfo? = null,
    /** Set for [AssumptionKind.STANDARD_SIZE] only, and left out of the JSON when null. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val standardSize: StandardSizeChoice? = null,
)

/**
 * The table size a person accepted ([StandardHardware] id) and the reading it was accepted for. The reading stays in its
 * ledger as it was; [differenceMm] is [readingMm] minus the nominal in [Assumption.nominal].
 */
@Serializable
public data class StandardSizeChoice(val sizeId: String, val measurementId: MeasurementId, val readingMm: Double, val differenceMm: Double)

@Serializable
public enum class ConstraintMode { SOFT, HARD_AT_EXPORT }

@Serializable
public enum class RelationKind { PARALLEL, PERPENDICULAR, CONCENTRIC, EQUAL, SYMMETRIC }

/**
 * Anything that restricts the parameter vector. Mostly derived each solve; only user-authored
 * [GeometricRelation] (FUTURE free-form mode) is stored. JSON discriminator is `type`.
 */
@Serializable
public sealed interface Constraint {
    public val id: String

    @Serializable @kotlinx.serialization.SerialName("ReadingConstraint")
    public data class ReadingConstraint(
        override val id: String, val readingGroup: String, val techniqueId: String, val sigmaUsed: Double, val mode: ConstraintMode,
    ) : Constraint

    @Serializable @kotlinx.serialization.SerialName("AssumptionConstraint")
    public data class AssumptionConstraint(override val id: String, val assumptionId: AssumptionId) : Constraint

    @Serializable @kotlinx.serialization.SerialName("GeometricRelation")
    public data class GeometricRelation(
        override val id: String, val kind: RelationKind, val a: FeatureId, val b: FeatureId, val decision: Confirmation,
    ) : Constraint
}
