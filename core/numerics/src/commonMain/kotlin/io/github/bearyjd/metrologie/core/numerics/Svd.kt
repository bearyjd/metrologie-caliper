package io.github.bearyjd.metrologie.core.numerics

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Thin singular value decomposition `A = U diag(s) V^T` by one-sided (Hestenes) Jacobi rotations.
 * With `k = min(rows, cols)`: [u] is rows x k, [v] is cols x k, [singularValues] has length k in
 * descending order. Columns of U belonging to exactly-zero singular values are zero vectors.
 * Jacobi SVD computes small singular values to high relative accuracy and is fast enough for the
 * problem sizes here (tens of parameters).
 */
class Svd private constructor(val u: Matrix, val singularValues: DoubleArray, val v: Matrix) {

    /** `s_max / s_min`; positive infinity if `s_min == 0`; 1 for an empty matrix. */
    val conditionNumber: Double
        get() = when {
            singularValues.isEmpty() -> 1.0
            singularValues.last() == 0.0 -> Double.POSITIVE_INFINITY
            else -> singularValues.first() / singularValues.last()
        }

    /** Number of singular values `> relativeTolerance * s_max`. */
    fun rank(relativeTolerance: Double = DEFAULT_RANK_TOLERANCE): Int {
        if (singularValues.isEmpty() || singularValues[0] == 0.0) return 0
        val cut = relativeTolerance * singularValues[0]
        return singularValues.count { it > cut }
    }

    /**
     * Minimum-norm least-squares solution `x = V S^+ U^T b`, truncating singular values at
     * `relativeTolerance * s_max`.
     */
    fun solve(b: DoubleArray, relativeTolerance: Double = DEFAULT_RANK_TOLERANCE): DoubleArray {
        require(b.size == u.rows)
        val r = rank(relativeTolerance)
        val x = DoubleArray(v.rows)
        for (j in 0 until r) {
            var c = 0.0
            for (i in 0 until u.rows) c += u[i, j] * b[i]
            c /= singularValues[j]
            for (i in 0 until v.rows) x[i] += v[i, j] * c
        }
        return x
    }

    /**
     * Pseudo-inverse of `A^T A`: `V_r diag(1/s^2) V_r^T`, i.e. the covariance of a unit-variance
     * least-squares fit, computed from singular values (no normal equations are formed).
     */
    fun gramPseudoInverse(relativeTolerance: Double = DEFAULT_RANK_TOLERANCE): Matrix {
        val r = rank(relativeTolerance)
        val n = v.rows
        val c = Matrix.zeros(n, n)
        for (j in 0 until r) {
            val w = 1.0 / (singularValues[j] * singularValues[j])
            for (a in 0 until n) for (b in 0 until n) c[a, b] += w * v[a, j] * v[b, j]
        }
        return c
    }

    companion object {
        private const val MAX_SWEEPS = 100
        private const val ROTATION_THRESHOLD = 1e-15

        fun decompose(a: Matrix): Svd {
            if (a.rows < a.cols) {
                val t = decompose(a.transpose())
                return Svd(t.v, t.singularValues, t.u)
            }
            val m = a.rows
            val n = a.cols
            val w = a.copy()
            val v = Matrix.identity(n)
            for (sweep in 0 until MAX_SWEEPS) {
                var rotated = false
                for (p in 0 until n - 1) for (q in p + 1 until n) {
                    var alpha = 0.0
                    var beta = 0.0
                    var gamma = 0.0
                    for (i in 0 until m) {
                        val wp = w[i, p]; val wq = w[i, q]
                        alpha += wp * wp; beta += wq * wq; gamma += wp * wq
                    }
                    if (gamma == 0.0 || abs(gamma) <= ROTATION_THRESHOLD * sqrt(alpha * beta)) continue
                    rotated = true
                    val zeta = (beta - alpha) / (2.0 * gamma)
                    val t = (if (zeta >= 0.0) 1.0 else -1.0) / (abs(zeta) + sqrt(1.0 + zeta * zeta))
                    val c = 1.0 / sqrt(1.0 + t * t)
                    val s = c * t
                    for (i in 0 until m) {
                        val wp = w[i, p]; val wq = w[i, q]
                        w[i, p] = c * wp - s * wq; w[i, q] = s * wp + c * wq
                    }
                    for (i in 0 until n) {
                        val vp = v[i, p]; val vq = v[i, q]
                        v[i, p] = c * vp - s * vq; v[i, q] = s * vp + c * vq
                    }
                }
                if (!rotated) break
            }
            val sv = DoubleArray(n) { norm2(w.column(it)) }
            val order = (0 until n).sortedByDescending { sv[it] }
            val u = Matrix.zeros(m, n)
            val vs = Matrix.zeros(n, n)
            val ss = DoubleArray(n)
            for ((k, j) in order.withIndex()) {
                ss[k] = sv[j]
                for (i in 0 until m) u[i, k] = if (sv[j] > 0.0) w[i, j] / sv[j] else 0.0
                for (i in 0 until n) vs[i, k] = v[i, j]
            }
            return Svd(u, ss, vs)
        }
    }
}
