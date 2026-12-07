package io.github.bearyjd.metrologie.core.numerics

import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.max
import kotlin.math.sqrt

/**
 * A whitened residual vector `r(x)` (each entry already divided by its sigma, priors included as
 * rows `(x_i - mu_i) / sigma_i`). The cost is `chi^2 = |r|^2`; the MAP/ML estimate minimises it.
 */
interface ResidualFunction {
    val parameterCount: Int
    val residualCount: Int
    fun residuals(x: DoubleArray): DoubleArray

    /** `dr/dx` (residualCount x parameterCount). Default: central finite differences. */
    fun jacobian(x: DoubleArray): Matrix = finiteDifferenceJacobian(this, x)
}

/**
 * Central-difference Jacobian with step `h_j = cbrt(eps) * max(1, |x_j|)` (error O(h^2) plus
 * rounding ~ eps/h, about 1e-10 relative for smooth functions). Pass a looser rank tolerance than
 * the default if you rely on it near singular configurations.
 */
fun finiteDifferenceJacobian(f: ResidualFunction, x: DoubleArray): Matrix {
    val jac = Matrix.zeros(f.residualCount, f.parameterCount)
    val xp = x.copyOf()
    for (j in x.indices) {
        val h = cbrt(MACHINE_EPSILON) * max(1.0, abs(x[j]))
        xp[j] = x[j] + h
        val rp = f.residuals(xp)
        xp[j] = x[j] - h
        val rm = f.residuals(xp)
        xp[j] = x[j]
        for (i in rp.indices) jac[i, j] = (rp[i] - rm[i]) / (2.0 * h)
    }
    return jac
}

enum class NonlinearMethod { GAUSS_NEWTON, LEVENBERG_MARQUARDT }

enum class ConvergenceStatus {
    /** A gradient, step or cost-change criterion was met. */
    CONVERGED,
    MAX_ITERATIONS,
    /** No step could reduce the cost (stuck at a non-stationary point or noise floor). */
    NO_PROGRESS,
    /** Residuals or Jacobian became NaN/Infinity. */
    NON_FINITE,
}

/**
 * Solver settings. Defaults: the gradient test is `|J^T r|_inf <= gradientTolerance` on the
 * whitened problem; the step test is `|dx| <= stepTolerance * (|x| + stepTolerance)`; the cost
 * test is `(cost_old - cost_new) <= costTolerance * cost_old` after an accepted step.
 */
data class NonlinearOptions(
    val method: NonlinearMethod = NonlinearMethod.LEVENBERG_MARQUARDT,
    val maxIterations: Int = 100,
    val gradientTolerance: Double = 1e-10,
    val stepTolerance: Double = 1e-10,
    val costTolerance: Double = 1e-14,
    val initialDamping: Double = 1e-3,
    val rankTolerance: Double = DEFAULT_RANK_TOLERANCE,
)

/**
 * Outcome of [solveNonlinearLeastSquares].
 * @property covariance `(J^T J)^-1` at the estimate (first-order; pseudo-inverse if rank-deficient).
 * @property residuals whitened residuals at the estimate.
 * @property chiSquare `|r|^2`.
 * @property dof `residualCount - rank`.
 */
class NonlinearResult(
    val estimate: DoubleArray,
    val covariance: Matrix,
    val residuals: DoubleArray,
    val chiSquare: Double,
    val dof: Int,
    val rank: Int,
    val iterations: Int,
    val status: ConvergenceStatus,
) {
    val converged: Boolean get() = status == ConvergenceStatus.CONVERGED
    val isFullRank: Boolean get() = rank == estimate.size
    val pValue: Double get() = if (dof >= 1) chiSquareSurvival(chiSquare, dof) else Double.NaN
}

private fun cost(r: DoubleArray): Double { var s = 0.0; for (v in r) s += v * v; return s }

/**
 * Gauss-Newton (with step halving) or Levenberg-Marquardt (Marquardt column scaling, Moore-style
 * running maximum) minimisation of `|r(x)|^2` from [x0].
 *
 * Steps are solved as linear least-squares problems (SVD of J, or of `[J; sqrt(lambda) D]` for LM),
 * never through `J^T J`. If J is rank-deficient the minimum-norm step is taken, so unidentifiable
 * directions stay at their initial values. Deterministic.
 */
fun solveNonlinearLeastSquares(
    f: ResidualFunction,
    x0: DoubleArray,
    options: NonlinearOptions = NonlinearOptions(),
): NonlinearResult {
    val n = f.parameterCount
    require(x0.size == n)
    var x = x0.copyOf()
    var r = f.residuals(x)
    var c = cost(r)
    var lambda = options.initialDamping
    val dScale = DoubleArray(n)
    var status = ConvergenceStatus.MAX_ITERATIONS
    var iter = 0
    if (!c.isFinite()) status = ConvergenceStatus.NON_FINITE
    while (status == ConvergenceStatus.MAX_ITERATIONS && iter < options.maxIterations) {
        val jac = f.jacobian(x)
        if (jac.data.any { !it.isFinite() }) { status = ConvergenceStatus.NON_FINITE; break }
        val g = jac.transpose() * r
        if (g.maxOf { abs(it) } <= options.gradientTolerance) { status = ConvergenceStatus.CONVERGED; break }
        for (j in 0 until n) dScale[j] = max(dScale[j], norm2(jac.column(j)))
        iter++
        var accepted = false
        var tries = 0
        while (!accepted && tries < 60) {
            tries++
            val step: DoubleArray
            if (options.method == NonlinearMethod.GAUSS_NEWTON) {
                val neg = DoubleArray(r.size) { -r[it] }
                val full = Svd.decompose(jac).solve(neg, options.rankTolerance)
                val scale = 1.0 / (1 shl minOf(tries - 1, 30))
                step = DoubleArray(n) { full[it] * scale }
            } else {
                val m = r.size
                val aug = Matrix.zeros(m + n, n)
                for (i in 0 until m) for (j in 0 until n) aug[i, j] = jac[i, j]
                val sl = sqrt(lambda)
                for (j in 0 until n) aug[m + j, j] = sl * (if (dScale[j] > 0.0) dScale[j] else 1.0)
                val rhs = DoubleArray(m + n)
                for (i in 0 until m) rhs[i] = -r[i]
                step = Svd.decompose(aug).solve(rhs, options.rankTolerance)
            }
            val xn = DoubleArray(n) { x[it] + step[it] }
            val rn = f.residuals(xn)
            val cn = cost(rn)
            if (cn.isFinite() && cn < c) {
                val stepSmall = norm2(step) <= options.stepTolerance * (norm2(x) + options.stepTolerance)
                val costSmall = c - cn <= options.costTolerance * c
                x = xn; r = rn
                c = cn
                accepted = true
                if (options.method == NonlinearMethod.LEVENBERG_MARQUARDT) lambda = max(lambda / 3.0, 1e-15)
                if (stepSmall || costSmall || c == 0.0) status = ConvergenceStatus.CONVERGED
            } else {
                if (options.method == NonlinearMethod.LEVENBERG_MARQUARDT) lambda *= 4.0
                if (norm2(step) <= options.stepTolerance * (norm2(x) + options.stepTolerance)) {
                    // a vanishing step cannot lower the cost: stationary to working precision
                    status = ConvergenceStatus.CONVERGED
                    break
                }
            }
        }
        if (!accepted && status == ConvergenceStatus.MAX_ITERATIONS) status = ConvergenceStatus.NO_PROGRESS
    }
    val jac = f.jacobian(x)
    val (cov, rank) = covarianceFromJacobian(jac, options.rankTolerance)
    return NonlinearResult(x, cov, r, cost(r), r.size - rank, rank, iter, status)
}
