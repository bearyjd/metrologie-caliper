package io.github.bearyjd.metrologie.perception.shape

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The phone straightened and scaled (docs/PHOTO_SKETCH_PLAN.md). [gray] shows the phone upright: long side horizontal, centred.
 * [pxPerMm] comes only from the caliper's confirmed L and W, never from a prior. Positions in millimetres are ESTIMATED from
 * pixels: origin at the phone's centre, x along the length, y along the width (down in the picture).
 */
public class PhoneFrame(
    public val gray: ByteArray,
    public val width: Int,
    public val height: Int,
    public val pxPerMm: Double,
    /** Percent difference between the length scale and the width scale; large means the photo was not taken straight above. */
    public val skewPercent: Double,
    public val lengthMm: Double,
    public val widthMm: Double,
) {
    public fun xMm(px: Double): Double = (px - width / 2.0) / pxPerMm
    public fun yMm(py: Double): Double = (py - height / 2.0) / pxPerMm
    public fun xPx(mm: Double): Double = width / 2.0 + mm * pxPerMm
    public fun yPx(mm: Double): Double = height / 2.0 + mm * pxPerMm

    public companion object {
        /** Scales differing by more than this are refused (HYPOTHESIS: 3 %); ask for a retake straight above the phone. */
        public const val MAX_SKEW_PERCENT: Double = 3.0

        /**
         * ASSUMED cap on the straightened picture made from four corners, in pixels (one byte each): 16 million, the size of a
         * 4000 x 4000 photo. A straightened view of part of a photo needs no more pixels than the photo has, and a larger request
         * (a mistyped resolution or size) would otherwise fail on memory or overflow the array size. Not a measured limit.
         */
        public const val MAX_OUTPUT_PIXELS: Int = 16_000_000

        /**
         * Rotates the photo so the phone is upright and sets the scale from [lengthMm] x [widthMm]. Null when the readings are not
         * positive, the phone is cut off by the picture border, or the two scales disagree by more than [MAX_SKEW_PERCENT].
         */
        public fun build(gray: ByteArray, w: Int, h: Int, fit: PhoneOutlineFit, lengthMm: Double, widthMm: Double): PhoneFrame? {
            if (!(lengthMm > 0 && widthMm > 0 && lengthMm.isFinite() && widthMm.isFinite()) || fit.touchesBorder) return null
            val long = maxOf(lengthMm, widthMm); val short = minOf(lengthMm, widthMm)
            val sx = fit.longPx / long; val sy = fit.shortPx / short
            val skew = abs(sx - sy) / ((sx + sy) / 2) * 100
            if (skew > MAX_SKEW_PERCENT) return null
            val pad = 0.15 * fit.shortPx
            val ow = ceil(fit.longPx + 2 * pad).toInt(); val oh = ceil(fit.shortPx + 2 * pad).toInt()
            val c = cos(fit.angleRad); val s = sin(fit.angleRad)
            val out = ByteArray(ow * oh)
            for (y in 0 until oh) for (x in 0 until ow) {
                val u = x - ow / 2.0; val v = y - oh / 2.0
                val sxp = fit.centreX + u * c - v * s
                val syp = fit.centreY + u * s + v * c
                out[y * ow + x] = sample(gray, w, h, sxp, syp)
            }
            return PhoneFrame(out, ow, oh, sqrt(sx * sy), skew, long, short)
        }

        /**
         * Straightens the photo from four corner taps (the user's own outline of the phone) and the caliper's [lengthMm] x [widthMm].
         * [corners] are picture pixels in the order tapped, going around the phone from any corner in either direction. A homography
         * absorbs tilt and perspective for the phone's top face. Null when the four points are not a convex quadrilateral or the
         * readings are not positive, or [pxPerMm] is not a finite number above zero, or the straightened picture would have more
         * than [MAX_OUTPUT_PIXELS] pixels. [pxPerMm] is the output resolution, not a measurement.
         */
        public fun fromCorners(gray: ByteArray, w: Int, h: Int, corners: List<Pair<Double, Double>>, lengthMm: Double, widthMm: Double, pxPerMm: Double = 4.0): PhoneFrame? {
            require(gray.size == w * h)
            if (corners.size != 4 || !(lengthMm > 0 && widthMm > 0 && lengthMm.isFinite() && widthMm.isFinite())) return null
            var q = corners
            fun cross(a: Pair<Double, Double>, b: Pair<Double, Double>, c: Pair<Double, Double>) = (b.first - a.first) * (c.second - b.second) - (b.second - a.second) * (c.first - b.first)
            val signs = (0 until 4).map { cross(q[it], q[(it + 1) % 4], q[(it + 2) % 4]) }
            if (!(signs.all { it > 0 } || signs.all { it < 0 })) return null
            if (signs[0] < 0) q = listOf(q[0], q[3], q[2], q[1]) // make the order clockwise on screen (y down) so the view is not mirrored
            fun d(a: Pair<Double, Double>, b: Pair<Double, Double>) = sqrt((a.first - b.first) * (a.first - b.first) + (a.second - b.second) * (a.second - b.second))
            if (d(q[0], q[1]) < d(q[1], q[2])) q = listOf(q[1], q[2], q[3], q[0]) // first edge is a long edge
            return straightenOrdered(gray, w, h, q, maxOf(lengthMm, widthMm), minOf(lengthMm, widthMm), pxPerMm)
        }

        /**
         * The resampling half of [fromCorners]: [q] is already clockwise on screen and its first edge q[0] to q[1] is the one that
         * carries [long]; the next edge carries [short]. No ordering and no check of the corners happens here (BoxFromTaps does both
         * before it calls). Null, and nothing allocated, when [pxPerMm] is not a finite number above zero or the output would have
         * no pixels or more than [MAX_OUTPUT_PIXELS].
         */
        internal fun straightenOrdered(gray: ByteArray, w: Int, h: Int, q: List<Pair<Double, Double>>, long: Double, short: Double, pxPerMm: Double): PhoneFrame? {
            val pad = 8.0
            if (!(pxPerMm > 0 && pxPerMm.isFinite())) return null
            val wide = ceil((long + 2 * pad) * pxPerMm); val high = ceil((short + 2 * pad) * pxPerMm)
            if (!(wide >= 1 && high >= 1 && wide * high <= MAX_OUTPUT_PIXELS)) return null // also false for NaN and infinity
            val ow = wide.toInt(); val oh = high.toInt()
            // Output (phone-frame pixels) -> source picture: solve the 8 unknowns of H from the four corner pairs.
            val ox = doubleArrayOf(ow / 2.0 - long / 2 * pxPerMm, ow / 2.0 + long / 2 * pxPerMm, ow / 2.0 + long / 2 * pxPerMm, ow / 2.0 - long / 2 * pxPerMm)
            val oy = doubleArrayOf(oh / 2.0 - short / 2 * pxPerMm, oh / 2.0 - short / 2 * pxPerMm, oh / 2.0 + short / 2 * pxPerMm, oh / 2.0 + short / 2 * pxPerMm)
            val hm = solveHomography(ox, oy, DoubleArray(4) { q[it].first }, DoubleArray(4) { q[it].second }) ?: return null
            val out = ByteArray(ow * oh)
            for (y in 0 until oh) for (x in 0 until ow) {
                val den = hm[6] * x + hm[7] * y + 1.0
                val sx = (hm[0] * x + hm[1] * y + hm[2]) / den
                val sy = (hm[3] * x + hm[4] * y + hm[5]) / den
                out[y * ow + x] = sample(gray, w, h, sx, sy)
            }
            return PhoneFrame(out, ow, oh, pxPerMm, 0.0, long, short)
        }

        /** Direct linear solve of the 8-parameter homography mapping (x, y) -> (u, v) for four point pairs; null if singular. */
        internal fun solveHomography(x: DoubleArray, y: DoubleArray, u: DoubleArray, v: DoubleArray): DoubleArray? {
            val a = Array(8) { DoubleArray(9) }
            for (i in 0 until 4) {
                a[2 * i] = doubleArrayOf(x[i], y[i], 1.0, 0.0, 0.0, 0.0, -u[i] * x[i], -u[i] * y[i], u[i])
                a[2 * i + 1] = doubleArrayOf(0.0, 0.0, 0.0, x[i], y[i], 1.0, -v[i] * x[i], -v[i] * y[i], v[i])
            }
            for (c in 0 until 8) {
                var p = c
                for (r in c + 1 until 8) if (abs(a[r][c]) > abs(a[p][c])) p = r
                if (abs(a[p][c]) < 1e-12) return null
                val t = a[c]; a[c] = a[p]; a[p] = t
                for (r in 0 until 8) if (r != c) { val f = a[r][c] / a[c][c]; for (k in c until 9) a[r][k] -= f * a[c][k] }
            }
            return DoubleArray(8) { a[it][8] / a[it][it] }
        }

        private fun sample(g: ByteArray, w: Int, h: Int, xIn: Double, yIn: Double): Byte {
            val x = xIn.coerceIn(0.0, w - 1.0); val y = yIn.coerceIn(0.0, h - 1.0) // outside the picture: repeat the edge pixel
            val x0 = floor(x).toInt(); val y0 = floor(y).toInt(); val x1 = minOf(x0 + 1, w - 1); val y1 = minOf(y0 + 1, h - 1)
            val fx = x - x0; val fy = y - y0
            fun p(xx: Int, yy: Int) = (g[yy * w + xx].toInt() and 0xFF).toDouble()
            val top = p(x0, y0) * (1 - fx) + p(x1, y0) * fx; val bot = p(x0, y1) * (1 - fx) + p(x1, y1) * fx
            return (top * (1 - fy) + bot * fy + 0.5).toInt().coerceIn(0, 255).toByte()
        }
    }
}

/** Pulls a dragged rectangle's sides onto the strongest nearby edge. A side with no clear edge stays where the user put it. */
public object EdgeSnap {
    public data class Rect(val x0: Double, val y0: Double, val x1: Double, val y1: Double)

    /** [radiusPx] is how far a side may move (default 6). Sides are snapped independently; edge strength is the mean gradient along the side. */
    public fun snap(gray: ByteArray, w: Int, h: Int, r: Rect, radiusPx: Int = 6, minMeanGradient: Double = 12.0): Rect {
        require(gray.size == w * h)
        fun g(x: Int, y: Int) = (gray[y.coerceIn(0, h - 1) * w + x.coerceIn(0, w - 1)].toInt() and 0xFF)
        val xa = minOf(r.x0, r.x1).toInt(); val xb = maxOf(r.x0, r.x1).toInt(); val ya = minOf(r.y0, r.y1).toInt(); val yb = maxOf(r.y0, r.y1).toInt()
        // Vertical side at column x: mean |g(x+1) - g(x-1)| over the side's span.
        fun vertical(x: Int): Double { var sum = 0.0; var n = 0; for (y in ya..yb) { sum += abs(g(x + 1, y) - g(x - 1, y)); n++ }; return if (n == 0) 0.0 else sum / n }
        fun horizontal(y: Int): Double { var sum = 0.0; var n = 0; for (x in xa..xb) { sum += abs(g(x, y + 1) - g(x, y - 1)); n++ }; return if (n == 0) 0.0 else sum / n }
        fun best(at: Int, score: (Int) -> Double): Double {
            var bestPos = at; var bestScore = minMeanGradient
            for (d in -radiusPx..radiusPx) { val p = at + d; val sc = score(p); if (sc > bestScore + 1e-9 || (sc > bestScore - 1e-9 && sc > minMeanGradient && abs(d) < abs(bestPos - at))) { bestScore = sc; bestPos = p } }
            return bestPos.toDouble()
        }
        val nx0 = if (r.x0 <= r.x1) best(r.x0.toInt(), ::vertical) else best(r.x0.toInt(), ::vertical)
        val nx1 = best(r.x1.toInt(), ::vertical)
        val ny0 = best(r.y0.toInt(), ::horizontal)
        val ny1 = best(r.y1.toInt(), ::horizontal)
        return Rect(nx0, ny0, nx1, ny1)
    }
}
