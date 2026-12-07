package io.github.bearyjd.metrologie.core.numerics

import kotlin.math.sqrt

/**
 * Result of a linear least-squares fit `y ~ A x` with measurement standard deviations.
 *
 * @property estimate x_hat (minimum-norm in the identifiable subspace if [rank] < n).
 * @property covariance `(A^T W A)^-1` with `W = diag(1/sigma^2)`, as a pseudo-inverse restricted
 *   to the identifiable subspace when rank-deficient (then null-space directions have zero, not
 *   infinite, variance here: check [rank] / [isFullRank] before trusting it).
 * @property residuals raw residuals `y - A x_hat`.
 * @property whitenedResiduals `(y - A x_hat) / sigma`.
 * @property chiSquare sum of squared whitened residuals.
 * @property dof `rows - rank` (degrees of freedom of the chi-square test).
 * @property rank numerical rank of the equilibrated, whitened design matrix.
 * @property conditionNumber of the equilibrated, whitened design matrix.
 */
class LeastSquaresResult(
    val estimate: DoubleArray,
    val covariance: Matrix,
    val residuals: DoubleArray,
    val whitenedResiduals: DoubleArray,
    val chiSquare: Double,
    val dof: Int,
    val rank: Int,
    val conditionNumber: Double,
) {
    val isFullRank: Boolean get() = rank == estimate.size

    /** Standard deviation of each parameter, `sqrt(diag(covariance))`. */
    fun standardErrors(): DoubleArray = DoubleArray(estimate.size) { sqrt(covariance[it, it]) }

    /** Chi-square p-value; NaN when `dof <= 0` (no redundancy, nothing to test). */
    val pValue: Double get() = if (dof >= 1) chiSquareSurvival(chiSquare, dof) else Double.NaN
}

/**
 * Weighted linear least squares `min sum ((y_i - a_i x) / sigma_i)^2`.
 *
 * Numerics: rows are whitened by `1/sigma`, columns are equilibrated (unless [equilibrate] is
 * false), the solution comes from column-pivoted Householder QR when the SVD confirms full rank
 * and from the truncated SVD (minimum norm) otherwise. The covariance comes from the singular
 * values of the whitened matrix; the normal equations `A^T W A` are never formed.
 *
 * @param sigma one standard deviation per row (> 0).
 */
fun weightedLeastSquares(
    a: Matrix,
    y: DoubleArray,
    sigma: DoubleArray,
    equilibrate: Boolean = true,
    rankTolerance: Double = DEFAULT_RANK_TOLERANCE,
): LeastSquaresResult {
    require(y.size == a.rows && sigma.size == a.rows) { "row count mismatch" }
    require(sigma.all { it > 0.0 && it.isFinite() }) { "sigma must be positive and finite" }
    val n = a.cols
    val aw = a.copy()
    val yw = DoubleArray(a.rows) { y[it] / sigma[it] }
    for (i in 0 until a.rows) for (j in 0 until n) aw[i, j] = a[i, j] / sigma[i]
    val eq = if (equilibrate) equilibrateColumns(aw) else Equilibrated(aw, DoubleArray(n) { 1.0 })
    val svd = Svd.decompose(eq.scaled)
    val rank = svd.rank(rankTolerance)
    val zs: DoubleArray = if (rank == n) {
        val qr = PivotedQr.decompose(eq.scaled, rankTolerance)
        if (qr.rank == n) qr.solveBasic(yw) else svd.solve(yw, rankTolerance)
    } else {
        svd.solve(yw, rankTolerance)
    }
    val x = DoubleArray(n) { zs[it] / eq.scale[it] }
    val cs = svd.gramPseudoInverse(rankTolerance)
    val cov = Matrix.zeros(n, n)
    for (i in 0 until n) for (j in 0 until n) cov[i, j] = cs[i, j] / (eq.scale[i] * eq.scale[j])
    val fit = a * x
    val res = DoubleArray(a.rows) { y[it] - fit[it] }
    val wres = DoubleArray(a.rows) { res[it] / sigma[it] }
    var chi = 0.0
    for (r in wres) chi += r * r
    return LeastSquaresResult(x, cov, res, wres, chi, a.rows - rank, rank, svd.conditionNumber)
}

/** Ordinary least squares (all sigma = 1); see [weightedLeastSquares]. */
fun leastSquares(a: Matrix, y: DoubleArray, rankTolerance: Double = DEFAULT_RANK_TOLERANCE): LeastSquaresResult =
    weightedLeastSquares(a, y, DoubleArray(a.rows) { 1.0 }, true, rankTolerance)

/**
 * Parameter covariance `(J^T J)^-1` from a whitened Jacobian (pseudo-inverse if rank-deficient),
 * with column equilibration. Returns the covariance and the rank.
 */
internal fun covarianceFromJacobian(j: Matrix, rankTolerance: Double): Pair<Matrix, Int> {
    val eq = equilibrateColumns(j)
    val svd = Svd.decompose(eq.scaled)
    val cs = svd.gramPseudoInverse(rankTolerance)
    val n = j.cols
    val cov = Matrix.zeros(n, n)
    for (a in 0 until n) for (b in 0 until n) cov[a, b] = cs[a, b] / (eq.scale[a] * eq.scale[b])
    return cov to svd.rank(rankTolerance)
}

/** Standardised parameter deviations `delta_i / sqrt(Sigma_ii)` (NaN where the variance is 0). */
fun standardisedDeviations(delta: DoubleArray, covariance: Matrix): DoubleArray =
    DoubleArray(delta.size) { delta[it] / sqrt(covariance[it, it]).let { s -> if (s > 0.0) s else Double.NaN } }

/** Result of [mahalanobis]. */
class MahalanobisResult(val distanceSquared: Double, val dof: Int, val pValue: Double)

/**
 * Squared Mahalanobis distance `d^T Sigma^+ d` of [delta] under covariance [covariance]
 * (symmetric PSD; pseudo-inverse over its numerical rank, [dof] = that rank). Under a correct
 * model `d^2 ~ chi-square(dof)`; [MahalanobisResult.pValue] is the survival probability (NaN if
 * dof = 0). Use for vector-valued consistency checks, e.g. estimate vs prior or two estimates
 * (pass the summed covariances).
 */
fun mahalanobis(delta: DoubleArray, covariance: Matrix, rankTolerance: Double = DEFAULT_RANK_TOLERANCE): MahalanobisResult {
    require(covariance.rows == delta.size && covariance.cols == delta.size)
    // Symmetric PSD: its SVD equals its eigen-decomposition, so Sigma^+ = V S^-1 U^T = V S^-1 V^T.
    val svd = Svd.decompose(covariance)
    val r = svd.rank(rankTolerance)
    var d2 = 0.0
    for (k in 0 until r) {
        var c = 0.0
        for (i in delta.indices) c += svd.v[i, k] * delta[i]
        d2 += c * c / svd.singularValues[k]
    }
    return MahalanobisResult(d2, r, if (r >= 1) chiSquareSurvival(d2, r) else Double.NaN)
}
