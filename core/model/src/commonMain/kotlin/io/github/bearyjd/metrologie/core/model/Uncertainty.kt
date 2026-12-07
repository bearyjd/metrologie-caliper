package io.github.bearyjd.metrologie.core.model

import kotlinx.serialization.Serializable

/** Basis of an uncertainty value, ordered from weakest to strongest evidence. */
@Serializable
public enum class UncertaintyBasis { PLACEHOLDER, MODEL_DEFAULT, USER_ASSERTED, DATASHEET_MPE, REPEATABILITY_SAMPLE, GAUGE_BLOCK_CHECK }

@Serializable
public enum class TermType { TYPE_A, TYPE_B }

@Serializable
public enum class Distribution { RECTANGULAR, NORMAL, TRIANGULAR }

/** One line of the uncertainty budget. [standard] is already resolved to k = 1. */
@Serializable
public data class UncertaintyTerm(
    val name: String,
    val type: TermType,
    val distribution: Distribution,
    /** Half-width (rectangular) or sigma (normal). */
    val parameter: Double,
    val standard: Double,
    /** Where the term came from; by convention starts with `PLACEHOLDER` when it is one (ADR-0001). */
    val source: String,
)

/**
 * Standard uncertainty (k = 1) with its budget. Expanded uncertainty is derived for display with [expanded].
 * A [UncertaintyBasis.PLACEHOLDER] value is honest but cannot support a "verified" claim (I-6, ADR-0001).
 */
@Serializable
public data class Uncertainty(
    /** 1-sigma in the quantity's canonical unit; must be finite and > 0 for anything that enters the estimator. */
    val standard: Double,
    val effectiveDof: Double? = null,
    val terms: List<UncertaintyTerm>,
    /** Weakest basis among the terms. */
    val basis: UncertaintyBasis,
    /** Version of the budget formula. */
    val modelVersion: String,
) {
    /** Expanded uncertainty U = k * u (display only). */
    public fun expanded(k: Double = 2.0): Double = k * standard

    /** True if the basis or any term is a placeholder. A placeholder blocks `VERIFIED` (I-6). */
    public val isPlaceholder: Boolean
        get() = basis == UncertaintyBasis.PLACEHOLDER || terms.any { it.source.startsWith(PLACEHOLDER_PREFIX) }

    public companion object {
        public const val PLACEHOLDER_PREFIX: String = "PLACEHOLDER"

        /** Convenience: a placeholder budget with a single term. The caller must state why. */
        public fun placeholder(standard: Double, name: String, modelVersion: String = "budget-0"): Uncertainty =
            Uncertainty(
                standard = standard,
                terms = listOf(UncertaintyTerm(name, TermType.TYPE_B, Distribution.NORMAL, standard, standard, PLACEHOLDER_PREFIX)),
                basis = UncertaintyBasis.PLACEHOLDER,
                modelVersion = modelVersion,
            )
    }
}

/** Accuracy classes from MEASUREMENT_PLANNER section 7 (numeric targets are owned by VALIDATION; none claimed here). */
@Serializable
public enum class AccuracyClass { ROUGH, HOBBY_CAD, FUNCTIONAL_PRINT, MECHANICAL_REPLACEMENT }
