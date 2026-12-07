package io.github.bearyjd.metrologie.core.numerics

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin

private const val GAMMA_EPS = 1e-16
private const val GAMMA_MAX_ITER = 10_000
private const val TINY = 1e-300

private val LANCZOS = doubleArrayOf(
    0.99999999999980993, 676.5203681218851, -1259.1392167224028, 771.32342877765313,
    -176.61502916214059, 12.507343278686905, -0.13857109526572012,
    9.9843695780195716e-6, 1.5056327351493116e-7,
)

/** Natural log of the gamma function for x > 0 (Lanczos, g = 7, n = 9; about 1e-15 relative). */
fun lnGamma(x: Double): Double {
    require(x > 0.0) { "lnGamma needs x > 0" }
    if (x < 0.5) return ln(PI / sin(PI * x)) - lnGamma(1.0 - x)
    val z = x - 1.0
    var s = LANCZOS[0]
    for (i in 1 until 9) s += LANCZOS[i] / (z + i)
    val t = z + 7.5
    return 0.5 * ln(2.0 * PI) + (z + 0.5) * ln(t) - t + ln(s)
}

/** Regularised lower incomplete gamma `P(a, x)`, a > 0, x >= 0. Series / continued fraction. */
fun regularizedGammaP(a: Double, x: Double): Double {
    require(a > 0.0 && x >= 0.0)
    if (x == 0.0) return 0.0
    return if (x < a + 1.0) gammaSeries(a, x) else 1.0 - gammaContinuedFraction(a, x)
}

/** Regularised upper incomplete gamma `Q(a, x) = 1 - P(a, x)`, computed without cancellation. */
fun regularizedGammaQ(a: Double, x: Double): Double {
    require(a > 0.0 && x >= 0.0)
    if (x == 0.0) return 1.0
    return if (x < a + 1.0) 1.0 - gammaSeries(a, x) else gammaContinuedFraction(a, x)
}

private fun gammaSeries(a: Double, x: Double): Double {
    var ap = a
    var term = 1.0 / a
    var sum = term
    for (n in 0 until GAMMA_MAX_ITER) {
        ap += 1.0
        term *= x / ap
        sum += term
        if (abs(term) < abs(sum) * GAMMA_EPS) break
    }
    return sum * exp(-x + a * ln(x) - lnGamma(a))
}

private fun gammaContinuedFraction(a: Double, x: Double): Double {
    // modified Lentz
    var b = x + 1.0 - a
    var c = 1.0 / TINY
    var d = 1.0 / b
    var h = d
    for (i in 1..GAMMA_MAX_ITER) {
        val an = -i * (i - a)
        b += 2.0
        d = an * d + b
        if (abs(d) < TINY) d = TINY
        c = b + an / c
        if (abs(c) < TINY) c = TINY
        d = 1.0 / d
        val del = d * c
        h *= del
        if (abs(del - 1.0) < 1e-15) break
    }
    return exp(-x + a * ln(x) - lnGamma(a)) * h
}

/**
 * Survival function (upper tail, p-value) of the chi-square distribution:
 * `P(X >= x)` for X ~ chi-square([dof]) with `dof >= 1`. Equals `Q(dof/2, x/2)`.
 * Use as the p-value of a global chi-square consistency test: a small value means the data and
 * model disagree.
 */
fun chiSquareSurvival(x: Double, dof: Int): Double {
    require(dof >= 1) { "dof must be >= 1" }
    if (x <= 0.0) return 1.0
    return regularizedGammaQ(dof / 2.0, x / 2.0)
}

/**
 * Critical value `c` with `P(X >= c) = 1 - confidence` (e.g. confidence 0.95, dof 1 gives 3.841),
 * by bisection on [chiSquareSurvival]; accurate to about 1e-12 relative.
 */
fun chiSquareCriticalValue(confidence: Double, dof: Int): Double {
    require(confidence > 0.0 && confidence < 1.0)
    val target = 1.0 - confidence
    var lo = 0.0
    var hi = maxOf(1.0, dof.toDouble())
    while (chiSquareSurvival(hi, dof) > target) hi *= 2.0
    repeat(200) {
        val mid = 0.5 * (lo + hi)
        if (chiSquareSurvival(mid, dof) > target) lo = mid else hi = mid
    }
    return 0.5 * (lo + hi)
}
