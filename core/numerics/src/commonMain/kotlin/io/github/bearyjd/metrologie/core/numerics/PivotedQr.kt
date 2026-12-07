package io.github.bearyjd.metrologie.core.numerics

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Householder QR with column pivoting: `A P = Q R`.
 *
 * Numerical rank is the number of leading diagonal entries of R with
 * `|R[k,k]| > relativeTolerance * |R[0,0]|` (pivoting makes the diagonal non-increasing in
 * magnitude, up to rounding). Use on column-equilibrated matrices ([equilibrateColumns]).
 * QR with pivoting is not guaranteed rank-revealing in pathological (Kahan-type) cases; where the
 * decision matters this module cross-checks with [Svd].
 */
class PivotedQr private constructor(
    val rows: Int,
    val cols: Int,
    private val qr: DoubleArray,
    private val tau: DoubleArray,
    /** `permutation[k]` = original column index placed at position k. */
    val permutation: IntArray,
    val rank: Int,
    val relativeTolerance: Double,
) {
    private val steps get() = minOf(rows, cols)

    /** Diagonal of R (length min(rows, cols)), in pivot order. */
    fun rDiagonal(): DoubleArray = DoubleArray(steps) { qr[it * cols + it] }

    /** Upper-trapezoidal R (min(rows, cols) x cols), columns in pivot order. */
    fun r(): Matrix {
        val m = Matrix.zeros(steps, cols)
        for (i in 0 until steps) for (j in i until cols) m[i, j] = qr[i * cols + j]
        return m
    }

    /** Computes `Q^T b` (length [rows]). */
    fun applyQt(b: DoubleArray): DoubleArray {
        require(b.size == rows)
        val y = b.copyOf()
        for (k in 0 until steps) reflect(k, y)
        return y
    }

    /** Computes `Q b` (length [rows]). */
    fun applyQ(b: DoubleArray): DoubleArray {
        require(b.size == rows)
        val y = b.copyOf()
        for (k in steps - 1 downTo 0) reflect(k, y)
        return y
    }

    private fun reflect(k: Int, y: DoubleArray) {
        if (tau[k] == 0.0) return
        var w = y[k]
        for (i in k + 1 until rows) w += qr[i * cols + k] * y[i]
        w *= tau[k]
        y[k] -= w
        for (i in k + 1 until rows) y[i] -= w * qr[i * cols + k]
    }

    /**
     * "Basic" least-squares solution of `A x = b`: the [rank] pivot columns are fitted and the
     * remaining unknowns are set to zero. Not the minimum-norm solution (use [Svd.solve] for that).
     */
    fun solveBasic(b: DoubleArray): DoubleArray {
        val c = applyQt(b)
        val z = DoubleArray(rank)
        for (i in rank - 1 downTo 0) {
            var s = c[i]
            for (j in i + 1 until rank) s -= qr[i * cols + j] * z[j]
            z[i] = s / qr[i * cols + i]
        }
        val x = DoubleArray(cols)
        for (j in 0 until rank) x[permutation[j]] = z[j]
        return x
    }

    /**
     * Orthonormal basis of the (numerical) null space of A as the columns of a `cols x (cols-rank)`
     * matrix, in original column order. Built from `x = P [-R11^-1 R12; I]` and then
     * orthonormalised (modified Gram-Schmidt, two passes). Zero columns if A has full column
     * rank. The basis is unique only up to rotation and sign.
     */
    fun nullSpace(): Matrix {
        val nul = cols - rank
        val basis = Matrix.zeros(cols, nul)
        for (c in 0 until nul) {
            val z = DoubleArray(rank)
            for (i in rank - 1 downTo 0) {
                var s = -qr[i * cols + rank + c]
                for (j in i + 1 until rank) s -= qr[i * cols + j] * z[j]
                z[i] = s / qr[i * cols + i]
            }
            for (j in 0 until rank) basis[permutation[j], c] = z[j]
            basis[permutation[rank + c], c] = 1.0
        }
        for (c in 0 until nul) {
            repeat(2) {
                for (p in 0 until c) {
                    var d = 0.0
                    for (i in 0 until cols) d += basis[i, p] * basis[i, c]
                    for (i in 0 until cols) basis[i, c] -= d * basis[i, p]
                }
            }
            var n = 0.0
            for (i in 0 until cols) n += basis[i, c] * basis[i, c]
            n = sqrt(n)
            for (i in 0 until cols) basis[i, c] /= n
        }
        return basis
    }

    companion object {
        /** Factorises [a]; [a] is not modified. */
        fun decompose(a: Matrix, relativeTolerance: Double = DEFAULT_RANK_TOLERANCE): PivotedQr {
            require(relativeTolerance >= 0.0)
            val m = a.rows
            val n = a.cols
            val q = a.data.copyOf()
            val steps = minOf(m, n)
            val tau = DoubleArray(steps)
            val perm = IntArray(n) { it }
            for (k in 0 until steps) {
                // pivot: largest trailing column norm (recomputed each step; robust, O(mn))
                var best = k
                var bestNorm = -1.0
                for (j in k until n) {
                    var s = 0.0
                    for (i in k until m) s += q[i * n + j] * q[i * n + j]
                    if (s > bestNorm) { bestNorm = s; best = j }
                }
                if (best != k) {
                    for (i in 0 until m) {
                        val t = q[i * n + k]; q[i * n + k] = q[i * n + best]; q[i * n + best] = t
                    }
                    val t = perm[k]; perm[k] = perm[best]; perm[best] = t
                }
                var alpha = 0.0
                for (i in k until m) alpha += q[i * n + k] * q[i * n + k]
                alpha = sqrt(alpha)
                if (alpha == 0.0) { tau[k] = 0.0; continue }
                val x0 = q[k * n + k]
                val beta = if (x0 >= 0.0) -alpha else alpha
                val denom = x0 - beta
                for (i in k + 1 until m) q[i * n + k] /= denom
                tau[k] = (beta - x0) / beta
                q[k * n + k] = beta
                for (j in k + 1 until n) {
                    var w = q[k * n + j]
                    for (i in k + 1 until m) w += q[i * n + k] * q[i * n + j]
                    w *= tau[k]
                    q[k * n + j] -= w
                    for (i in k + 1 until m) q[i * n + j] -= w * q[i * n + k]
                }
            }
            var rank = 0
            if (steps > 0) {
                val r0 = abs(q[0])
                if (r0 > 0.0) {
                    while (rank < steps && abs(q[rank * n + rank]) > relativeTolerance * r0) rank++
                }
            }
            return PivotedQr(m, n, q, tau, perm, rank, relativeTolerance)
        }
    }
}
