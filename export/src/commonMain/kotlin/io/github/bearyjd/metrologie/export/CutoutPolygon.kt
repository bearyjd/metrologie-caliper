package io.github.bearyjd.metrologie.export

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * A cut-out tapped point by point (ADR-0019): what makes the points usable, and the opening that is cut for them. The opening is the
 * tapped polygon grown by [CaseDesign.CUT_MARGIN] (convex corners get that radius), with its reflex corners rounded by
 * [CaseMesh.outlineRound] in the same way as an outline case ([CaseMesh.buildOutline]): grown by that much more, then shrunk back. A
 * notch of the shape too narrow to leave a strip of case that wide is therefore cut away as well. Everything here is ESTIMATED from
 * taps; the margin, the rounding and the limits are ASSUMED.
 */
public object CutoutPolygon {
    public const val MIN_POINTS: Int = 3
    /** ASSUMED cap, the same number as an outline's. */
    public const val MAX_POINTS: Int = CaseOutline.MAX_VERTICES
    /** ASSUMED: neighbouring points closer than this are refused, as in an outline. */
    public const val MIN_EDGE_MM: Double = CaseOutline.MIN_EDGE_MM
    /** ASSUMED: a shape that covers less than this is refused; a finger tap on a photo cannot place anything that small. */
    public const val MIN_AREA_MM2: Double = 1.0
    /** sin of 1 degree, as for an outline: neighbouring edges that turn back on each other within this are refused. */
    private const val SPIKE_SIN = 0.01745
    private const val TOUCH = 1e-6

    /** Why the points of [c] cannot be cut, as the end of a sentence that starts with the cut-out's name; null when they can. Needs no phone size. */
    public fun problem(c: CaseCutout): String? {
        val v = c.points; val n = v.size
        if (c.role != CutoutRole.CAMERA) return "was tapped as a shape, but an opening in a side wall is only as long as the marked box: drag a box for it"
        if (v.any { !it.x.isFinite() || !it.y.isFinite() }) return "has a point that is not a number"
        if (n < MIN_POINTS) return "needs at least $MIN_POINTS points (it has $n)"
        if (n > MAX_POINTS) return "has more than $MAX_POINTS points; use fewer"
        if (c.x0 != v.minOf { it.x } || c.x1 != v.maxOf { it.x } || c.y0 != v.minOf { it.y } || c.y1 != v.maxOf { it.y }) return "has points that do not match its box"
        var area2 = 0.0
        for (i in 0 until n) { val a = v[i]; val b = v[(i + 1) % n]; area2 += (a.x - v[0].x) * (b.y - v[0].y) - (b.x - v[0].x) * (a.y - v[0].y) }
        for (i in 0 until n) {
            val a = v[i]; val b = v[(i + 1) % n]
            if (sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y)) < MIN_EDGE_MM) return "has points ${i + 1} and ${(i + 1) % n + 1} closer than ${Fmt.num(MIN_EDGE_MM)} mm; remove one of them"
        }
        // Crossing before size: a figure of eight can have an area of zero, and "too small" would be the wrong advice.
        for (i in 0 until n) for (j in i + 2 until n) {
            if (i == 0 && j == n - 1) continue // neighbours through the closing edge
            val a = v[i]; val b = v[(i + 1) % n]; val p = v[j]; val q = v[(j + 1) % n]
            if (OutlinePlan.segSeg(a.x, a.y, b.x, b.y, p.x, p.y, q.x, q.y) < TOUCH)
                return "crosses or touches itself (the line after point ${i + 1} and the line after point ${j + 1}); tap the points in order, going round the opening once"
        }
        if (abs(area2) / 2 < MIN_AREA_MM2) return "is too small: it covers less than ${Fmt.num(MIN_AREA_MM2)} square mm"
        for (i in 0 until n) {
            val a = v[i]; val b = v[(i + 1) % n]; val d = v[(i + 2) % n]
            val ux = b.x - a.x; val uy = b.y - a.y; val wx = d.x - b.x; val wy = d.y - b.y
            if (ux * wx + uy * wy < 0 && abs(ux * wy - uy * wx) < SPIKE_SIN * sqrt(ux * ux + uy * uy) * sqrt(wx * wx + wy * wy))
                return "doubles back on itself at point ${(i + 1) % n + 1}; move or remove that point"
        }
        // A shape that nearly closes round a piece of the back (a C with a narrow mouth): with the margin the mouth is gone and the
        // piece would be printed loose.
        if (Opening(c, 0.0, 0.0, CaseDesign.OUTLINE_ROUND).loops != 1)
            return "goes almost all the way round a piece of the case, which would come out loose: open the gap wider or go round the outside only"
        return null
    }

    /**
     * The opening in the plane of the floor, in case coordinates: both picture axes negated about the case centre ([cx], [cy]), as for
     * every cut-out. [round] is the radius for the reflex corners.
     */
    internal class Opening(c: CaseCutout, cx: Double, cy: Double, private val round: Double) {
        private val xs: DoubleArray; private val ys: DoubleArray
        private val grown: OffsetShape

        init {
            val v = c.points
            var area2 = 0.0
            for (i in v.indices) { val a = v[i]; val b = v[(i + 1) % v.size]; area2 += a.x * b.y - b.x * a.y }
            val p = if (area2 > 0) v else v.reversed() // stored anticlockwise, as [OffsetShape] needs; negating both axes keeps the sense
            xs = DoubleArray(p.size) { cx - p[it].x }; ys = DoubleArray(p.size) { cy - p[it].y }
            grown = OffsetShape(xs, ys, CaseDesign.CUT_MARGIN + round)
        }

        /** Closed curves of the boundary: 1, or more when a piece of the floor is enclosed. */
        val loops: Int get() = grown.loops()

        /** Signed distance-like field, negative in the opening. 1-Lipschitz, so the block pruning of the surface nets may use it. */
        fun sd(x: Double, y: Double): Double = grown.sd(x, y, OutlinePlan.signedDistance(xs, ys, x, y)) + round
    }
}
