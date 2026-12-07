package io.github.bearyjd.metrologie.core.model

import kotlinx.serialization.Serializable

/*
 * The four axes of DATA_MODEL section 1 principle 2 are kept in separate types and are never merged:
 *   ValueClass (what kind of knowledge)  ValueSource (who produced it)
 *   Confirmation (has a human accepted it)  ModelStatus (is the whole model determined or verified).
 */

/** What kind of knowledge a value is. Derived by the analyzer from evidence, never typed in. */
@Serializable
public enum class ValueClass { ESTIMATED, MEASURED, INFERRED, ASSUMED }

/** Who or what produced the evidence. Recorded at creation and immutable. */
@Serializable
public enum class ValueSource {
    INSTRUMENT, MANUAL_ENTRY, VISION, DEPTH, COMPANION_JOB, ESTIMATOR,
    USER_ASSUMPTION, TEMPLATE_DEFAULT, IMPORTED, SIMULATED
}

/** Has a human (or a stated policy) accepted this item? Applies to readings, features, assumptions. */
@Serializable
public enum class Confirmation { PROPOSED, CONFIRMED_BY_USER, AUTO_ACCEPTED, REJECTED, SUPERSEDED }

/** True for the two confirmation states that make a reading estimator evidence (I-3). */
public val Confirmation.isAccepted: Boolean
    get() = this == Confirmation.CONFIRMED_BY_USER || this == Confirmation.AUTO_ACCEPTED

/** Status of the whole model, computed by the planner. "Determined" is never "verified". */
@Serializable
public enum class ModelStatus { UNDER_CONSTRAINED, DETERMINED_UNVERIFIED, VERIFIED, INCONSISTENT }

/** Sources that may legitimately produce a MEASURED value (I-3, I-4). */
public val ValueSource.canBeMeasured: Boolean
    get() = this == ValueSource.INSTRUMENT || this == ValueSource.MANUAL_ENTRY
