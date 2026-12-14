package io.github.bearyjd.metrologie.core.model

import kotlinx.serialization.Serializable

/**
 * The clearance a person chose for one printer and material, for example after trying a fit coupon. It changes design constants
 * of the phone case only; it is never applied to a reading. A choice, not a measurement and not a recommendation.
 */
@Serializable
public data class FitProfile(
    val printer: String,
    val material: String,
    /** Gap on each side between phone and case, millimetres: positive = more clearance, negative = interference. */
    val fitMm: Double,
    /** Wall and back thickness; null keeps the case default. */
    val wallMm: Double? = null,
    /** How far the rim folds over the screen edge (0 = no lip); null keeps the case default. */
    val lipMm: Double? = null,
)
