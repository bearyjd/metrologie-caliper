package io.github.bearyjd.metrologie.perception.shape

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * One smooth curve through tapped points, and how far the points lie from it. Used by [BoxFit] to ask whether a set of taps that can
 * be read as a straight side between two roundings is explained as well by a single curve with no straight part in it. Least squares
 * on the algebraic form (linear, no iteration); the distances are then taken from the fitted curve. Pixels only.
 */
internal object CurveFit {
    /**
     * Largest distance, in pixels, of [points] from the circle fitted to them. Null with fewer than four points (three always lie on
     * a circle, which says nothing) or when the points are on one line.
     */
    fun circleMisfitPx(points: List<TapPoint>): Double? {
        if (points.size < 4) return null
        val (cx, cy, s) = frame(points) ?: return null
        // x^2 + y^2 = a x + b y + c, in coordinates centred on the points and scaled to about one.
        val m = Array(3) { DoubleArray(4) }
        for (p in points) {
            val x = (p.x - cx) / s; val y = (p.y - cy) / s
            accumulate(m, doubleArrayOf(x, y, 1.0), x * x + y * y)
        }
        val q = solve(m) ?: return null
        val ox = q[0] / 2; val oy = q[1] / 2
        val r2 = q[2] + ox * ox + oy * oy
        if (!(r2 > 0)) return null
        val r = sqrt(r2)
        return points.maxOf { abs(sqrt(((it.x - cx) / s - ox).let { d -> d * d } + ((it.y - cy) / s - oy).let { d -> d * d }) - r) } * s
    }

    /**
     * Largest distance, in pixels, of [points] from the ellipse fitted to them (first-order distance: the value of the fitted
     * equation over the length of its gradient). Null with fewer than [MIN_ELLIPSE_POINTS] points, or when the best conic through
     * them is not an ellipse.
     */
    fun ellipseMisfitPx(points: List<TapPoint>): Double? {
        if (points.size < MIN_ELLIPSE_POINTS) return null
        val (cx, cy, s) = frame(points) ?: return null
        // a x^2 + b x y + c y^2 + d x + e y = 1. The origin is the mean of the points, which lies inside a closed convex outline and
        // so not on the curve.
        val m = Array(5) { DoubleArray(6) }
        val xy = points.map { doubleArrayOf((it.x - cx) / s, (it.y - cy) / s) }
        for ((x, y) in xy.map { it[0] to it[1] }) accumulate(m, doubleArrayOf(x * x, x * y, y * y, x, y), 1.0)
        val q = solve(m) ?: return null
        if (q[1] * q[1] - 4 * q[0] * q[2] >= 0) return null
        return xy.maxOf { (x, y) ->
            val f = q[0] * x * x + q[1] * x * y + q[2] * y * y + q[3] * x + q[4] * y - 1.0
            val gx = 2 * q[0] * x + q[1] * y + q[3]; val gy = q[1] * x + 2 * q[2] * y + q[4]
            val g = sqrt(gx * gx + gy * gy)
            if (g > 0) abs(f) / g else Double.MAX_VALUE
        } * s
    }

    /**
     * An ellipse has five free numbers, so five points always lie on one and a few more nearly do. Eight leaves three to spare,
     * and is fewer than any outline whose four corners are each tapped as a rounding (twelve).
     */
    const val MIN_ELLIPSE_POINTS: Int = 8

    /** Mean of the points and their root mean square distance from it; null when they are all on one spot. */
    private fun frame(points: List<TapPoint>): Triple<Double, Double, Double>? {
        val cx = points.sumOf { it.x } / points.size; val cy = points.sumOf { it.y } / points.size
        val s = sqrt(points.sumOf { (it.x - cx) * (it.x - cx) + (it.y - cy) * (it.y - cy) } / points.size)
        return if (s > 0 && s.isFinite()) Triple(cx, cy, s) else null
    }

    /** Adds one row of a least-squares problem ([row] . q = [value]) to the normal equations [m] (last column: right-hand side). */
    private fun accumulate(m: Array<DoubleArray>, row: DoubleArray, value: Double) {
        for (i in row.indices) { for (j in row.indices) m[i][j] += row[i] * row[j]; m[i][row.size] += row[i] * value }
    }

    /** Gaussian elimination with partial pivoting on an n by n + 1 system; null when it has no single solution. */
    private fun solve(m: Array<DoubleArray>): DoubleArray? {
        val n = m.size
        for (col in 0 until n) {
            val pivot = (col until n).maxByOrNull { abs(m[it][col]) }!!
            if (abs(m[pivot][col]) < 1e-12) return null
            val t = m[col]; m[col] = m[pivot]; m[pivot] = t
            for (row in 0 until n) if (row != col) {
                val f = m[row][col] / m[col][col]
                if (f != 0.0) for (k in col..n) m[row][k] -= f * m[col][k]
            }
        }
        return DoubleArray(n) { m[it][n] / m[it][it] }
    }
}
