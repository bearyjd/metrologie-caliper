package io.github.bearyjd.metrologie.feature.projects

import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.session.VisualPrior

/**
 * A phone's published outer size as reported by an online assistant (ADR-0014). It is a claim about a model number,
 * not a measurement of the phone in hand: the user must confirm it and the caliper readings replace it.
 */
data class PhoneSpec(val name: String, val lengthMm: Double, val widthMm: Double, val thicknessMm: Double) {
    /** Null when the numbers are plausible for a handheld phone; otherwise why not. A wrong recall must never reach a prior. */
    fun problem(): String? = when {
        name.isBlank() -> "no model name"
        listOf(lengthMm, widthMm, thicknessMm).any { !it.isFinite() } -> "a size is not a number"
        lengthMm !in 100.0..260.0 -> "length ${lengthMm} mm is not a phone length"
        widthMm !in 50.0..130.0 -> "width ${widthMm} mm is not a phone width"
        thicknessMm !in 5.0..20.0 -> "thickness ${thicknessMm} mm is not a phone thickness"
        widthMm >= lengthMm -> "width is not smaller than length"
        else -> null
    }

    /**
     * Block-template priors. sigma is a HYPOTHESIS: a recalled or searched size can be off by a model variant or a
     * camera bump, so it is wide (max 1.5 mm or 2 %) and is replaced by the caliper reading.
     */
    fun blockPriors(): Map<String, VisualPrior> {
        require(problem() == null) { "implausible phone size: ${problem()}" }
        fun p(mm: Double) = VisualPrior(mm, maxOf(1.5, 0.02 * mm), ValueSource.USER_ASSUMPTION)
        return mapOf("L" to p(lengthMm), "W" to p(widthMm), "T" to p(thicknessMm))
    }
}
