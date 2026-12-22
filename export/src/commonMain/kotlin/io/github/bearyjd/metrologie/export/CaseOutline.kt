package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.core.model.canBeMeasured
import io.github.bearyjd.metrologie.core.model.isAccepted
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One corner of an outline in millimetres, in the same picture axes as [CaseCutout] (x to the right, y down), around the object's
 * centre. ESTIMATED from taps on a photo, never measured.
 */
public data class OutlinePointMm(val x: Double, val y: Double)

/**
 * A caliper reading as the case generator needs it: an id for the labels and what decides whether it may be used. The export
 * module must not depend on `perception/shape` (ARCHITECTURE section 5 dependency table), so this mirrors that module's
 * `CaliperReading`; the session layer maps one to the other.
 */
public data class CaseReading(val id: String, val valueMm: Double, val confirmation: Confirmation, val source: ValueSource) {
    /** The rule of ADR-0015 item 1 and ADR-0018 decision 4: accepted, from the instrument or typed from it, a positive number. */
    public val usable: Boolean get() = confirmation.isAccepted && source.canBeMeasured && valueMm.isFinite() && valueMm > 0
}

/**
 * The outline of an object seen from above, for a case built around it (ADR-0018 step F3; general polygons are **proposed, not
 * accepted** there, and what is to be printed from an outline is an open owner question: this builds a shell, as the phone case does).
 *
 * [vertices] are a simple polygon in order, either direction. They are ESTIMATED with PLACEHOLDER uncertainty (tapped on a photo);
 * the only sizes that count as measured are the caliper readings: [scaleReadings] are the confirmed readings that gave the taps their
 * millimetres and [height] is the object's height. A missing or unconfirmed reading refuses the export ([problems]); nothing falls
 * back to a guess. [basis] is free text for the labels (for example the basis of the scaled outline).
 *
 * Corners: the case's corners come from the offsets alone. A convex corner of the outline gets radius [CaseDesign.FIT] in the pocket
 * and FIT + [CaseDesign.WALL] outside (ASSUMED, they follow from the ASSUMED constants). The corners an offset would leave sharp (a
 * reflex corner in the pocket and outside, a convex corner in the top opening) get radius [CaseDesign.OUTLINE_ROUND]. The outline's own
 * corners are not rounded, so the pocket always holds the tapped polygon grown by the fit; an object with rounded corners is tapped
 * with several points along the rounding.
 */
public data class CaseOutline(val vertices: List<OutlinePointMm>, val height: CaseReading?, val scaleReadings: List<CaseReading>, val basis: String = "") {
    /** Reasons no case can be built from this outline with these features; empty when fine. Plain sentences for the user. */
    public fun problems(cutouts: List<CaseCutout> = emptyList(), bumpouts: List<CaseBumpout> = emptyList(), stepMm: Double = 0.3): List<String> =
        OutlinePlan.analyse(this, cutouts, bumpouts, stepMm).first

    /**
     * What the user must be told about a case that IS built: for a bump-out box that missed the edge by more than
     * [CaseSketch.EDGE_SLACK] and at most [CaseSketch.EDGE_NEAR_MISS], that the bulge was built at the nearest edge all the same
     * (the rule and the sentence of [CaseSketch.notices]). Empty when there is nothing to say and when there are [problems].
     */
    public fun notices(cutouts: List<CaseCutout> = emptyList(), bumpouts: List<CaseBumpout> = emptyList(), stepMm: Double = 0.3): List<String> =
        nearMisses(cutouts, bumpouts, stepMm).map { it.sentence }

    /** The facts behind [notices], for a screen that words them itself. */
    public fun nearMisses(cutouts: List<CaseCutout> = emptyList(), bumpouts: List<CaseBumpout> = emptyList(), stepMm: Double = 0.3): List<PlugNearMiss> =
        OutlinePlan.analyse(this, cutouts, bumpouts, stepMm).second?.nearMisses.orEmpty()

    public companion object {
        public const val MIN_VERTICES: Int = 3
        /** ASSUMED cap, the same number as the tap outline's (`OutlineFromTaps.MAX_VERTICES`). */
        public const val MAX_VERTICES: Int = 64
        /** ASSUMED: neighbouring points closer than this are refused (below it they are under two mesh steps apart). */
        public const val MIN_EDGE_MM: Double = 0.5
        /**
         * ASSUMED: an outline whose shorter side is under this is refused as too small to make a case for. This looks at the bounding box
         * only; an outline that is narrower everywhere than the top opening needs (thin and lying at an angle) is refused separately.
         */
        public const val MIN_SIDE_MM: Double = 5.0
        /** ASSUMED: an outline longer than this is refused; it is beyond a common printer bed and most likely a unit slip. */
        public const val MAX_SIDE_MM: Double = 250.0
        /** ASSUMED limits of the object's height. */
        public const val MIN_HEIGHT_MM: Double = 1.0
        public const val MAX_HEIGHT_MM: Double = 100.0
        /** ASSUMED memory guard: grid points (4 bytes each) the mesher may allocate. Not tried on a device (UNVERIFIED). */
        public const val MAX_GRID_POINTS: Long = 40_000_000
    }
}

/** A feature that sits on one straight edge of the outline, in that edge's own frame (see [OutlinePlan]). */
internal class EdgeFeature(
    val label: String, val edge: Int,
    /** Edge start in case coordinates, unit direction along the edge, and the same direction as an angle in degrees. */
    val ax: Double, val ay: Double, val tx: Double, val ty: Double, val angleDeg: Double,
    /** The sketched footprint's span along the edge, measured from the edge start, without any margin. */
    val s0: Double, val s1: Double,
    /** Bump-outs only: the typed protrusion. */
    val protrusionMm: Double = 0.0,
)

/** A through-floor opening in case coordinates, without the margin. */
internal class FloorHole(val label: String, val x0: Double, val x1: Double, val y0: Double, val y1: Double)

/**
 * The outline turned into what the mesh and the script both need, so the two describe the same case.
 *
 * Case coordinates: the back on z = 0; both picture axes are negated (as for the phone case, see [Scripts]) and shifted so that the
 * outer wall's bounding box starts at the origin. For a rectangle centred on the origin this is exactly the phone case's frame.
 * The vertices are stored anticlockwise in case coordinates, so the outward normal of an edge with direction (tx, ty) is (ty, -tx).
 *
 * A side cut-out or bump-out goes on the outline EDGE nearest its centre (the nearest-wall rule of the box, generalised) and is cut
 * square to that edge: a box in the edge's frame, t along the edge from its start, n pointing out of the object.
 *
 * The dragged box of a bump-out follows the rule of [bumpPlacement] in that frame (ADR-0017, note of 2026-12-19): it may lie on the
 * object, across the edge or over the visible plug outside it, as long as it meets the edge within [CaseSketch.EDGE_SLACK]; its
 * centre may be outside the outline. The footprint is the span along the edge of the part of the box within the slack of the edge
 * ([footprintSpan]): an outline edge is usually at an angle to the upright box, and the span of the whole box would grow with how
 * far the box reaches across the edge. A box that misses the edge by more than the slack and at most [CaseSketch.EDGE_NEAR_MISS] is
 * read on that edge all the same, with a notice ([notices]), unless another edge is about as near (rule 2b of [bumpPlacement],
 * step F7). A box that also sticks out of the outline somewhere else (it crosses the object) is refused.
 */
internal class OutlinePlan(
    val xs: DoubleArray, val ys: DoubleArray, val heightMm: Double,
    /** Size of the outer wall's bounding box; the grid may be wider when a bulge stands out of it ([minX] and so on). */
    val outL: Double, val outW: Double,
    val holes: List<FloorHole>, val notches: List<EdgeFeature>, val bumps: List<EdgeFeature>,
    val minX: Double, val minY: Double, val maxX: Double, val maxY: Double,
    /** The bump-out boxes that were a near miss ([CaseOutline.nearMisses]). Not part of the geometry. */
    val nearMisses: List<PlugNearMiss> = emptyList(),
) {
    val n: Int get() = xs.size

    /** Exact signed distance to the polygon, negative inside. 1-Lipschitz, so the block pruning of the surface nets may use it. */
    fun sd(px: Double, py: Double): Double = signedDistance(xs, ys, px, py)

    companion object {
        /** Refuses with [ExportRefused] when [analyse] finds a problem. */
        fun of(o: CaseOutline, cutouts: List<CaseCutout>, bumpouts: List<CaseBumpout>, stepMm: Double = 0.3): OutlinePlan {
            val (problems, plan) = analyse(o, cutouts, bumpouts, stepMm)
            if (problems.isNotEmpty() || plan == null) throw ExportRefused(problems.ifEmpty { listOf("the outline cannot be built") })
            return plan
        }

        fun signedDistance(xs: DoubleArray, ys: DoubleArray, px: Double, py: Double): Double {
            val n = xs.size
            var best = Double.MAX_VALUE; var inside = false
            var j = n - 1
            for (i in 0 until n) {
                val ex = xs[j] - xs[i]; val ey = ys[j] - ys[i]; val wx = px - xs[i]; val wy = py - ys[i]
                val u = max(0.0, min(1.0, (wx * ex + wy * ey) / (ex * ex + ey * ey)))
                val bx = wx - ex * u; val by = wy - ey * u
                val d2 = bx * bx + by * by
                if (d2 < best) best = d2
                // even-odd crossing of a ray along +x
                if ((ys[i] > py) != (ys[j] > py) && px < xs[i] + ex * (py - ys[i]) / ey) inside = !inside
                j = i
            }
            val d = sqrt(best)
            return if (inside) -d else d
        }

        private fun pointSeg(px: Double, py: Double, ax: Double, ay: Double, bx: Double, by: Double): Double {
            val ex = bx - ax; val ey = by - ay; val l2 = ex * ex + ey * ey
            val u = if (l2 == 0.0) 0.0 else max(0.0, min(1.0, ((px - ax) * ex + (py - ay) * ey) / l2))
            val dx = px - ax - ex * u; val dy = py - ay - ey * u
            return sqrt(dx * dx + dy * dy)
        }

        private fun orient(ax: Double, ay: Double, bx: Double, by: Double, cx: Double, cy: Double): Double = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)

        /** Distance between two segments; 0 when they cross or touch. */
        internal fun segSeg(ax: Double, ay: Double, bx: Double, by: Double, cx: Double, cy: Double, dx: Double, dy: Double): Double {
            val o1 = orient(ax, ay, bx, by, cx, cy); val o2 = orient(ax, ay, bx, by, dx, dy)
            val o3 = orient(cx, cy, dx, dy, ax, ay); val o4 = orient(cx, cy, dx, dy, bx, by)
            if (((o1 > 0 && o2 < 0) || (o1 < 0 && o2 > 0)) && ((o3 > 0 && o4 < 0) || (o3 < 0 && o4 > 0))) return 0.0
            return min(min(pointSeg(ax, ay, cx, cy, dx, dy), pointSeg(bx, by, cx, cy, dx, dy)), min(pointSeg(cx, cy, ax, ay, bx, by), pointSeg(dx, dy, ax, ay, bx, by)))
        }

        /** Distance from a segment to the axis-aligned rectangle [x0, x1] x [y0, y1]; 0 when it touches or enters it. */
        private fun segRect(ax: Double, ay: Double, bx: Double, by: Double, x0: Double, x1: Double, y0: Double, y1: Double): Double {
            if (ax in x0..x1 && ay in y0..y1) return 0.0
            return min(min(segSeg(ax, ay, bx, by, x0, y0, x1, y0), segSeg(ax, ay, bx, by, x1, y0, x1, y1)), min(segSeg(ax, ay, bx, by, x1, y1, x0, y1), segSeg(ax, ay, bx, by, x0, y1, x0, y0)))
        }

        private const val TOUCH: Double = 1e-6
        /** A notch that ends exactly at a corner must not count as hitting the neighbouring edge that starts there. */
        private const val INSET: Double = 1e-4
        /** Parts of other edges closer than this to an edge's own line are that edge's neighbours at its ends and are not counted as "another wall". */
        private const val OFF_LINE: Double = 0.01

        /**
         * All problems, and the plan when there are none. Checks in order: the readings, the points, the polygon (simple, size),
         * then every feature. A problem with the polygon itself stops the feature checks, which need a valid polygon.
         */
        fun analyse(o: CaseOutline, cutouts: List<CaseCutout>, bumpouts: List<CaseBumpout>, stepMm: Double): Pair<List<String>, OutlinePlan?> {
            val problems = ArrayList<String>()
            val fit = CaseDesign.FIT; val wall = CaseDesign.WALL

            // 1. Readings: scale and height come only from confirmed caliper readings.
            if (o.scaleReadings.isEmpty()) problems += "the outline has no size yet: its millimetres must come from a confirmed caliper reading; take the reading and confirm it"
            o.scaleReadings.filter { !it.usable }.forEach { problems += "reading ${Fmt.oneLine(it.id)}, which sets the outline's size, is not a confirmed caliper reading; confirm it or take it again" }
            val h = o.height
            when {
                h == null -> problems += "the object's height is missing: measure it with the caliper and confirm the reading"
                !h.usable -> problems += "the object's height (reading ${Fmt.oneLine(h.id)}) is not a confirmed caliper reading; confirm it or take it again"
                h.valueMm !in CaseOutline.MIN_HEIGHT_MM..CaseOutline.MAX_HEIGHT_MM ->
                    problems += "the object's height must be between ${Fmt.num(CaseOutline.MIN_HEIGHT_MM)} and ${Fmt.num(CaseOutline.MAX_HEIGHT_MM)} mm (it is ${Fmt.num(h.valueMm, 2)} mm)"
            }

            // 2. Points.
            val v = o.vertices; val n = v.size
            if (v.any { !it.x.isFinite() || !it.y.isFinite() }) return (problems + "a point of the outline has a value that is not a number") to null
            if (n < CaseOutline.MIN_VERTICES) return (problems + "an outline needs at least ${CaseOutline.MIN_VERTICES} points (it has $n)") to null
            if (n > CaseOutline.MAX_VERTICES) return (problems + "the outline has more than ${CaseOutline.MAX_VERTICES} points; remove some") to null
            for (i in 0 until n) {
                val a = v[i]; val b = v[(i + 1) % n]
                if (sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y)) < CaseOutline.MIN_EDGE_MM)
                    return (problems + "points ${i + 1} and ${(i + 1) % n + 1} of the outline are closer than ${Fmt.num(CaseOutline.MIN_EDGE_MM)} mm; remove one of them") to null
            }

            // 3. Size, before the shape checks so that a unit slip gets the size message.
            val pMinX = v.minOf { it.x }; val pMaxX = v.maxOf { it.x }; val pMinY = v.minOf { it.y }; val pMaxY = v.maxOf { it.y }
            val sx = pMaxX - pMinX; val sy = pMaxY - pMinY
            if (max(sx, sy) > CaseOutline.MAX_SIDE_MM)
                return (problems + "the outline is ${Fmt.num(sx, 1)} by ${Fmt.num(sy, 1)} mm, larger than ${Fmt.num(CaseOutline.MAX_SIDE_MM)} mm; check the reading that sets its size (centimetres for millimetres?)") to null
            var area2 = 0.0
            for (i in 0 until n) { val a = v[i]; val b = v[(i + 1) % n]; area2 += a.x * b.y - b.x * a.y }
            // On one line: every point lies on the line from the first point to the point farthest from it.
            val far = v.maxByOrNull { (it.x - v[0].x) * (it.x - v[0].x) + (it.y - v[0].y) * (it.y - v[0].y) }!!
            val farLen = sqrt((far.x - v[0].x) * (far.x - v[0].x) + (far.y - v[0].y) * (far.y - v[0].y))
            if (v.all { abs((far.x - v[0].x) * (it.y - v[0].y) - (far.y - v[0].y) * (it.x - v[0].x)) / farLen < TOUCH }) return (problems + "the points of the outline lie on one line, so they enclose nothing") to null
            if (min(sx, sy) < CaseOutline.MIN_SIDE_MM)
                return (problems + "the outline is ${Fmt.num(sx, 1)} by ${Fmt.num(sy, 1)} mm, smaller than ${Fmt.num(CaseOutline.MIN_SIDE_MM)} mm across; that is too small to make a case for") to null

            // 4. Simple polygon: neighbours must not double back, other edges must not cross or touch.
            for (i in 0 until n) {
                val a = v[i]; val b = v[(i + 1) % n]; val c = v[(i + 2) % n]
                val ux = b.x - a.x; val uy = b.y - a.y; val wx = c.x - b.x; val wy = c.y - b.y
                val lu = sqrt(ux * ux + uy * uy); val lw = sqrt(wx * wx + wy * wy)
                if (ux * wx + uy * wy < 0 && abs(ux * wy - uy * wx) < SPIKE_SIN * lu * lw)
                    return (problems + "the outline doubles back on itself at point ${(i + 1) % n + 1}; move or remove that point") to null
            }
            for (i in 0 until n) for (j in i + 2 until n) {
                if (i == 0 && j == n - 1) continue // neighbours through the closing edge
                val a = v[i]; val b = v[(i + 1) % n]; val c = v[j]; val d = v[(j + 1) % n]
                if (segSeg(a.x, a.y, b.x, b.y, c.x, c.y, d.x, d.y) < TOUCH)
                    return (problems + "the outline crosses or touches itself (the edge after point ${i + 1} and the edge after point ${j + 1}); the points must go round the object once") to null
            }
            if (h == null || problems.isNotEmpty()) return problems to null

            // Case coordinates: negate both picture axes and shift so the outer wall's bounding box starts at the origin; store anticlockwise.
            val ox = pMaxX + fit + wall; val oy = pMaxY + fit + wall
            val order = if (area2 > 0) (0 until n).toList() else (n - 1 downTo 0).toList() // a 180 degree turn keeps the sense of rotation
            val xs = DoubleArray(n) { ox - v[order[it]].x }; val ys = DoubleArray(n) { oy - v[order[it]].y }
            val outL = sx + 2 * (fit + wall); val outW = sy + 2 * (fit + wall)
            val totalH = wall + h.valueMm + 2 * fit + CaseDesign.LIP_T

            // 4b. The top opening must exist. It is the outline shrunk by lip - fit and, for the rounding, by outlineRound more
            // ([CaseMesh.buildOutline] and the script do the same). An outline with no part wider than twice that shrinks to nothing:
            // the subtraction would remove nothing and the case would be a closed box around the object. The bounding-box check of
            // step 3 does not see this for a thin outline lying at an angle.
            val shrink = CaseDesign.LIP - fit + CaseMesh.outlineRound(stepMm)
            if (OffsetShape(xs, ys, -shrink).empty)
                return (problems + "the outline is too narrow for a case with an opening on top: no part of it is wider than ${Fmt.num(2 * shrink, 1)} mm, so the rim would close over the object completely; no case is built for it") to null

            // 5. Features.
            fun sd(x: Double, y: Double) = signedDistance(xs, ys, x, y)
            class Placed(val edge: Int, val ax: Double, val ay: Double, val tx: Double, val ty: Double, val len: Double, val s0: Double, val s1: Double, val nMin: Double, val nMax: Double)
            /**
             * The edge nearest the centre of the picture rectangle, and the rectangle's span in that edge's frame. With [nearEdgeOnly]
             * (bump-outs) the span along the edge is that of the part of the rectangle near the edge ([footprintSpan]), when it meets the edge.
             */
            fun place(x0: Double, y0: Double, x1: Double, y1: Double, nearEdgeOnly: Boolean = false, onEdge: Int = -1): Placed {
                val cxs = doubleArrayOf(ox - x0, ox - x1, ox - x1, ox - x0); val cys = doubleArrayOf(oy - y0, oy - y0, oy - y1, oy - y1)
                val mx = ox - (x0 + x1) / 2; val my = oy - (y0 + y1) / 2
                var e = 0; var best = Double.MAX_VALUE
                if (onEdge >= 0) e = onEdge
                else for (i in 0 until n) { val k = (i + 1) % n; val d = pointSeg(mx, my, xs[i], ys[i], xs[k], ys[k]); if (d < best - 1e-9) { best = d; e = i } }
                val k = (e + 1) % n
                val len = sqrt((xs[k] - xs[e]) * (xs[k] - xs[e]) + (ys[k] - ys[e]) * (ys[k] - ys[e]))
                val tx = (xs[k] - xs[e]) / len; val ty = (ys[k] - ys[e]) / len
                var s0 = Double.MAX_VALUE; var s1 = -Double.MAX_VALUE; var nMin = Double.MAX_VALUE; var nMax = -Double.MAX_VALUE
                val ss = DoubleArray(4); val ns = DoubleArray(4)
                for (c in 0 until 4) {
                    val s = (cxs[c] - xs[e]) * tx + (cys[c] - ys[e]) * ty; val nn = (cxs[c] - xs[e]) * ty - (cys[c] - ys[e]) * tx
                    ss[c] = s; ns[c] = nn
                    s0 = min(s0, s); s1 = max(s1, s); nMin = min(nMin, nn); nMax = max(nMax, nn)
                }
                if (nearEdgeOnly) footprintSpan(ss, ns, CaseSketch.EDGE_SLACK, CaseSketch.EDGE_NEAR_MISS)?.let { s0 = it.first; s1 = it.second }
                return Placed(e, xs[e], ys[e], tx, ty, len, s0, s1, nMin, nMax)
            }
            /**
             * Smallest distance from the rectangle t in [t0, t1], n in [n0, n1] of edge [p]'s frame to any part of another edge that
             * lies on the given side of that edge's line (outside: n above [OFF_LINE]; inside: n below -[OFF_LINE]).
             */
            fun otherWalls(p: Placed, t0: Double, t1: Double, n0: Double, n1: Double, outside: Boolean): Double {
                var best = Double.MAX_VALUE
                for (i in 0 until n) {
                    if (i == p.edge) continue
                    val k = (i + 1) % n
                    var at = (xs[i] - p.ax) * p.tx + (ys[i] - p.ay) * p.ty; var an = (xs[i] - p.ax) * p.ty - (ys[i] - p.ay) * p.tx
                    var bt = (xs[k] - p.ax) * p.tx + (ys[k] - p.ay) * p.ty; var bn = (xs[k] - p.ax) * p.ty - (ys[k] - p.ay) * p.tx
                    if (!outside) { an = -an; bn = -bn }
                    if (an <= OFF_LINE && bn <= OFF_LINE) continue
                    if (an < OFF_LINE) { val u = (OFF_LINE - an) / (bn - an); at += (bt - at) * u; an = OFF_LINE }
                    if (bn < OFF_LINE) { val u = (OFF_LINE - bn) / (an - bn); bt += (at - bt) * u; bn = OFF_LINE }
                    best = min(best, if (outside) segRect(at, an, bt, bn, t0, t1, n0, n1) else segRect(at, an, bt, bn, t0, t1, -n1, -n0))
                }
                return best
            }
            fun outsideBy(x0: Double, y0: Double, x1: Double, y1: Double): Double =
                max(max(sd(ox - x0, oy - y0), sd(ox - x1, oy - y0)), max(sd(ox - x1, oy - y1), sd(ox - x0, oy - y1)))

            val slack = CaseSketch.EDGE_SLACK; val minSize = CaseSketch.MIN_SIZE; val nearLimit = CaseSketch.EDGE_NEAR_MISS; val mmDec = CaseSketch.MM_DECIMALS
            val nearMisses = ArrayList<PlugNearMiss>()
            /**
             * A near miss of [miss] on the edge of [p] with another edge about as near: the rule of [nearMissAmbiguous] in the frames
             * of the polygon's edges. Another edge counts when the box misses its line by at most the near-miss limit, the box's
             * footprint lies on that edge, and the miss is less than [miss] plus the slack.
             */
            fun ambiguous(b: CaseBumpout, p: Placed, miss: Double): Boolean = (0 until n).any { j ->
                if (j == p.edge) return@any false
                val q = place(b.x0, b.y0, b.x1, b.y1, nearEdgeOnly = true, onEdge = j)
                val d = missDistance(q.nMin, q.nMax)
                d <= nearLimit && q.s0 >= 0 && q.s1 <= q.len && d < miss + slack
            }
            val holes = ArrayList<FloorHole>(); val notches = ArrayList<EdgeFeature>(); val bumps = ArrayList<EdgeFeature>()
            if (cutouts.size > CaseSketch.MAX_CUTOUTS) problems += "more than ${CaseSketch.MAX_CUTOUTS} cut-outs"
            cutouts.forEachIndexed { i, c ->
                val name = "cut-out ${i + 1} (${c.role})"
                when {
                    // Not reachable from the app: marks on a tapped outline are boxes (ADR-0019). Refused, never cut as the bounding box.
                    c.isPolygon -> problems += "$name was tapped as a shape, which is not built in a case around a tapped outline yet; mark it with a box"
                    listOf(c.x0, c.y0, c.x1, c.y1).any { !it.isFinite() } -> problems += "cut-out ${i + 1} has a value that is not a number"
                    c.x1 - c.x0 < minSize || c.y1 - c.y0 < minSize -> problems += "$name is smaller than $minSize mm"
                    sd(ox - (c.x0 + c.x1) / 2, oy - (c.y0 + c.y1) / 2) > 0 -> problems += "$name is centred outside the outline"
                    outsideBy(c.x0, c.y0, c.x1, c.y1) > slack -> problems += "$name sticks out of the outline by more than $slack mm"
                    c.role == CutoutRole.CAMERA -> holes += FloorHole(c.role.name, ox - c.x1, ox - c.x0, oy - c.y1, oy - c.y0)
                    else -> {
                        val p = place(c.x0, c.y0, c.x1, c.y1); val m = CaseDesign.CUT_MARGIN
                        when {
                            p.s0 - m < 0 || p.s1 + m > p.len ->
                                problems += "$name runs past the end of the straight edge it sits on: an opening is cut in one straight edge only, so make it shorter or move it away from the corner"
                            otherWalls(p, p.s0 - m, p.s1 + m, OFF_LINE, fit + wall + 1, outside = true) < fit + wall || otherWalls(p, p.s0 - m + INSET, p.s1 + m - INSET, -1.0, -OFF_LINE, outside = false) < TOUCH ->
                                problems += "$name is too close to another wall of the outline: an opening there would cut into that wall, so it is not built; move it"
                            else -> notches += EdgeFeature(c.role.name, p.edge, p.ax, p.ay, p.tx, p.ty, atan2(p.ty, p.tx) * 180 / PI, p.s0, p.s1)
                        }
                    }
                }
            }
            if (bumpouts.size > CaseSketch.MAX_BUMPOUTS) problems += "more than ${CaseSketch.MAX_BUMPOUTS} bump-out"
            bumpouts.forEachIndexed { i, b ->
                val name = "bump-out ${i + 1}"
                if (listOf(b.x0, b.y0, b.x1, b.y1, b.protrusionMm).any { !it.isFinite() }) { problems += "$name has a value that is not a number"; return@forEachIndexed }
                if (b.kind == BumpoutKind.BACK) { problems += "$name: a plug that stands out of the back is not built yet; only a plug on an edge is"; return@forEachIndexed }
                val rangeOk = CaseSketch.protrusionUsable(b)
                CaseSketch.protrusionProblem(name, b)?.let { problems += it }
                // Overlap with a cut-out: the drawn boxes overlap, or the bump-out and an opening in the wall are built on the same edge
                // and their extents along it overlap (both are built at the edge wherever their boxes lie across it; the same two
                // tests as [CaseSketch.problems]).
                val at = if (b.x1 - b.x0 < minSize || b.y1 - b.y0 < minSize) null else place(b.x0, b.y0, b.x1, b.y1, nearEdgeOnly = true).takeIf { val d = missDistance(it.nMin, it.nMax); d <= slack || (d <= nearLimit && !ambiguous(b, it, d)) }
                cutouts.forEachIndexed { j, c ->
                    val boxes = c.x0 < b.x1 && b.x0 < c.x1 && c.y0 < b.y1 && b.y0 < c.y1
                    val onEdge = at != null && c.role != CutoutRole.CAMERA && listOf(c.x0, c.y0, c.x1, c.y1).all { it.isFinite() } &&
                        place(c.x0, c.y0, c.x1, c.y1).let { q -> q.edge == at.edge && q.s0 < at.s1 && at.s0 < q.s1 }
                    if (boxes || onEdge) problems += "$name overlaps cut-out ${j + 1} (${c.role}): move one of them"
                }
                when {
                    b.x1 - b.x0 < minSize || b.y1 - b.y0 < minSize -> problems += "$name is smaller than $minSize mm"
                    else -> {
                        // The box may lie on the object, across the edge or over the visible plug outside it; its centre may be outside
                        // the outline. It must meet the edge nearest its centre, seen across that edge (the rule of [bumpPlacement]).
                        val p = place(b.x0, b.y0, b.x1, b.y1, nearEdgeOnly = true); val c = CaseDesign.BUMP_CLEARANCE; val reach = b.protrusionMm + c
                        // How far a corner of the box that lies on the object's side of this edge, deeper than the slack, sticks out of
                        // the outline: the box crosses the object and comes out at another edge. The part past this edge is the plug
                        // and may reach as far as it likes; a box beside the end of the edge is told so by the next check.
                        var elsewhere = 0.0
                        for (q in 0 until 4) {
                            val cx = ox - (if (q == 0 || q == 3) b.x0 else b.x1); val cy = oy - (if (q < 2) b.y0 else b.y1)
                            if ((cx - p.ax) * p.ty - (cy - p.ay) * p.tx < -slack) elsewhere = max(elsewhere, sd(cx, cy))
                        }
                        // A box that misses the edge by a few millimetres is read on that edge all the same, with a notice (rule 2b).
                        val miss = missDistance(p.nMin, p.nMax); val nearMiss = miss > slack && miss <= nearLimit
                        when {
                            nearMiss && ambiguous(b, p, miss) -> problems += CaseSketch.nearMoreThanOneEdge(name, "the outline", miss)
                            -p.nMax > nearLimit -> problems += CaseSketch.notAtAnEdge(name, "the outline", "it ends ${Fmt.num(-p.nMax, mmDec)} mm short of the nearest edge")
                            p.nMin > nearLimit -> problems += CaseSketch.notAtAnEdge(name, "the outline", "it is ${Fmt.num(p.nMin, mmDec)} mm away from the nearest edge")
                            elsewhere > slack ->
                                problems += CaseSketch.reachesAnotherEdge(name, "the outline", "it also sticks out of the outline by ${Fmt.num(elsewhere, mmDec)} mm somewhere else")
                            p.s0 - c - wall < 0 || p.s1 + c + wall > p.len ->
                                problems += "$name runs past the end of the straight edge it sits on: a bump-out is built on one straight edge only, so move it away from the corner"
                            rangeOk && otherWalls(p, p.s0 - c - wall, p.s1 + c + wall, OFF_LINE, fit + wall + reach, outside = true) < fit + wall ->
                                problems += "$name is too close to another wall of the outline: the bulge would run into that wall, so it is not built"
                            rangeOk -> {
                                bumps += EdgeFeature("bump-out", p.edge, p.ax, p.ay, p.tx, p.ty, atan2(p.ty, p.tx) * 180 / PI, p.s0, p.s1, b.protrusionMm)
                                if (nearMiss) nearMisses += CaseSketch.nearMiss(i + 1, miss, inside = p.nMax < 0)
                            }
                        }
                    }
                }
            }

            // Grid: the outer wall's bounding box, widened by any bulge that stands out of it.
            var minX = 0.0; var minY = 0.0; var maxX = outL; var maxY = outW
            for (f in bumps) {
                val c = CaseDesign.BUMP_CLEARANCE; val nOut = fit + wall + f.protrusionMm + c
                for (t in doubleArrayOf(f.s0 - c - wall, f.s1 + c + wall)) {
                    val x = f.ax + f.tx * t + f.ty * nOut; val y = f.ay + f.ty * t - f.tx * nOut
                    minX = min(minX, x); maxX = max(maxX, x); minY = min(minY, y); maxY = max(maxY, y)
                }
            }
            val points = ((maxX - minX) / stepMm + 6).toLong() * ((maxY - minY) / stepMm + 6).toLong() * (totalH / stepMm + 6).toLong()
            if (points > CaseOutline.MAX_GRID_POINTS)
                problems += "the case would be ${Fmt.num(maxX - minX, 1)} by ${Fmt.num(maxY - minY, 1)} by ${Fmt.num(totalH, 1)} mm, too large to build on the device at ${Fmt.num(stepMm)} mm detail; a smaller object or a lower one is needed"
            if (problems.isNotEmpty()) return problems to null
            return problems to OutlinePlan(xs, ys, h.valueMm, outL, outW, holes, notches, bumps, minX, minY, maxX, maxY, nearMisses)
        }

        /** sin of 1 degree: neighbouring edges that turn back on each other within this are refused as doubling back. */
        private const val SPIKE_SIN: Double = 0.01745
    }
}

/**
 * The polygon grown by [level] (shrunk when it is negative), that is the set of points whose signed distance to the polygon is at
 * most [level], with an exact signed distance of its own ([sd]). The plain polygon distance minus a constant is the right SET but not
 * the distance to it (a shrunk convex corner is farther away than that says), so a second offset cannot be taken from it. This class
 * builds the boundary of the offset set, straight pieces parallel to the edges and arcs around the corners, and measures to those.
 * [CaseMesh.buildOutline] needs it to round the corners an offset leaves sharp: grow then shrink, or shrink then grow.
 *
 * How the boundary is found: every edge moved out by [level] and every circle of radius |level| around a vertex is cut at the places
 * where another edge or vertex is exactly |level| away, and a piece is kept when its middle has polygon distance [level]. Exact up to
 * rounding (a piece is kept when its middle is within 1e-7 mm of the level). The vertices must be anticlockwise, as [OutlinePlan] stores them.
 */
internal class OffsetShape(private val xs: DoubleArray, private val ys: DoubleArray, val level: Double) {
    // straight pieces: ax, ay, bx, by
    private var seg = DoubleArray(0); private var ns = 0
    // arcs: centre x, y, then the unit directions of the two ends (anticlockwise from the first to the second, less than half a turn)
    private var arc = DoubleArray(0); private var na = 0
    private val r = abs(level)

    /** True when the offset set is empty (a polygon shrunk away); [sd] is then a large positive number everywhere. */
    val empty: Boolean get() = ns == 0 && na == 0

    init {
        require(level != 0.0) { "an offset of 0 is the polygon itself" }
        val n = xs.size
        val segs = ArrayList<Double>(); val arcs = ArrayList<Double>()
        val tol = 1e-9; val onLevel = 1e-7
        fun keep(x: Double, y: Double) = abs(OutlinePlan.signedDistance(xs, ys, x, y) - level) < onLevel
        val cuts = ArrayList<Double>()
        for (i in 0 until n) {
            val k = (i + 1) % n
            val len = sqrt((xs[k] - xs[i]) * (xs[k] - xs[i]) + (ys[k] - ys[i]) * (ys[k] - ys[i]))
            val tx = (xs[k] - xs[i]) / len; val ty = (ys[k] - ys[i]) / len
            val ax = xs[i] + ty * level; val ay = ys[i] - tx * level // the edge moved along its outward normal (ty, -tx)
            cuts.clear(); cuts += 0.0; cuts += len
            for (m in 0 until n) {
                // circle of radius r around vertex m
                val s = (xs[m] - ax) * tx + (ys[m] - ay) * ty; val d = (xs[m] - ax) * ty - (ys[m] - ay) * tx
                if (abs(d) <= r + tol) { val w = sqrt(max(0.0, r * r - d * d)); cuts += s - w; cuts += s + w }
                // the two lines at distance r from edge m
                if (m == i) continue
                val q = (m + 1) % n
                val ml = sqrt((xs[q] - xs[m]) * (xs[q] - xs[m]) + (ys[q] - ys[m]) * (ys[q] - ys[m]))
                val nx = (ys[q] - ys[m]) / ml; val ny = -(xs[q] - xs[m]) / ml
                val den = tx * nx + ty * ny
                if (abs(den) < 1e-12) continue
                val off = (ax - xs[m]) * nx + (ay - ys[m]) * ny
                cuts += (r - off) / den; cuts += (-r - off) / den
            }
            cuts.sort()
            var open = Double.NaN // start of the run of kept pieces
            var last = 0.0
            for (c in cuts) {
                val t = min(len, max(0.0, c))
                if (t - last > tol) {
                    val mid = (last + t) / 2
                    if (keep(ax + tx * mid, ay + ty * mid)) { if (open.isNaN()) open = last }
                    else if (!open.isNaN()) { segs += ax + tx * open; segs += ay + ty * open; segs += ax + tx * last; segs += ay + ty * last; open = Double.NaN }
                    last = t
                }
            }
            if (!open.isNaN()) { segs += ax + tx * open; segs += ay + ty * open; segs += ax + tx * last; segs += ay + ty * last }
        }
        for (m in 0 until n) {
            cuts.clear()
            fun cut(a: Double) { var b = a % (2 * PI); if (b < 0) b += 2 * PI; cuts += b }
            for (q in 0 until n) {
                if (q != m) {
                    val dx = xs[q] - xs[m]; val dy = ys[q] - ys[m]; val dist = sqrt(dx * dx + dy * dy)
                    if (dist > tol && dist <= 2 * r + tol) { val mid = atan2(dy, dx); val half = acos(min(1.0, dist / (2 * r))); cut(mid - half); cut(mid + half) }
                }
                val q1 = (q + 1) % n
                val ql = sqrt((xs[q1] - xs[q]) * (xs[q1] - xs[q]) + (ys[q1] - ys[q]) * (ys[q1] - ys[q]))
                val nx = (ys[q1] - ys[q]) / ql; val ny = -(xs[q1] - xs[q]) / ql
                val off = (xs[m] - xs[q]) * nx + (ys[m] - ys[q]) * ny
                val dir = atan2(ny, nx)
                for (side in doubleArrayOf(r, -r)) {
                    val e = side - off
                    if (abs(e) <= r + tol) { val half = acos(max(-1.0, min(1.0, e / r))); cut(dir - half); cut(dir + half) }
                }
            }
            if (cuts.isEmpty()) continue
            cuts.sort()
            cuts += cuts[0] + 2 * PI
            for (c in 0 until cuts.size - 1) {
                val a0 = cuts[c]; val a1 = cuts[c + 1]
                if (a1 - a0 < tol) continue
                val mid = (a0 + a1) / 2
                if (!keep(xs[m] + r * cos(mid), ys[m] + r * sin(mid))) continue
                // pieces of at most a quarter turn, so "between the two ends" is two cross products
                val parts = ((a1 - a0) / (PI / 2)).toInt() + 1
                for (p in 0 until parts) {
                    val b0 = a0 + (a1 - a0) * p / parts; val b1 = a0 + (a1 - a0) * (p + 1) / parts
                    arcs += xs[m]; arcs += ys[m]; arcs += cos(b0); arcs += sin(b0); arcs += cos(b1); arcs += sin(b1)
                }
            }
        }
        seg = segs.toDoubleArray(); ns = seg.size / 4
        arc = arcs.toDoubleArray(); na = arc.size / 6
    }

    /** Signed distance to the offset set, negative inside; [p] is the polygon's own signed distance at the point. 1-Lipschitz. */
    fun sd(px: Double, py: Double, p: Double): Double {
        if (empty) return EMPTY
        var best = Double.MAX_VALUE
        var o = 0
        for (i in 0 until ns) {
            val ax = seg[o]; val ay = seg[o + 1]; val ex = seg[o + 2] - ax; val ey = seg[o + 3] - ay; o += 4
            val wx = px - ax; val wy = py - ay
            val u = max(0.0, min(1.0, (wx * ex + wy * ey) / (ex * ex + ey * ey)))
            val bx = wx - ex * u; val by = wy - ey * u
            val d2 = bx * bx + by * by
            if (d2 < best) best = d2
        }
        o = 0
        for (i in 0 until na) {
            val dx = px - arc[o]; val dy = py - arc[o + 1]; val ux = arc[o + 2]; val uy = arc[o + 3]; val vx = arc[o + 4]; val vy = arc[o + 5]; o += 6
            val d2 = if (ux * dy - uy * dx >= 0 && dx * vy - dy * vx >= 0) { val d = sqrt(dx * dx + dy * dy) - r; d * d }
            else { val ax = dx - r * ux; val ay = dy - r * uy; val bx = dx - r * vx; val by = dy - r * vy; min(ax * ax + ay * ay, bx * bx + by * by) }
            if (d2 < best) best = d2
        }
        val d = sqrt(best)
        return if (p <= level) -d else d
    }

    /** Number of closed curves the boundary consists of: pieces that share an end belong to one curve. */
    fun loops(): Int {
        val n = ns + na
        val ends = DoubleArray(4 * n) // two ends (x, y) per piece
        for (i in 0 until ns) for (k in 0 until 4) ends[4 * i + k] = seg[4 * i + k]
        for (i in 0 until na) for (k in 0 until 2) {
            ends[4 * (ns + i) + 2 * k] = arc[6 * i] + r * arc[6 * i + 2 + 2 * k]; ends[4 * (ns + i) + 2 * k + 1] = arc[6 * i + 1] + r * arc[6 * i + 3 + 2 * k]
        }
        val parent = IntArray(n) { it }
        fun find(i: Int): Int { var a = i; while (parent[a] != a) a = parent[a]; return a }
        for (i in 0 until n) for (j in 0 until i) for (a in 0..1) for (b in 0..1) {
            val dx = ends[4 * i + 2 * a] - ends[4 * j + 2 * b]; val dy = ends[4 * i + 2 * a + 1] - ends[4 * j + 2 * b + 1]
            if (dx * dx + dy * dy < SAME_END * SAME_END) parent[find(i)] = find(j)
        }
        return (0 until n).count { parent[it] == it }
    }

    companion object {
        /** Ends of two boundary pieces closer than this (mm) are one point: far above rounding, far below anything that is built. */
        private const val SAME_END: Double = 1e-4
        /** Distance reported for an empty set: far outside anything the case generator builds. */
        const val EMPTY: Double = 1e6
    }
}
