package io.github.bearyjd.metrologie.perception.fiducial

import kotlin.math.abs
import kotlin.math.sqrt

/** 3x3 homography, row-major. Plain DLT with Hartley normalisation; fine for a handful of well-spread points. */
internal object Homography {
    fun apply(h: DoubleArray, x: Double, y: Double): DoubleArray {
        val w = h[6] * x + h[7] * y + h[8]
        return doubleArrayOf((h[0] * x + h[1] * y + h[2]) / w, (h[3] * x + h[4] * y + h[5]) / w)
    }

    /** Maps (sx,sy) to (dx,dy). Returns null for degenerate input (fewer than 4 points or singular system). */
    fun fit(sx: DoubleArray, sy: DoubleArray, dx: DoubleArray, dy: DoubleArray): DoubleArray? {
        val n = sx.size
        if (n < 4) return null
        val (ss, scx, scy) = norm(sx, sy)
        val (ds, dcx, dcy) = norm(dx, dy)
        val a = Array(8) { DoubleArray(9) } // augmented normal equations
        fun add(row: DoubleArray, rhs: Double) {
            for (i in 0 until 8) { for (j in 0 until 8) a[i][j] += row[i] * row[j]; a[i][8] += row[i] * rhs }
        }
        for (k in 0 until n) {
            val x = (sx[k] - scx) * ss; val y = (sy[k] - scy) * ss
            val u = (dx[k] - dcx) * ds; val v = (dy[k] - dcy) * ds
            add(doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y), u)
            add(doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y), v)
        }
        val sol = gauss(a) ?: return null
        val hn = doubleArrayOf(sol[0], sol[1], sol[2], sol[3], sol[4], sol[5], sol[6], sol[7], 1.0)
        // H = Td^-1 * Hn * Ts
        val ts = doubleArrayOf(ss, 0.0, -ss * scx, 0.0, ss, -ss * scy, 0.0, 0.0, 1.0)
        val tdInv = doubleArrayOf(1 / ds, 0.0, dcx, 0.0, 1 / ds, dcy, 0.0, 0.0, 1.0)
        val h = mul(tdInv, mul(hn, ts))
        if (h[8] == 0.0 || !h.all { it.isFinite() }) return null
        return DoubleArray(9) { h[it] / h[8] }
    }

    fun mul(a: DoubleArray, b: DoubleArray): DoubleArray = DoubleArray(9) { idx ->
        val r = idx / 3; val c = idx % 3
        a[r * 3] * b[c] + a[r * 3 + 1] * b[3 + c] + a[r * 3 + 2] * b[6 + c]
    }

    private fun norm(x: DoubleArray, y: DoubleArray): Triple<Double, Double, Double> {
        val cx = x.average(); val cy = y.average()
        var d = 0.0
        for (i in x.indices) d += sqrt((x[i] - cx) * (x[i] - cx) + (y[i] - cy) * (y[i] - cy))
        d /= x.size
        return Triple(if (d > 1e-12) sqrt(2.0) / d else 1.0, cx, cy)
    }

    private fun gauss(a: Array<DoubleArray>): DoubleArray? {
        val n = a.size
        for (c in 0 until n) {
            var p = c
            for (r in c + 1 until n) if (abs(a[r][c]) > abs(a[p][c])) p = r
            if (abs(a[p][c]) < 1e-12) return null
            val t = a[c]; a[c] = a[p]; a[p] = t
            for (r in c + 1 until n) {
                val f = a[r][c] / a[c][c]
                for (k in c until n + 1) a[r][k] -= f * a[c][k]
            }
        }
        val x = DoubleArray(n)
        for (r in n - 1 downTo 0) {
            var s = a[r][n]
            for (k in r + 1 until n) s -= a[r][k] * x[k]
            x[r] = s / a[r][r]
        }
        return x
    }
}
