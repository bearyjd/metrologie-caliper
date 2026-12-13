package io.github.bearyjd.metrologie.perception.shape

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Silhouette of a phone lying flat, seen from above (docs/PHOTO_SKETCH_PLAN.md). Shape only: the scale comes from the
 * caliper's L and W, never from the picture. Every number is ESTIMATED from pixels; none is a measurement. The accuracy
 * of the corner radius is a HYPOTHESIS until the photo-sketch experiment has run.
 *
 * Axes: u runs along the long side, v along the short side; both in picture pixels, origin at (centreX, centreY).
 */
public data class PhoneOutlineFit(
    val centreX: Double,
    val centreY: Double,
    /** Angle of the long side from the picture's x axis, radians, in (-pi/2, pi/2]. */
    val angleRad: Double,
    val longPx: Double,
    val shortPx: Double,
    val areaPx: Int,
    /** Corner radius in pixels, from the corner-gap estimator (the area estimator is biased high on rotated phones in synthetic tests). */
    val cornerRadiusPx: Double,
    /** False when the area-deficit and diagonal-gap estimates disagree by more than 40 %: show the radius as unsure. */
    val radiusEstimatesAgree: Boolean,
    /** The two radius estimators on their own (area deficit, corner gap), for diagnosis. */
    val radiusFromAreaPx: Double = 0.0,
    val radiusFromGapPx: Double = 0.0,
    val touchesBorder: Boolean,
)

public object PhoneOutline {
    private const val MIN_FRACTION = 0.03
    private const val MAX_FRACTION = 0.85

    /** Null when no clear single dark-or-light object is found, or it fills or vanishes in the picture. */
    public fun fit(gray: ByteArray, width: Int, height: Int): PhoneOutlineFit? {
        require(width > 0 && height > 0 && gray.size == width * height) { "gray must be width*height" }
        val mask = ShapeProposer.segment(gray, width, height) ?: return null
        val part = ShapeProposer.largestComponent(mask, width, height)
        val total = width.toDouble() * height
        if (part.area < MIN_FRACTION * total || part.area > MAX_FRACTION * total) return null
        val n = part.area.toDouble()
        var mx = 0.0; var my = 0.0
        for (p in part.pixels) { mx += p % width; my += p / width }
        mx /= n; my /= n

        fun extent(deg: Double): DoubleArray {
            val t = deg * PI / 180; val c = cos(t); val s = sin(t)
            var u0 = Double.MAX_VALUE; var u1 = -Double.MAX_VALUE; var v0 = Double.MAX_VALUE; var v1 = -Double.MAX_VALUE
            for (p in part.pixels) {
                val dx = p % width - mx; val dy = p / width - my
                val u = dx * c + dy * s; val v = -dx * s + dy * c
                if (u < u0) u0 = u; if (u > u1) u1 = u; if (v < v0) v0 = v; if (v > v1) v1 = v
            }
            return doubleArrayOf(u0, u1, v0, v1)
        }
        fun area(e: DoubleArray) = (e[1] - e[0] + 1) * (e[3] - e[2] + 1)
        var bestDeg = 0.0; var bestE = extent(0.0)
        var a = 3.0
        while (a < 180.0) { val e = extent(a); if (area(e) < area(bestE) - 1e-9) { bestE = e; bestDeg = a }; a += 3.0 }
        val coarse = bestDeg
        a = coarse - 2.5
        while (a <= coarse + 2.5 + 1e-9) { val e = extent(a); if (area(e) < area(bestE) - 1e-9) { bestE = e; bestDeg = a }; a += 0.5 }
        // A 0.5 degree error already adds about 2.6 px of box over a 300 px side, which would inflate the radius estimate.
        val fine = bestDeg
        a = fine - 0.5
        while (a <= fine + 0.5 + 1e-9) { val e = extent(a); if (area(e) < area(bestE) - 1e-9) { bestE = e; bestDeg = a }; a += 0.1 }

        var du = bestE[1] - bestE[0] + 1; var dv = bestE[3] - bestE[2] + 1
        // Make u the long axis.
        var deg = bestDeg
        val swap = dv > du
        if (swap) { deg += 90.0; val tmp = du; du = dv; dv = tmp }
        while (deg > 90.0) deg -= 180.0
        while (deg <= -90.0) deg += 180.0
        val t = deg * PI / 180; val c = cos(t); val s = sin(t)
        val e = extent(deg)
        val u0 = e[0]; val u1 = e[1]; val v0 = e[2]; val v1 = e[3]
        val boxArea = (u1 - u0 + 1) * (v1 - v0 + 1)
        val centreU = (u0 + u1) / 2; val centreV = (v0 + v1) / 2
        val cx = mx + centreU * c - centreV * s
        val cy = my + centreU * s + centreV * c

        // Estimator 1 (cross-check only): the four corner cut-offs of a rounded rectangle remove (4 - pi) r^2 of the box.
        val deficit = max(0.0, boxArea - n)
        val r1 = sqrt(deficit / (4 - PI))
        // Estimator 2: distance from each box corner to the nearest part pixel is r (sqrt 2 - 1) along the diagonal.
        val corners = arrayOf(doubleArrayOf(u0, v0), doubleArrayOf(u1, v0), doubleArrayOf(u0, v1), doubleArrayOf(u1, v1))
        val minD = DoubleArray(4) { Double.MAX_VALUE }
        for (p in part.pixels) {
            val dx = p % width - mx; val dy = p / width - my
            val u = dx * c + dy * s; val v = -dx * s + dy * c
            for (i in 0 until 4) {
                val du2 = u - corners[i][0]; val dv2 = v - corners[i][1]
                val d = du2 * du2 + dv2 * dv2
                if (d < minD[i]) minD[i] = d
            }
        }
        val r2s = minD.map { sqrt(it) / (sqrt(2.0) - 1.0) }.sorted()
        val r2 = (r2s[1] + r2s[2]) / 2
        val agree = max(r1, r2) <= 1e-9 || kotlin.math.abs(r1 - r2) <= 0.40 * max(r1, r2)
        var touches = false
        for (p in part.pixels) { val x = p % width; val y = p / width; if (x == 0 || y == 0 || x == width - 1 || y == height - 1) { touches = true; break } }
        return PhoneOutlineFit(cx, cy, t, max(du, dv), min(du, dv), part.area, r2, agree, r1, r2, touches)
    }
}
