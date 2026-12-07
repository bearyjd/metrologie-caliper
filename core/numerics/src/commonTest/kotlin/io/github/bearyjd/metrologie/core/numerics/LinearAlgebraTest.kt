package io.github.bearyjd.metrologie.core.numerics

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

internal fun assertNear(expected: Double, actual: Double, tol: Double, msg: String = "") {
    assertTrue(abs(expected - actual) <= tol, "$msg expected $expected but was $actual (tol $tol)")
}

internal fun hilbert(n: Int): Matrix {
    val h = Matrix.zeros(n, n)
    for (i in 0 until n) for (j in 0 until n) h[i, j] = 1.0 / (i + j + 1)
    return h
}

class LinearAlgebraTest {
    @Test
    fun multiplyTransposeSolve() {
        val a = Matrix.of(doubleArrayOf(2.0, 1.0), doubleArrayOf(1.0, 3.0))
        // 2a + b = 3, a + 3b = 5  ->  det 5, a = (9-5)/5 = 0.8, b = (10-3)/5 = 1.4
        val x = a.solve(doubleArrayOf(3.0, 5.0))
        assertNear(0.8, x[0], 1e-14)
        assertNear(1.4, x[1], 1e-14)
        val inv = a.inverse() // 1/5 [[3,-1],[-1,2]]
        assertNear(0.6, inv[0, 0], 1e-14); assertNear(-0.2, inv[0, 1], 1e-14)
        assertNear(-0.2, inv[1, 0], 1e-14); assertNear(0.4, inv[1, 1], 1e-14)
        val b = Matrix.of(doubleArrayOf(1.0, 2.0, 3.0), doubleArrayOf(4.0, 5.0, 6.0))
        val bt = b.transpose()
        assertEquals(3, bt.rows)
        val p = b * bt // [[14,32],[32,77]]
        assertEquals(14.0, p[0, 0]); assertEquals(32.0, p[0, 1]); assertEquals(77.0, p[1, 1])
        val mv = b * doubleArrayOf(1.0, 0.0, -1.0)
        assertEquals(-2.0, mv[0]); assertEquals(-2.0, mv[1])
    }

    @Test
    fun solveSingularThrows() {
        val s = Matrix.of(doubleArrayOf(1.0, 2.0), doubleArrayOf(2.0, 4.0))
        assertFailsWith<IllegalStateException> { s.solve(doubleArrayOf(1.0, 1.0)) }
    }

    @Test
    fun qrRankDeficientAndNullSpace() {
        // third column = first + second, so rank 2 and null space = span{(1,1,-1)/sqrt3}
        val a = Matrix.of(
            doubleArrayOf(1.0, 0.0, 1.0), doubleArrayOf(0.0, 1.0, 1.0),
            doubleArrayOf(1.0, 1.0, 2.0), doubleArrayOf(2.0, -1.0, 1.0),
        )
        val qr = PivotedQr.decompose(a)
        assertEquals(2, qr.rank)
        val n = qr.nullSpace()
        assertEquals(1, n.cols)
        val an = a * n.column(0)
        assertTrue(norm2(an) < 1e-14, "A N != 0: ${norm2(an)}")
        assertNear(1.0, norm2(n.column(0)), 1e-14)
        val s3 = 1.0 / sqrt(3.0)
        assertNear(s3, abs(n[0, 0]), 1e-12); assertNear(s3, abs(n[1, 0]), 1e-12); assertNear(s3, abs(n[2, 0]), 1e-12)
        assertTrue(n[0, 0] * n[2, 0] < 0.0 && n[0, 0] * n[1, 0] > 0.0)
    }

    @Test
    fun qrWideMatrixAndQRoundTrip() {
        // 2x4, rank 2, null space dimension 2
        val a = Matrix.of(doubleArrayOf(1.0, 2.0, 3.0, 4.0), doubleArrayOf(0.0, 1.0, 1.0, 0.0))
        val qr = PivotedQr.decompose(a)
        assertEquals(2, qr.rank)
        val n = qr.nullSpace()
        assertEquals(2, n.cols)
        assertTrue((a * n).frobeniusNorm() < 1e-14)
        val v = doubleArrayOf(0.3, -1.7)
        val back = qr.applyQ(qr.applyQt(v))
        assertNear(v[0], back[0], 1e-15); assertNear(v[1], back[1], 1e-15)
    }

    @Test
    fun zeroAndFullRankEdgeCases() {
        assertEquals(0, PivotedQr.decompose(Matrix.zeros(3, 2)).rank)
        assertEquals(3, PivotedQr.decompose(Matrix.identity(3)).rank)
        assertEquals(1, PivotedQr.decompose(Matrix.of(doubleArrayOf(1.0, 1.0), doubleArrayOf(1.0, 1.0))).rank)
    }

    @Test
    fun equilibrationMakesRankUnitIndependent() {
        // Column 2 is in micro-units: raw columns differ by 1e-12, so the raw rank test
        // (tolerance 1e-10) wrongly says rank 1; after equilibration the true rank 2 is found.
        val a = Matrix.of(doubleArrayOf(1.0, 1e-12), doubleArrayOf(1.0, 3e-12), doubleArrayOf(1.0, 2e-12))
        assertEquals(1, PivotedQr.decompose(a).rank)
        val eq = equilibrateColumns(a)
        assertEquals(2, PivotedQr.decompose(eq.scaled).rank)
        assertNear(1.0, norm2(eq.scaled.column(0)), 1e-15)
        assertNear(1.0, norm2(eq.scaled.column(1)), 1e-15)
        assertNear(sqrt(3.0), eq.scale[0], 1e-15)
    }

    @Test
    fun svdKnownMatrix() {
        // A = [[3,0],[4,5]]: A^T A = [[25,20],[20,25]] has eigenvalues 45 and 5,
        // so singular values sqrt(45) and sqrt(5); condition number 3.
        val svd = Svd.decompose(Matrix.of(doubleArrayOf(3.0, 0.0), doubleArrayOf(4.0, 5.0)))
        assertNear(sqrt(45.0), svd.singularValues[0], 1e-14)
        assertNear(sqrt(5.0), svd.singularValues[1], 1e-14)
        assertNear(3.0, svd.conditionNumber, 1e-13)
        // reconstruction U S V^T = A
        val rec = svd.u * Matrix.diagonal(svd.singularValues) * svd.v.transpose()
        assertNear(3.0, rec[0, 0], 1e-14); assertNear(5.0, rec[1, 1], 1e-14); assertNear(0.0, rec[0, 1], 1e-14)
    }

    @Test
    fun svdWideAndRankDeficient() {
        val a = Matrix.of(doubleArrayOf(1.0, 2.0, 3.0), doubleArrayOf(2.0, 4.0, 6.0))
        val svd = Svd.decompose(a)
        // rank one: single singular value |row1| * sqrt(1 + 4) = sqrt(14)*sqrt(5)
        assertEquals(1, svd.rank())
        assertNear(sqrt(70.0), svd.singularValues[0], 1e-13)
        assertTrue(svd.singularValues[1] < 1e-13 * svd.singularValues[0])
        // minimum-norm solution of a x = (1, 2) is a^T (a a^T)^+ b = (1,2,3)/14
        val x = svd.solve(doubleArrayOf(1.0, 2.0))
        assertNear(1.0 / 14.0, x[0], 1e-14); assertNear(3.0 / 14.0, x[2], 1e-14)
    }

    @Test
    fun hilbertConditionNumbers() {
        // Published 2-norm condition numbers: H5 = 4.7661e5, H6 = 1.4951e7 (relative tol 1e-3).
        assertNear(4.7661e5, Svd.decompose(hilbert(5)).conditionNumber, 4.7661e5 * 1e-3)
        assertNear(1.4951e7, Svd.decompose(hilbert(6)).conditionNumber, 1.4951e7 * 1e-3)
    }

    @Test
    fun hilbertSolveAccuracy() {
        // Forward error is bounded by roughly cond * eps = 1.5e7 * 2.2e-16 = 3e-9 for H6; we allow 1e-7.
        val n = 6
        val h = hilbert(n)
        val xt = DoubleArray(n) { 1.0 + it }
        val x = h.solve(h * xt)
        for (i in 0 until n) assertNear(xt[i], x[i], 1e-7 * xt[i], "x[$i]")
    }

    @Test
    fun hilbertRankUnderStatedTolerance() {
        // H6 (cond 1.5e7): full rank at 1e-10. H12 (cond ~1.7e16 > 1/eps): numerically rank deficient.
        assertEquals(6, Svd.decompose(hilbert(6)).rank())
        assertEquals(6, PivotedQr.decompose(hilbert(6)).rank)
        assertTrue(Svd.decompose(hilbert(12)).rank() < 12)
        assertTrue(PivotedQr.decompose(hilbert(12)).rank < 12)
    }
}
