package io.github.bearyjd.metrologie.core.numerics

import kotlin.math.abs
import kotlin.math.sqrt

/** Machine epsilon of IEEE-754 binary64 (2^-52). */
const val MACHINE_EPSILON: Double = 2.220446049250313e-16

/**
 * Default relative rank tolerance used throughout this module.
 *
 * A column pivot (QR) or singular value (SVD) is counted as non-zero iff it exceeds
 * `tolerance * largest pivot (or singular value)`. The value 1e-10 is a deliberately conservative
 * choice (HYPOTHESIS, to be tuned in Experiments 9 and 10): it is about 6 orders above machine
 * epsilon so that finite-difference Jacobian noise (relative error ~1e-8..1e-10) and mixed-unit
 * data are not mistaken for rank, and still far below any physically meaningful ratio. Ranks must
 * be decided on column-equilibrated matrices (see [equilibrateColumns]); for analytic Jacobians a
 * caller may pass a smaller tolerance (a few times `max(m, n) * MACHINE_EPSILON`).
 */
const val DEFAULT_RANK_TOLERANCE: Double = 1e-10

/**
 * Dense row-major matrix of doubles. Element (i, j) is `data[i * cols + j]`.
 * Vectors are plain [DoubleArray]s. [data] is exposed for speed; callers that mutate it own the
 * consequences.
 */
class Matrix(val rows: Int, val cols: Int, val data: DoubleArray) {
    init {
        require(rows >= 0 && cols >= 0) { "negative dimension" }
        require(data.size == rows * cols) { "data size ${data.size} != $rows x $cols" }
    }

    operator fun get(i: Int, j: Int): Double = data[i * cols + j]
    operator fun set(i: Int, j: Int, value: Double) { data[i * cols + j] = value }

    fun copy(): Matrix = Matrix(rows, cols, data.copyOf())
    fun row(i: Int): DoubleArray = DoubleArray(cols) { data[i * cols + it] }
    fun column(j: Int): DoubleArray = DoubleArray(rows) { data[it * cols + j] }

    fun transpose(): Matrix {
        val t = Matrix(cols, rows, DoubleArray(data.size))
        for (i in 0 until rows) for (j in 0 until cols) t.data[j * rows + i] = data[i * cols + j]
        return t
    }

    operator fun times(o: Matrix): Matrix {
        require(cols == o.rows) { "inner dimensions differ: $cols vs ${o.rows}" }
        val r = Matrix(rows, o.cols, DoubleArray(rows * o.cols))
        for (i in 0 until rows) for (k in 0 until cols) {
            val a = data[i * cols + k]
            if (a == 0.0) continue
            for (j in 0 until o.cols) r.data[i * o.cols + j] += a * o.data[k * o.cols + j]
        }
        return r
    }

    operator fun times(v: DoubleArray): DoubleArray {
        require(cols == v.size) { "vector length ${v.size} != $cols" }
        return DoubleArray(rows) { i ->
            var s = 0.0
            for (j in 0 until cols) s += data[i * cols + j] * v[j]
            s
        }
    }

    fun frobeniusNorm(): Double {
        var s = 0.0
        for (x in data) s += x * x
        return sqrt(s)
    }

    /**
     * Solves `this * x = b` for square, numerically non-singular matrices using column-pivoted
     * Householder QR (relative tolerance [DEFAULT_RANK_TOLERANCE]).
     * @throws IllegalStateException if the matrix is numerically singular.
     */
    fun solve(b: DoubleArray): DoubleArray {
        require(rows == cols) { "solve needs a square matrix" }
        val qr = PivotedQr.decompose(this)
        check(qr.rank == cols) { "matrix is numerically singular (rank ${qr.rank} of $cols)" }
        return qr.solveBasic(b)
    }

    /** Inverse of a square, numerically non-singular matrix (see [solve]). */
    fun inverse(): Matrix {
        require(rows == cols) { "inverse needs a square matrix" }
        val qr = PivotedQr.decompose(this)
        check(qr.rank == cols) { "matrix is numerically singular (rank ${qr.rank} of $cols)" }
        val inv = zeros(rows, cols)
        for (j in 0 until cols) {
            val e = DoubleArray(rows).also { it[j] = 1.0 }
            val x = qr.solveBasic(e)
            for (i in 0 until rows) inv[i, j] = x[i]
        }
        return inv
    }

    override fun toString(): String =
        (0 until rows).joinToString(prefix = "[", postfix = "]", separator = "; ") { i ->
            (0 until cols).joinToString(" ") { j -> this[i, j].toString() }
        }

    companion object {
        fun zeros(rows: Int, cols: Int) = Matrix(rows, cols, DoubleArray(rows * cols))
        fun identity(n: Int) = zeros(n, n).also { for (i in 0 until n) it[i, i] = 1.0 }
        fun diagonal(d: DoubleArray) = zeros(d.size, d.size).also { for (i in d.indices) it[i, i] = d[i] }

        /** Builds a matrix from equal-length rows. */
        fun of(vararg rowValues: DoubleArray): Matrix {
            val n = if (rowValues.isEmpty()) 0 else rowValues[0].size
            require(rowValues.all { it.size == n }) { "ragged rows" }
            val m = zeros(rowValues.size, n)
            for (i in rowValues.indices) for (j in 0 until n) m[i, j] = rowValues[i][j]
            return m
        }
    }
}

/** Euclidean norm of a vector, scaled to avoid overflow. */
fun norm2(v: DoubleArray): Double {
    var mx = 0.0
    for (x in v) mx = maxOf(mx, abs(x))
    if (mx == 0.0 || mx.isInfinite() || mx.isNaN()) return mx
    var s = 0.0
    for (x in v) { val t = x / mx; s += t * t }
    return mx * sqrt(s)
}

/** Result of [equilibrateColumns]: `scaled = original * diag(1 / scale)`. */
class Equilibrated(val scaled: Matrix, val scale: DoubleArray)

/**
 * Column equilibration for mixed-unit problems (mm, rad, ratio ...). Divides each column by its
 * Euclidean norm (columns that are exactly zero keep scale 1) so that rank and condition
 * decisions are unit-independent. If `A x = y` then `scaled * (scale .* x) = y`; covariances map
 * back as `Sigma_x = D^-1 Sigma_scaled D^-1` with `D = diag(scale)`.
 */
fun equilibrateColumns(a: Matrix): Equilibrated {
    val scale = DoubleArray(a.cols) { j ->
        val n = norm2(a.column(j))
        if (n == 0.0 || !n.isFinite()) 1.0 else n
    }
    val s = a.copy()
    for (i in 0 until a.rows) for (j in 0 until a.cols) s[i, j] = a[i, j] / scale[j]
    return Equilibrated(s, scale)
}
