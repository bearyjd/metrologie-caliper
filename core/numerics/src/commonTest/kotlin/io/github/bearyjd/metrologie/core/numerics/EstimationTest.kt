package io.github.bearyjd.metrologie.core.numerics

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Hand-derived cases and the worked examples of docs/MEASUREMENT_FUSION.md (sections 3.2, 3.x scale). */
class EstimationTest {

    @Test
    fun lineFitExact() {
        // y = 1 + 2 t at t = 0..3; A = [1 t]. A^T A = [[4,6],[6,14]], det 20,
        // inverse = [[14,-6],[-6,4]]/20, so var(a) = 0.7, var(b) = 0.2, cov = -0.3 (unit sigma).
        val a = Matrix.of(*Array(4) { doubleArrayOf(1.0, it.toDouble()) })
        val r = leastSquares(a, DoubleArray(4) { 1.0 + 2.0 * it })
        assertNear(1.0, r.estimate[0], 1e-13); assertNear(2.0, r.estimate[1], 1e-13)
        assertNear(0.7, r.covariance[0, 0], 1e-13)
        assertNear(0.2, r.covariance[1, 1], 1e-13)
        assertNear(-0.3, r.covariance[0, 1], 1e-13)
        assertNear(0.0, r.chiSquare, 1e-24)
        assertEquals(2, r.dof)
    }

    @Test
    fun lineFitNoisy() {
        // y = (0,1,1,3): A^T y = (5, 12); normal solution a = (14*5 - 6*12)/20 = -0.1, b = (4*12 - 6*5)/20 = 0.9.
        // Fit = (-0.1, 0.8, 1.7, 2.6); residuals (0.1, 0.2, -0.7, 0.4); chi2 = 0.01+0.04+0.49+0.16 = 0.70.
        val a = Matrix.of(*Array(4) { doubleArrayOf(1.0, it.toDouble()) })
        val r = leastSquares(a, doubleArrayOf(0.0, 1.0, 1.0, 3.0))
        assertNear(-0.1, r.estimate[0], 1e-13); assertNear(0.9, r.estimate[1], 1e-13)
        assertNear(0.70, r.chiSquare, 1e-13)
        assertEquals(2, r.dof)
        assertNear(0.1, r.residuals[0], 1e-13); assertNear(-0.7, r.residuals[2], 1e-13)
    }

    @Test
    fun fusionHoleDiameter() {
        // MEASUREMENT_FUSION 3.2: prior 8.30 +- 0.20, caliper 8.02 +- 0.02; A = [1;1].
        // mean = (8.30*25 + 8.02*2500)/2525 = 8.02277, sigma = 1/sqrt(2525) = 0.019901,
        // chi2 = 0.28^2/(0.2^2 + 0.02^2) = 0.0784/0.0404 = 1.9406 (doc: z = 1.39, chi2 = 1.94 < 3.84).
        val a = Matrix.of(doubleArrayOf(1.0), doubleArrayOf(1.0))
        val r = weightedLeastSquares(a, doubleArrayOf(8.30, 8.02), doubleArrayOf(0.20, 0.02))
        assertNear(8.02277, r.estimate[0], 1e-5)
        assertNear(0.019901, r.standardErrors()[0], 1e-6)
        assertNear(1.9406, r.chiSquare, 1e-4)
        assertEquals(1, r.dof)
        assertTrue(r.pValue > 0.05) // consistent: no flag
        // over-confident vision, sigma_v = 0.05: z = 0.28/sqrt(0.05^2 + 0.02^2) = 5.2 -> inconsistent
        val bad = weightedLeastSquares(a, doubleArrayOf(8.30, 8.02), doubleArrayOf(0.05, 0.02))
        assertNear(5.2, sqrt(bad.chiSquare), 0.01)
        assertTrue(bad.pValue < 1e-6)
    }

    @Test
    fun fusionHoleDiameterNonlinearSolverAgrees() {
        val f = object : ResidualFunction {
            override val parameterCount = 1
            override val residualCount = 2
            override fun residuals(x: DoubleArray) = doubleArrayOf((x[0] - 8.30) / 0.20, (x[0] - 8.02) / 0.02)
        }
        for (m in NonlinearMethod.entries) {
            val r = solveNonlinearLeastSquares(f, doubleArrayOf(7.0), NonlinearOptions(method = m))
            assertTrue(r.converged, "$m: ${r.status}")
            assertNear(8.02277, r.estimate[0], 1e-5)
            assertNear(0.019901, sqrt(r.covariance[0, 0]), 1e-6) // finite-difference Jacobian
            assertNear(1.9406, r.chiSquare, 1e-4)
            assertEquals(1, r.dof)
        }
    }

    @Test
    fun fusionThreeFeatureScale() {
        // Per-feature ratios s_i = m_i/l_i with sigma_si = s_i sqrt((sm/m)^2 + (sl/l)^2):
        //   hole 0.96627 +- 0.023408, width 0.97848 +- 0.008405, length 0.97917 +- 0.007861.
        // Inverse-variance mean (hand-computed) 0.97813, sigma 1/sqrt(sum w) = 0.005576 (doc 0.9782, 0.0056),
        // Cochran Q = chi2 = 0.276 (doc rounds to 0.28) with n-1 = 2 dof; p = exp(-Q/2) = 0.871.
        data class F(val l: Double, val sl: Double, val m: Double, val sm: Double)
        val fs = listOf(F(8.30, 0.20, 8.02, 0.02), F(40.90, 0.35, 40.02, 0.03), F(62.40, 0.50, 61.10, 0.03))
        val s = DoubleArray(3) { fs[it].m / fs[it].l }
        val sig = DoubleArray(3) { s[it] * sqrt((fs[it].sm / fs[it].m).let { q -> q * q } + (fs[it].sl / fs[it].l).let { q -> q * q }) }
        val a = Matrix.of(doubleArrayOf(1.0), doubleArrayOf(1.0), doubleArrayOf(1.0))
        val r = weightedLeastSquares(a, s, sig)
        assertNear(0.9782, r.estimate[0], 5e-4)
        assertNear(0.0056, r.standardErrors()[0], 1e-4)
        assertNear(0.28, r.chiSquare, 0.01)
        assertEquals(2, r.dof)
        assertNear(exp(-r.chiSquare / 2), r.pValue, 1e-12)
        assertTrue(r.chiSquare < chiSquareCriticalValue(0.95, 2)) // homogeneous: 0.28 < 5.99
    }

    @Test
    fun mixedUnitScalingKeepsEstimate() {
        // Second column is in units 1e6 times larger: A = [1, 1e6 t], y = 2 + 3 t = 2 + 3e-6 * (1e6 t).
        // Equilibration must recover (2, 3e-6) and full rank.
        val ts = doubleArrayOf(0.0, 1.0, 2.0, 3.0, 4.0)
        val a = Matrix.of(*Array(5) { doubleArrayOf(1.0, 1e6 * ts[it]) })
        val r = leastSquares(a, DoubleArray(5) { 2.0 + 3.0 * ts[it] })
        assertNear(2.0, r.estimate[0], 1e-10)
        assertNear(3.0e-6, r.estimate[1], 1e-16)
        assertEquals(2, r.rank)
    }

    @Test
    fun rankDeficientLeastSquaresIsMinimumNorm() {
        // columns (1,1) and (1,1): rank 1; y = (2,2) -> minimum-norm solution x = (1,1).
        val a = Matrix.of(doubleArrayOf(1.0, 1.0), doubleArrayOf(1.0, 1.0))
        val r = leastSquares(a, doubleArrayOf(2.0, 2.0))
        assertEquals(1, r.rank)
        assertTrue(!r.isFullRank)
        assertNear(1.0, r.estimate[0], 1e-13); assertNear(1.0, r.estimate[1], 1e-13)
        assertNear(0.0, r.chiSquare, 1e-24)
        assertEquals(1, r.dof)
    }

    @Test
    fun mahalanobisAndStandardisedDeviations() {
        // Sigma = diag(4,1), d = (2,1): d^2 = 4/4 + 1/1 = 2, dof 2, p = exp(-1) = 0.3679.
        val s = Matrix.diagonal(doubleArrayOf(4.0, 1.0))
        val m = mahalanobis(doubleArrayOf(2.0, 1.0), s)
        assertNear(2.0, m.distanceSquared, 1e-13)
        assertEquals(2, m.dof)
        assertNear(exp(-1.0), m.pValue, 1e-12)
        val z = standardisedDeviations(doubleArrayOf(2.0, 1.0), s)
        assertNear(1.0, z[0], 1e-15); assertNear(1.0, z[1], 1e-15)
        // singular covariance diag(4,0): only the first direction counts
        val p = mahalanobis(doubleArrayOf(2.0, 5.0), Matrix.diagonal(doubleArrayOf(4.0, 0.0)))
        assertEquals(1, p.dof); assertNear(1.0, p.distanceSquared, 1e-13)
    }

    @Test
    fun nonlinearExponentialRecovery() {
        // Noise-free data y = 2 exp(0.5 t), t = 0..4: the global minimum is exactly (2, 0.5) with chi2 = 0.
        val ts = doubleArrayOf(0.0, 1.0, 2.0, 3.0, 4.0)
        val f = object : ResidualFunction {
            override val parameterCount = 2
            override val residualCount = 5
            override fun residuals(x: DoubleArray) = DoubleArray(5) { x[0] * exp(x[1] * ts[it]) - 2.0 * exp(0.5 * ts[it]) }
            override fun jacobian(x: DoubleArray) = Matrix.of(*Array(5) { doubleArrayOf(exp(x[1] * ts[it]), x[0] * ts[it] * exp(x[1] * ts[it])) })
        }
        for (m in NonlinearMethod.entries) {
            val r = solveNonlinearLeastSquares(f, doubleArrayOf(1.0, 0.3), NonlinearOptions(method = m))
            assertTrue(r.converged, "$m ${r.status}")
            assertNear(2.0, r.estimate[0], 1e-6, "$m a"); assertNear(0.5, r.estimate[1], 1e-6, "$m b")
            assertTrue(r.chiSquare < 1e-12)
            assertEquals(3, r.dof)
        }
    }

    @Test
    fun nonlinearRosenbrock() {
        // r = (10 (y - x^2), 1 - x): zero residual at (1, 1).
        val f = object : ResidualFunction {
            override val parameterCount = 2
            override val residualCount = 2
            override fun residuals(x: DoubleArray) = doubleArrayOf(10.0 * (x[1] - x[0] * x[0]), 1.0 - x[0])
        }
        val r = solveNonlinearLeastSquares(f, doubleArrayOf(-1.2, 1.0))
        assertTrue(r.converged, "${r.status}")
        assertNear(1.0, r.estimate[0], 1e-6); assertNear(1.0, r.estimate[1], 1e-6)
    }

    @Test
    fun nonlinearReportsNoProgressOrMaxIterations() {
        val f = object : ResidualFunction {
            override val parameterCount = 1
            override val residualCount = 1
            override fun residuals(x: DoubleArray) = doubleArrayOf(x[0] - 1.0)
        }
        val r = solveNonlinearLeastSquares(f, doubleArrayOf(5.0), NonlinearOptions(maxIterations = 0))
        assertEquals(ConvergenceStatus.MAX_ITERATIONS, r.status)
        assertEquals(5.0, r.estimate[0])
    }

    @Test
    fun nonlinearDistanceCovariance() {
        // Distance from origin to (x, y) measured as d = sqrt(x^2+y^2) from 3 anchors cannot be hand-solved
        // in general; instead check first-order covariance on a case with known J: r = (x^2 - 4)/0.1 at x = 2:
        // J = 2x/0.1 = 40, covariance = 1/40^2 = 6.25e-4 (sigma_x = 0.025).
        val f = object : ResidualFunction {
            override val parameterCount = 1
            override val residualCount = 1
            override fun residuals(x: DoubleArray) = doubleArrayOf((x[0] * x[0] - 4.0) / 0.1)
        }
        val r = solveNonlinearLeastSquares(f, doubleArrayOf(1.5))
        assertNear(2.0, r.estimate[0], 1e-7)
        assertNear(6.25e-4, r.covariance[0, 0], 1e-8)
        assertEquals(0, r.dof)
        assertTrue(r.pValue.isNaN())
    }

    @Test
    fun chiSquareSurvivalKnownValues() {
        // dof 2: S(x) = exp(-x/2) exactly. dof 1: S(x) = erfc(sqrt(x/2)); S(3.841459) = 0.05.
        assertNear(exp(-0.14), chiSquareSurvival(0.28, 2), 1e-14)
        assertNear(exp(-2.5), chiSquareSurvival(5.0, 2), 1e-14)
        assertNear(0.05, chiSquareSurvival(3.841458820694124, 1), 1e-9)
        assertNear(0.05, chiSquareSurvival(5.991464547107979, 2), 1e-9)
        // dof 4: S(x) = exp(-x/2) (1 + x/2); x = 8 -> 5 exp(-4) = 0.0915782
        assertNear(5.0 * exp(-4.0), chiSquareSurvival(8.0, 4), 1e-13)
        // dof 3, x = 7.814728 -> 0.05; dof 10, x = 18.307038 -> 0.05 (standard table values)
        assertNear(0.05, chiSquareSurvival(7.814727903251179, 3), 1e-8)
        assertNear(0.05, chiSquareSurvival(18.307038053275146, 10), 1e-8)
        assertEquals(1.0, chiSquareSurvival(0.0, 3))
        // consistency of the two tails and large arguments
        assertNear(1.0, regularizedGammaP(2.5, 3.0) + regularizedGammaQ(2.5, 3.0), 1e-14)
        assertTrue(chiSquareSurvival(200.0, 5) < 1e-30)
        assertNear(0.5, chiSquareSurvival(99.3341, 100), 1e-4) // median of chi2(100) ~ 99.334
    }

    @Test
    fun lnGammaAndCriticalValues() {
        assertNear(0.5723649429247001, lnGamma(0.5), 1e-14) // ln sqrt(pi)
        assertNear(kotlin.math.ln(24.0), lnGamma(5.0), 1e-13)
        assertNear(0.0, lnGamma(1.0), 1e-14)
        assertNear(3.841458820694124, chiSquareCriticalValue(0.95, 1), 1e-6)
        assertNear(5.991464547107979, chiSquareCriticalValue(0.95, 2), 1e-6)
        assertTrue(abs(chiSquareCriticalValue(0.99, 1) - 6.634896601021213) < 1e-5)
    }
}
