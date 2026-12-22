package io.github.bearyjd.metrologie.core.numerics

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Minimal seeded PRNG (xorshift64*), so property tests are reproducible on every platform. */
internal class Prng(seed: Long) {
    private var s = if (seed == 0L) 0x9E3779B97F4A7C15uL.toLong() else seed
    fun nextLong(): Long {
        s = s xor (s ushr 12); s = s xor (s shl 25); s = s xor (s ushr 27)
        return s * 0x2545F4914F6CDD1DL
    }
    /** Uniform in [0, 1). */
    fun nextDouble(): Double = (nextLong() ushr 11).toDouble() / (1L shl 53).toDouble()
    /** Uniform in [lo, hi). */
    fun uniform(lo: Double, hi: Double) = lo + (hi - lo) * nextDouble()
}

class RowAnalysisTest {
    @Test
    fun leverageOfTriangleDesign() {
        // Rows (1,0), (0,1), (1,1): A^T A = [[2,1],[1,2]], inverse = [[2,-1],[-1,2]]/3,
        // h = (2/3, 2/3, (2 - 1 - 1 + 2)/3 = 2/3), sum = 2 = rank. Any single row can go: rank drop 0.
        val a = Matrix.of(doubleArrayOf(1.0, 0.0), doubleArrayOf(0.0, 1.0), doubleArrayOf(1.0, 1.0))
        val an = analyseRows(a)
        assertEquals(2, an.rank)
        for (h in an.leverage) assertNear(2.0 / 3.0, h, 1e-13)
        assertTrue(an.rankDrop.all { it == 0 })
        assertTrue(an.criticalRows.isEmpty())
        assertNear(1.0 / 3.0, an.redundancy[0], 1e-13)
    }

    @Test
    fun criticalRowsHaveUnitLeverageAndRankDrop() {
        // identity rows are each essential; third row (1,1) duplicate would add redundancy but here absent
        val an = analyseRows(Matrix.identity(2))
        assertEquals(listOf(0, 1), an.criticalRows)
        assertNear(1.0, an.leverage[0], 1e-14)
        val r = an.standardisedResiduals(doubleArrayOf(0.3, 0.4))
        assertTrue(r.all { it.isNaN() })
    }

    @Test
    fun repeatedMeasurementLeverage() {
        // three readings of one quantity: h = 1/3 each, redundancy 2/3, no row critical.
        val a = Matrix.of(doubleArrayOf(1.0), doubleArrayOf(1.0), doubleArrayOf(1.0))
        val an = analyseRows(a)
        for (h in an.leverage) assertNear(1.0 / 3.0, h, 1e-14)
        assertTrue(an.criticalRows.isEmpty())
        // residuals (0.3, -0.3, 0) -> standardised r / sqrt(2/3); leave-one-out r / (2/3)
        val sr = an.standardisedResiduals(doubleArrayOf(0.3, -0.3, 0.0))
        assertNear(0.3 / sqrt(2.0 / 3.0), sr[0], 1e-13)
        assertNear(0.45, an.leaveOneOutResiduals(doubleArrayOf(0.3, -0.3, 0.0))[0], 1e-13)
    }

    @Test
    fun distinctTestsCountPerfectlyCorrelatedResidualsOnce() {
        fun tests(vararg rows: DoubleArray) = analyseRows(Matrix.of(*rows)).distinctTests
        val x = doubleArrayOf(1.0, 0.0)
        val y = doubleArrayOf(0.0, 1.0)
        assertEquals(0, tests(x, y)) // nothing is checked
        assertEquals(1, tests(x, y, doubleArrayOf(1.0, 1.0))) // one closure, whichever row is blamed
        assertEquals(1, tests(x, x, y)) // the pair is one test, y none
        assertEquals(2, tests(x, x, y, y)) // two independent pairs
        assertEquals(3, tests(x, x, x, y)) // three readings of x disagree in three ways
    }

    @Test
    fun sumOfLeverageEqualsRankAndMixedRows() {
        // 1 reading of x only, 2 readings of x+y: dropping the lone x-row would leave (1,1),(1,1): rank 1
        val a = Matrix.of(doubleArrayOf(1.0, 0.0), doubleArrayOf(1.0, 1.0), doubleArrayOf(1.0, 1.0))
        val an = analyseRows(a)
        assertEquals(2, an.rank)
        assertEquals(listOf(0), an.criticalRows)
        assertNear(1.0, an.leverage[0], 1e-12)
        assertNear(0.5, an.leverage[1], 1e-12)
        assertNear(2.0, an.leverage.sum(), 1e-12)
    }

    @Test
    fun propertyLeastSquaresMatchesNormalEquations() {
        // Well-conditioned random problems (entries in [-1,1], 8 rows x 3 cols, sigma in [0.5, 2]).
        // Reference: Cholesky solve of A^T W A x = A^T W y, written out independently here.
        val rng = Prng(20261207L)
        repeat(200) { trial ->
            val m = 8
            val n = 3
            val a = Matrix.zeros(m, n)
            for (i in 0 until m) for (j in 0 until n) a[i, j] = rng.uniform(-1.0, 1.0)
            val sig = DoubleArray(m) { rng.uniform(0.5, 2.0) }
            val y = DoubleArray(m) { rng.uniform(-5.0, 5.0) }
            val fit = weightedLeastSquares(a, y, sig)
            if (fit.conditionNumber > 1e3) return@repeat // keep only well-conditioned draws
            val nm = Matrix.zeros(n, n)
            val rhs = DoubleArray(n)
            for (i in 0 until m) {
                val w = 1.0 / (sig[i] * sig[i])
                for (j in 0 until n) {
                    rhs[j] += w * a[i, j] * y[i]
                    for (k in 0 until n) nm[j, k] += w * a[i, j] * a[i, k]
                }
            }
            val x = choleskySolve(nm, rhs)
            val covRef = choleskyInverse(nm)
            for (j in 0 until n) {
                assertNear(x[j], fit.estimate[j], 1e-9 * (1 + abs(x[j])), "trial $trial x[$j]")
                for (k in 0 until n) assertNear(covRef[j, k], fit.covariance[j, k], 1e-9 * (1 + abs(covRef[j, k])), "trial $trial cov")
            }
            assertEquals(m - n, fit.dof)
            // chi2 is also sum of whitened residuals squared
            assertNear(fit.whitenedResiduals.sumOf { it * it }, fit.chiSquare, 1e-12)
        }
    }

    @Test
    fun propertyQrNullSpaceOfRandomDependentColumns() {
        val rng = Prng(7L)
        repeat(50) {
            val a = Matrix.zeros(6, 4)
            for (i in 0 until 6) {
                for (j in 0 until 3) a[i, j] = rng.uniform(-1.0, 1.0)
                a[i, 3] = 0.5 * a[i, 0] - 2.0 * a[i, 2]
            }
            val qr = PivotedQr.decompose(a)
            assertEquals(3, qr.rank)
            val n = qr.nullSpace()
            assertEquals(1, n.cols)
            assertTrue(norm2(a * n.column(0)) < 1e-13)
            assertEquals(3, Svd.decompose(a).rank())
        }
    }

    private fun choleskyLower(a: Matrix): Matrix {
        val n = a.rows
        val l = Matrix.zeros(n, n)
        for (i in 0 until n) for (j in 0..i) {
            var s = a[i, j]
            for (k in 0 until j) s -= l[i, k] * l[j, k]
            l[i, j] = if (i == j) sqrt(s) else s / l[j, j]
        }
        return l
    }

    private fun choleskySolve(a: Matrix, b: DoubleArray): DoubleArray {
        val l = choleskyLower(a)
        val n = b.size
        val z = DoubleArray(n)
        for (i in 0 until n) { var s = b[i]; for (k in 0 until i) s -= l[i, k] * z[k]; z[i] = s / l[i, i] }
        val x = DoubleArray(n)
        for (i in n - 1 downTo 0) { var s = z[i]; for (k in i + 1 until n) s -= l[k, i] * x[k]; x[i] = s / l[i, i] }
        return x
    }

    private fun choleskyInverse(a: Matrix): Matrix {
        val n = a.rows
        val inv = Matrix.zeros(n, n)
        for (j in 0 until n) {
            val col = choleskySolve(a, DoubleArray(n) { if (it == j) 1.0 else 0.0 })
            for (i in 0 until n) inv[i, j] = col[i]
        }
        return inv
    }
}
