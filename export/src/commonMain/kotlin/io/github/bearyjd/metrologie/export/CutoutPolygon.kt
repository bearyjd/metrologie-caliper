package io.github.bearyjd.metrologie.export

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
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
    /**
     * ASSUMED: the narrowest strip of case left between a tapped opening and another opening. Twice the rounding of the inward corners, so
     * the same width below which a strip between two parts of one shape is cut away; three mesh steps, so the mesh can hold it.
     */
    public const val MIN_STRIP_MM: Double = 2 * CaseDesign.OUTLINE_ROUND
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
     * True when the camera openings of [a] and [b], at least one of them tapped, overlap or leave a strip of case narrower than
     * [MIN_STRIP_MM] between them. Such a strip is too thin to print and thinner strips break up in the mesh. Needs no phone size.
     */
    internal fun tooClose(a: CaseCutout, b: CaseCutout): Boolean {
        // A tapped shape grows with round corners, so its margin is part of the distance; a box grows with sharp ones, so its grown corners are used.
        fun corners(c: CaseCutout): List<OutlinePointMm> = if (c.isPolygon) c.points else {
            val m = CaseDesign.CUT_MARGIN
            listOf(OutlinePointMm(c.x0 - m, c.y0 - m), OutlinePointMm(c.x1 + m, c.y0 - m), OutlinePointMm(c.x1 + m, c.y1 + m), OutlinePointMm(c.x0 - m, c.y1 + m))
        }
        val p = corners(a); val q = corners(b)
        val need = MIN_STRIP_MM + (if (a.isPolygon) CaseDesign.CUT_MARGIN else 0.0) + (if (b.isPolygon) CaseDesign.CUT_MARGIN else 0.0)
        for (i in p.indices) for (j in q.indices) {
            val s = p[i]; val t = p[(i + 1) % p.size]; val u = q[j]; val w = q[(j + 1) % q.size]
            if (OutlinePlan.segSeg(s.x, s.y, t.x, t.y, u.x, u.y, w.x, w.y) < need - TOUCH) return true
        }
        fun holds(o: List<OutlinePointMm>, i: OutlinePointMm) = OutlinePlan.signedDistance(DoubleArray(o.size) { o[it].x }, DoubleArray(o.size) { o[it].y }, i.x, i.y) < 0
        return holds(p, q[0]) || holds(q, p[0]) // one inside the other
    }

    /**
     * True when the openings of [cutouts], at least one of them tapped, together cut a piece of the case loose. One opening cannot do that
     * inside the edge of the phone ([problem]), but one that reaches over the edge takes away the floor under a side wall as well, and
     * button, port and speaker openings take away the wall above it: the wall between two of them, or the piece of floor in a C that
     * is open to the edge, then hangs on nothing.
     *
     * The case is looked at from above in two layers, the floor and the side wall, on a grid of [LOOSE_STEP]. A layer belongs to the case
     * where the material reaches at least [LOOSE_HELD] in every direction, so a connection has to be about twice that wide to count, which the
     * mesh can hold. Layers are joined where the wall stands on the floor and no opening has cut its foot. A piece that is nowhere
     * [LOOSE_DEEP] deep is one of the crumbs [CaseMesh.dropSlivers] leaves out. All three are ASSUMED. The top lip and a bump-out are not
     * looked at; the export counts the pieces of the finished mesh in any case.
     */
    internal fun cutsLoose(cutouts: List<CaseCutout>, cornerRadiusMm: Double, lengthMm: Double, widthMm: Double): Boolean {
        val shapes = cutouts.filter { it.isPolygon }
        val sides = cutouts.filter { it.role != CutoutRole.CAMERA }
        if (shapes.isEmpty() || sides.isEmpty()) return false
        val fit = CaseDesign.FIT; val m = CaseDesign.CUT_MARGIN
        val inL = lengthMm / 2 + fit; val inW = widthMm / 2 + fit; val outL = inL + CaseDesign.WALL; val outW = inW + CaseDesign.WALL
        fun outer(x: Double, y: Double) = CaseMesh.rrect(x, y, 0.0, 0.0, 2 * outL, 2 * outW, cornerRadiusMm + fit + CaseDesign.WALL)
        fun inner(x: Double, y: Double) = CaseMesh.rrect(x, y, 0.0, 0.0, 2 * inL, 2 * inW, cornerRadiusMm + fit)
        val through = cutouts.filter { it.role == CutoutRole.CAMERA }
        // Openings that all stay inside the foot of the walls leave a whole ring that everything hangs on.
        if (through.all { c -> listOf(c.x0 - m, c.x1 + m).all { x -> listOf(c.y0 - m, c.y1 + m).all { y -> inner(x, y) < -LOOSE_HELD } } }) return false

        fun box(x: Double, y: Double, x0: Double, x1: Double, y0: Double, y1: Double) = max(max(x0 - x, x - x1), max(y0 - y, y - y1))
        val boxes = through.filter { !it.isPolygon }
        val openings = shapes.map { it to Opening(it, 0.0, 0.0, CaseDesign.OUTLINE_ROUND) }
        /** How far (x, y) is from the nearest opening in the floor, exact only near one. */
        fun toFloorOpening(x: Double, y: Double): Double {
            var d = FAR
            for (c in boxes) d = min(d, box(x, y, c.x0 - m, c.x1 + m, c.y0 - m, c.y1 + m))
            for ((c, o) in openings) if (box(x, y, c.x0 - m, c.x1 + m, c.y0 - m, c.y1 + m) < FAR) d = min(d, o.sd(-x, -y)) // stored with both axes negated
            return d
        }
        val depth = 1.0 // the wall openings start this far inside the phone's edge, as in [CaseMesh.build]
        val notches = sides.map { c ->
            when (nearestSide((c.x0 + c.x1) / 2, (c.y0 + c.y1) / 2, lengthMm, widthMm)) {
                Side.LEFT -> doubleArrayOf(-outL - 1, -lengthMm / 2 + depth, c.y0 - m, c.y1 + m)
                Side.RIGHT -> doubleArrayOf(lengthMm / 2 - depth, outL + 1, c.y0 - m, c.y1 + m)
                Side.TOP -> doubleArrayOf(c.x0 - m, c.x1 + m, -outW - 1, -widthMm / 2 + depth)
                Side.BOTTOM -> doubleArrayOf(c.x0 - m, c.x1 + m, widthMm / 2 - depth, outW + 1)
            }
        }
        val nx = (2 * outL / LOOSE_STEP).toInt() + 1; val ny = (2 * outW / LOOSE_STEP).toInt() + 1; val n = nx * ny
        val held = FloatArray(2 * n) // depth inside the material: floor, then wall
        val parent = IntArray(2 * n) { it }
        fun find(i: Int): Int { var r = i; while (parent[r] != r) r = parent[r]; var c = i; while (parent[c] != r) { val k = parent[c]; parent[c] = r; c = k }; return r }
        fun join(a: Int, b: Int) { val p = find(a); val q = find(b); if (p != q) parent[max(p, q)] = min(p, q) }
        for (j in 0 until ny) for (i in 0 until nx) {
            val x = -outL + i * LOOSE_STEP; val y = -outW + j * LOOSE_STEP; val at = j * nx + i
            val out = outer(x, y)
            if (out > -LOOSE_HELD) continue
            val floor = min(-out, toFloorOpening(x, y))
            var wall = min(-out, inner(x, y))
            for (b in notches) wall = min(wall, box(x, y, b[0], b[1], b[2], b[3]))
            held[at] = floor.toFloat(); held[n + at] = wall.toFloat()
            for (l in intArrayOf(at, n + at)) if (held[l] >= LOOSE_HELD) {
                if (i > 0 && held[l - 1] >= LOOSE_HELD) join(l, l - 1)
                if (j > 0) for (d in -1..1) if (i + d in 0 until nx && held[l - nx + d] >= LOOSE_HELD) join(l, l - nx + d)
            }
            if (floor >= LOOSE_HELD && wall >= LOOSE_HELD) join(at, n + at)
        }
        var piece = -1
        for (i in held.indices) if (held[i] >= LOOSE_DEEP) { val p = find(i); if (piece < 0) piece = p else if (p != piece) return true }
        return false
    }

    private const val LOOSE_STEP = 0.2
    private const val LOOSE_HELD = 0.2f
    private const val LOOSE_DEEP = 0.3f
    private const val FAR = 5.0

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
