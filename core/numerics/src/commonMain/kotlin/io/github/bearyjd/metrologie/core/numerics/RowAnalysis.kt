package io.github.bearyjd.metrologie.core.numerics

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Per-row redundancy diagnostics of a (whitened) design/Jacobian matrix, for deciding which
 * readings are redundant, critical, or merely informative.
 *
 * @property rank numerical rank of the full matrix.
 * @property leverage hat-matrix diagonal `h_i = |U_i|^2` (U: left singular vectors of the
 *   rank-truncated SVD). `0 <= h_i <= 1`, `sum h_i = rank`. `h_i ~ 1` means row i alone determines
 *   a direction (no redundancy); small `h_i` means other rows explain it.
 * @property rankDrop `rank(A) - rank(A without row i)`: 1 means deleting the row makes a parameter
 *   combination unidentifiable (a critical reading), 0 means the row is not needed for rank.
 * @property distinctTests number of different residual tests the rows offer. Rows whose residuals are perfectly
 *   correlated (all of them when there is one redundant row; two readings that only check each other) have the same
 *   |standardised residual| and are one test, so a multiple-testing correction must count them once.
 */
class RowAnalysis(val rank: Int, val leverage: DoubleArray, val rankDrop: IntArray, val distinctTests: Int) {
    /** Redundancy numbers `1 - h_i` (share of the row's residual not absorbed by the fit). */
    val redundancy: DoubleArray get() = DoubleArray(leverage.size) { 1.0 - leverage[it] }

    /** Rows whose removal lowers the rank. */
    val criticalRows: List<Int> get() = rankDrop.indices.filter { rankDrop[it] > 0 }

    /**
     * Internally standardised residuals `r_i / sqrt(1 - h_i)` for whitened residuals [r]
     * (unit-variance under a correct model). NaN where `1 - h_i` is below 1e-10 (the row cannot
     * be tested: it has no redundancy).
     */
    fun standardisedResiduals(r: DoubleArray): DoubleArray {
        require(r.size == leverage.size)
        return DoubleArray(r.size) { val d = 1.0 - leverage[it]; if (d > UNTESTABLE) r[it] / sqrt(d) else Double.NaN }
    }

    /**
     * Leave-one-out prediction errors in whitened units, `r_i / (1 - h_i)`: the residual row i
     * would have if it were left out of the fit. NaN for rows with no redundancy.
     */
    fun leaveOneOutResiduals(r: DoubleArray): DoubleArray {
        require(r.size == leverage.size)
        return DoubleArray(r.size) { val d = 1.0 - leverage[it]; if (d > UNTESTABLE) r[it] / d else Double.NaN }
    }
}

/**
 * Computes [RowAnalysis] for [a], which should already be whitened (rows divided by sigma).
 * Columns are equilibrated first. Cost: one SVD plus one pivoted QR per row.
 */
fun analyseRows(
    a: Matrix,
    rankTolerance: Double = DEFAULT_RANK_TOLERANCE,
    equilibrate: Boolean = true,
): RowAnalysis {
    val m = a.scaledOrSelf(equilibrate)
    val svd = Svd.decompose(m)
    val r = svd.rank(rankTolerance)
    val lev = DoubleArray(m.rows) { i ->
        var s = 0.0
        for (j in 0 until r) s += svd.u[i, j] * svd.u[i, j]
        s.coerceIn(0.0, 1.0)
    }
    val drop = IntArray(m.rows) { skip ->
        val sub = Matrix.zeros(m.rows - 1, m.cols)
        var k = 0
        for (i in 0 until m.rows) {
            if (i == skip) continue
            for (j in 0 until m.cols) sub[k, j] = m[i, j]
            k++
        }
        r - PivotedQr.decompose(sub, rankTolerance).rank
    }
    // Residual covariance is I - U U^T; |correlation| 1 means the same test.
    val representatives = ArrayList<Int>()
    for (i in 0 until m.rows) {
        if (1.0 - lev[i] <= UNTESTABLE) continue
        val seen = representatives.any { k ->
            var h = 0.0
            for (j in 0 until r) h += svd.u[i, j] * svd.u[k, j]
            abs(h) >= (1.0 - 1e-9) * sqrt((1.0 - lev[i]) * (1.0 - lev[k]))
        }
        if (!seen) representatives += i
    }
    return RowAnalysis(r, lev, drop, representatives.size)
}

/** Rows with `1 - h` at or below this have no redundancy: their residual is zero whatever they read. */
private const val UNTESTABLE = 1e-10

private fun Matrix.scaledOrSelf(equilibrate: Boolean): Matrix = if (equilibrate) equilibrateColumns(this).scaled else this
