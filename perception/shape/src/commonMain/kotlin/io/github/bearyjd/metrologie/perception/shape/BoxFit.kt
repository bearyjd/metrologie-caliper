package io.github.bearyjd.metrologie.perception.shape

import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.Uncertainty
import io.github.bearyjd.metrologie.core.model.ValueClass
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.sqrt

/**
 * The taps at one corner of a box. A corner tapped as one point has [tangentIn] equal to [tangentOut] and no [arcPoints]; a rounded
 * corner has two different ends and at least one tap in [arcPoints] ([BoxFit.classify] accepts no other kind).
 */
public data class CornerTaps(
    /** Where the straight side before the corner ends. */
    val tangentIn: TapPoint,
    /** Where the straight side after the corner begins. */
    val tangentOut: TapPoint,
    /** Taps on the rounding between the two. */
    val arcPoints: List<TapPoint>,
) {
    public val rounded: Boolean get() = tangentIn != tangentOut
}

public enum class NotABoxReason(public val message: String) {
    NOT_FOUR_STRAIGHT_SIDES("The outline does not have four straight sides with a corner between each pair, so it is kept as tapped."),
    CORNERS_NOT_SQUARE("The four corners are not close to right angles. Either the object is not a box, or the photo was taken at a slant. The outline is kept as tapped."),
    SIDE_NOT_STRAIGHT("A point tapped between the two ends of a side is off the straight line between them (a dent, a peak or a bend), so that side is not straight. The outline is not read as a box and is kept as tapped."),
    CORNER_NOT_A_ROUNDING("A corner is tapped as a straight cut, or its points do not lie on a rounding. For a rounded corner, tap where each straight side ends and at least one point on the rounding between them. The outline is kept as tapped."),
    ON_ONE_CURVE("The points fit one curve (a half circle, a circle or an oval) at least as closely as they fit straight sides with rounded corners, so they do not show a straight side there. The outline is not read as a box and is kept as tapped."),
    SIDES_UNCLEAR("The rounding is so large that the taps do not show which edges are the straight sides: the outline can be read as a box in more than one way. The outline is kept as tapped."),
    OPPOSITE_SIDES_UNEQUAL("Opposite sides are not close to the same length. Either the object is not a box, or the photo was taken at a slant. The outline is kept as tapped."),
}

/** Whether a tapped outline is a box (a rectangle, corners sharp or rounded) seen from above. Pixels only; no size. */
public sealed interface BoxShape {
    public val outline: TapOutline

    /**
     * [corners]: the four corners clockwise on screen, in picture pixels. For a corner tapped as its rounding this is where the two
     * straight sides would meet, a point that was not tapped. Side k runs from corner k to corner k + 1. [sideEdges] gives, for each
     * side, the outline edge that lies along it. [cornerTaps] k holds the taps at corner k.
     *
     * Only [BoxFit.classify] makes one (the constructor is internal). [BoxFromTaps.estimate] does not rely on that: it refuses a
     * box that is not the one [BoxFit.classify] gives for its outline.
     */
    @ConsistentCopyVisibility
    public data class Box internal constructor(
        override val outline: TapOutline,
        val corners: List<TapPoint>,
        val sideEdges: List<Int>,
        val cornerTaps: List<CornerTaps>,
    ) : BoxShape {
        public fun sidePx(side: Int): Double = dist(corners[side], corners[(side + 1) % 4])

        /** Side 0 over side 1, from pixels. ESTIMATED proportion, no unit and no size. */
        public val aspectFromTaps: Double get() = (sidePx(0) + sidePx(2)) / (sidePx(1) + sidePx(3))
    }

    /** The polygon is returned unchanged in [outline]. */
    public data class NotABox(override val outline: TapOutline, val reason: NotABoxReason, val message: String = reason.message) : BoxShape
}

/**
 * Decides whether an outline is a box (ADR-0018 decision 8). Tolerances are ASSUMED and deliberately wider than the tilt gates of
 * [TiltCheck]: a box photographed at a slight slant is still recognised as a box here and is then refused by the tilt check with a
 * "retake from straight above" message, instead of being called "not a box".
 */
public object BoxFit {
    /** ASSUMED: each corner within this many degrees of a right angle. */
    public const val CORNER_ANGLE_TOLERANCE_DEG: Double = 8.0

    /** ASSUMED: opposite sides within this percent of each other in the picture. */
    public const val OPPOSITE_SIDES_TOLERANCE_PERCENT: Double = 10.0

    /**
     * ASSUMED: with more than four vertices, an edge within this many degrees of the side direction, or of the direction square to
     * it, can be part of a straight side; every other edge is part of a corner. The first chord of an evenly tapped quarter arc
     * with k taps between its ends is 45 / (k + 1) degrees off the side, so with more than four taps on a rounding (or fewer and
     * tap noise) its first chord is within this tolerance; [classify] then also tries the longest edge alone as the side.
     */
    public const val SIDE_DIRECTION_TOLERANCE_DEG: Double = 8.0

    /**
     * ASSUMED: at a rounded corner the two distances from the corner (where the sides would meet) to the ends of the straight sides
     * are within this percent of each other. For a quarter circle they are equal: both are the radius.
     */
    public const val ROUNDING_ENDS_TOLERANCE_PERCENT: Double = 25.0

    /**
     * ASSUMED: each tap on a rounding lies within this percent of the radius from the arc's centre. The middle of a straight cut
     * between the two ends is 29.3 percent of the radius short (1 - 1 / sqrt 2), so a cut with a tap near its middle is not read
     * as a rounding. A tap about halfway between the cut and the arc is on the boundary.
     */
    public const val ROUNDING_TAP_TOLERANCE_PERCENT: Double = 15.0

    /**
     * ASSUMED: a second reading of the outline as four sides with corners, with a corner somewhere else
     * ([DIFFERENT_CORNER_FRACTION]), makes the outline unclear when its corner taps are off their quarter circles by no more than
     * this fraction of the picture's longer side beyond the chosen reading's. In pixels and not in percent of the radius, because
     * a tap is wrong by some distance on the screen whatever the size of the rounding.
     */
    public const val AMBIGUOUS_MISFIT_MARGIN_FRACTION: Double = 0.0025

    /**
     * ASSUMED: a side is straight when **every tap made between its two ends** lies within this fraction of the picture's longer
     * side of the straight line between those ends (10 px in a 4000 px picture). That covers the vertices inside a run of edges
     * read as one side and the taps [OutlineFromTaps.build] left out of the vertices: that step looks only at the bend (under
     * [OutlineFromTaps.STRAIGHT_LINE_DEG]), and a tap in the middle of a 3000 px side can be about 39 px off it and still be left
     * out, as can all but one of many taps along a shallow bulge. A vertex inside a run must also bend outward, by any amount.
     *
     * Why this number: a tap on a straight side is off the line by its own error and by that of the two ends, so the limit is
     * about three times [PLACEHOLDER_TAP_SIGMA_PX] at that picture size. In pixels and not in degrees or percent of the side,
     * because a tap is wrong by some distance on the screen whatever the length of the side. The same figure as
     * [AMBIGUOUS_MISFIT_MARGIN_FRACTION] for want of data; not measured on a real finger. On synthetic taps (a 150 x 70 mm box
     * at 20 px per mm, taps on its true sides **evenly spaced** and each moved by up to 3 px in x and in y) no box was refused
     * by it: none of the tap sets of the kept test (up to 3 taps along each side), and none of 200 tap sets each with 1, 3, 5
     * and 10 taps along each side in a throwaway run that is not kept as a test. Real taps may be worse; the answer is then a
     * refusal ([NotABoxReason.SIDE_NOT_STRAIGHT]), not a wrong box.
     *
     * Limits, all DEMONSTRATED on synthetic taps only:
     * - Passed as straight: a dent or a bulge whose taps all stay within this distance of the line and bend by less than
     *   3 degrees (0.5 mm at 20 px per mm in a 4000 px picture), and a tap kept as a vertex that bends outward and is within
     *   this distance. Where nothing was tapped nothing is known: a side with a tap at each end only is taken to be straight.
     * - **Not caught next to a rounded corner.** This limit holds between the two ends of a side as the box reading finds
     *   them. The rounding tolerances ([ROUNDING_ENDS_TOLERANCE_PERCENT], [ROUNDING_TAP_TOLERANCE_PERCENT]) are wider, about
     *   30 px for a 10 mm radius at 20 px per mm, so an outward peak tapped just before a rounding and farther than this
     *   limit from the side can be read as the start of a larger rounding (the true end of the side is then one of its taps
     *   or is left out as on a straight line). The outline is then a box and the radius estimated at that corner is too
     *   large by up to about that tolerance: a tap 60 px before the rounding and 20 px out gave 11.55 mm for a 10 mm corner,
     *   80 px before and 30 px out gave 12.65 mm (kept test; in the review of PR #131, 16 of 220 such tap sets). That radius
     *   is ESTIMATED with PLACEHOLDER uncertainty and is for the user to confirm, like every tapped radius.
     * - **Honest boxes refused.** The bend-outward rule for a vertex inside a run has no tolerance. Two taps on one side
     *   within about 100 px of each other, or a side tap that close to a corner, can turn the outline inward by more than
     *   3 degrees through tap error alone, and the box is then refused as [NotABoxReason.SIDE_NOT_STRAIGHT] (the outline
     *   comes back as tapped; never a wrong box). In the review of PR #131 about 5 percent of sharp boxes and up to about
     *   9 percent of rounded boxes with 1 to 3 randomly placed side taps and up to 3 px of noise were refused this way;
     *   with evenly spaced taps, none.
     */
    public const val SIDE_STRAIGHTNESS_FRACTION: Double = 0.0025

    /** ASSUMED: two readings differ when a corner of one is farther than this fraction of the picture's longer side from every corner of the other. */
    public const val DIFFERENT_CORNER_FRACTION: Double = 0.005

    /**
     * How a rounded corner is tapped (settled here as ADR-0018 decision 8 asks): tap the two points where the straight sides end
     * and **at least one point on the rounding between them**. A sharp corner is one tap.
     *
     * Two taps at a corner with nothing between them are a straight cut (a chamfer), not a rounding: the taps do not say the edge
     * is curved, so no radius is made from them. Such an outline is [BoxShape.NotABox] with
     * [NotABoxReason.CORNER_NOT_A_ROUNDING] and is kept as tapped. The same answer is given when the taps between the two ends
     * are farther from a quarter circle that touches both sides than [ROUNDING_ENDS_TOLERANCE_PERCENT] and
     * [ROUNDING_TAP_TOLERANCE_PERCENT] allow. Those two are wide, so passing them does not by itself make a corner a rounding
     * (see the one-curve check below).
     *
     * Which edges are the straight sides is not taken from the longest edge (on a box with large rounding a chord of the rounding
     * can be the longest edge). Every edge direction is tried, and a reading of the outline counts only if each of its corners is
     * one tap or passes the rounding test above. Of the readings that are rectangles, the one whose corner taps lie closest, in
     * pixels, to quarter circles is used. A box whose rounding takes up most of each side is close to a circle; its chords then
     * also pass as the "sides" of a box turned on its corner, and the taps fit that reading worse. When a reading with other
     * corners fits about as well ([AMBIGUOUS_MISFIT_MARGIN_FRACTION]), the answer is [NotABoxReason.SIDES_UNCLEAR] and not a
     * guess.
     *
     * A straight edge between two taps does not show that the object's edge is straight there: any two neighbouring taps on a
     * curve are joined by one. With the loose rounding tolerances above, the middle chord of a half circle can pass as a side
     * with a rounding at each end, and four chords of an oval as the sides of a box turned on its corner. So a reading is
     * dropped when **one curve lies at least as close to the taps as the reading does**, both in pixels, largest distance:
     * - a side with a rounding at each end, when one circle fitted to the taps of both roundings and the side is no farther
     *   from them than those two roundings are from their quarter circles (a half-round end, a stadium, a circle);
     * - a reading with all four corners rounded, when one ellipse fitted to all the taps is no farther from them than the
     *   roundings are from their quarter circles (an oval, a circle).
     * When no reading is left for that reason the answer is [NotABoxReason.ON_ONE_CURVE]. Taps placed exactly on a box are never
     * dropped by this (the box then fits exactly and the curve does not), and taps placed exactly on a half circle, a stadium
     * or an ellipse are never a box, however many there are. No new tolerance is involved. With tap error the two fits are
     * compared as they come, so a box whose straight part is short against its rounding, or whose roundings carry many closely
     * spaced taps, can come back as [NotABoxReason.ON_ONE_CURVE]: a refusal, not a wrong box. A curved end that is not part of
     * a circle (half an oval) on an otherwise straight-sided outline is not caught by the circle and can still pass the
     * rounding tolerances.
     *
     * A run of neighbouring edges in the side direction is tried both as one side and as its longest edge alone with the others
     * as part of the corners, so a first short chord of a rounding that happens to lie within [SIDE_DIRECTION_TOLERANCE_DEG] of
     * the side does not tilt the side.
     *
     * A side is a side only when it is straight: every tap made between its two ends, whether it was kept as a vertex or left
     * out of the vertices as bending too little, must lie within [SIDE_STRAIGHTNESS_FRACTION] of the line between those ends,
     * and a vertex inside a run must bend outward (the outline stays convex there). This also holds for an outline of four
     * vertices. A dent or a peak tapped farther than that from a side, between the ends of that side as this reading
     * finds them, is a corner the user put there and that reading is dropped; one that stays within that distance is not told
     * from tap error and is passed over. This is not a promise that every such tap makes the outline "not a box": an outward
     * peak just before a rounded corner can be taken into the rounding, and closely spaced honest taps can be refused. Both
     * limits are stated with numbers at [SIDE_STRAIGHTNESS_FRACTION]. When no reading is left and the one that covers most of the outline failed for this, the
     * answer is [NotABoxReason.SIDE_NOT_STRAIGHT].
     */
    public fun classify(outline: TapOutline): BoxShape {
        val v = outline.vertices; val n = v.size
        if (n == 4) {
            val box = BoxShape.Box(outline, v, listOf(0, 1, 2, 3), v.map { CornerTaps(it, it, emptyList()) })
            val fault = rectangleFault(box.corners) ?: if ((0 until 4).any { !straightBetween(outline, it, (it + 1) % 4) }) NotABoxReason.SIDE_NOT_STRAIGHT else null
            return fault?.let { BoxShape.NotABox(outline, it) } ?: box
        }
        val readings = (0 until n).flatMap { e -> listOfNotNull(candidate(outline, e, wholeRuns = true), candidate(outline, e, wholeRuns = false)) }
        if (readings.isEmpty()) return BoxShape.NotABox(outline, NotABoxReason.NOT_FOUR_STRAIGHT_SIDES)
        val withCorners = readings.filter { it.box != null }
        // Why the outline is not a box comes from the reading that got furthest.
        val longest = withCorners.maxByOrNull { it.sidesPx }
            ?: return BoxShape.NotABox(
                outline,
                when {
                    readings.any { it.onOneCurve } -> NotABoxReason.ON_ONE_CURVE
                    readings.maxByOrNull { it.sidesPx }?.bentSide == true -> NotABoxReason.SIDE_NOT_STRAIGHT
                    else -> NotABoxReason.CORNER_NOT_A_ROUNDING
                },
            )
        val rectangles = withCorners.filter { rectangleFault(it.box!!.corners) == null }
        if (rectangles.isEmpty()) return BoxShape.NotABox(outline, rectangleFault(longest.box!!.corners) ?: NotABoxReason.NOT_FOUR_STRAIGHT_SIDES)
        val best = rectangles.minWithOrNull(compareBy<Candidate> { it.misfitPx }.thenByDescending { it.sidesPx })!!
        val longSide = max(outline.imageWidth, outline.imageHeight)
        val rival = withCorners.any { other ->
            other.misfitPx - best.misfitPx <= AMBIGUOUS_MISFIT_MARGIN_FRACTION * longSide &&
                other.box!!.corners.any { c -> best.box!!.corners.none { dist(c, it) <= DIFFERENT_CORNER_FRACTION * longSide } }
        }
        return if (rival) BoxShape.NotABox(outline, NotABoxReason.SIDES_UNCLEAR) else best.box!!
    }

    /** Angle between two lines, 0 to 90 degrees. */
    private fun offLineDeg(a: Double, b: Double): Double { var d = abs(a - b) % 180.0; if (d > 90.0) d = 180.0 - d; return d }

    /** True when every tap made between the two vertices is within [SIDE_STRAIGHTNESS_FRACTION] of the line through them. */
    private fun straightBetween(outline: TapOutline, fromVertex: Int, toVertex: Int): Boolean {
        val a = outline.vertices[fromVertex]; val b = outline.vertices[toVertex]; val chord = dist(a, b)
        val limit = SIDE_STRAIGHTNESS_FRACTION * max(outline.imageWidth, outline.imageHeight)
        return outline.tapsBetween(fromVertex, toVertex).all { chord > 0.0 && abs(cross(a, b, it)) / chord <= limit }
    }

    private fun rectangleFault(c: List<TapPoint>): NotABoxReason? {
        for (i in 0 until 4) {
            val p = c[(i + 3) % 4]; val q = c[i]; val r = c[(i + 1) % 4]
            if (cross(p, q, r) <= 0) return NotABoxReason.NOT_FOUR_STRAIGHT_SIDES
            if (abs(bendDeg(p, q, r) - 90.0) > CORNER_ANGLE_TOLERANCE_DEG) return NotABoxReason.CORNERS_NOT_SQUARE
        }
        if ((TiltCheck.oppositeSidesPercent(c) ?: Double.MAX_VALUE) > OPPOSITE_SIDES_TOLERANCE_PERCENT) return NotABoxReason.OPPOSITE_SIDES_UNEQUAL
        return null
    }

    private class Side(val startVertex: Int, val endVertex: Int, val kind: Int, val longestEdge: Int, val lengthPx: Double)

    /**
     * One reading of the outline as four straight sides. [box] is null when a corner between two sides is not a rounding, or when
     * the taps lie on one curve at least as closely as on this reading ([onOneCurve]), or when a run of edges read as one side has
     * a vertex inside it that is a dent or is off the straight line ([bentSide]). [misfitPx] is the largest
     * [roundingMisfitPx] over the corners, 0 when every corner is one tap.
     */
    private class Candidate(val box: BoxShape.Box?, val sidesPx: Double, val misfitPx: Double = Double.MAX_VALUE, val onOneCurve: Boolean = false, val bentSide: Boolean = false)


    /**
     * The outline read with edge [baseEdge] lying along a side. Null when that does not give four sides that alternate in direction.
     * [wholeRuns]: a run of neighbouring edges in a side direction is one side from its first vertex to its last; otherwise only the
     * run's longest edge is the side and the rest belong to the corners.
     */
    private fun candidate(outline: TapOutline, baseEdge: Int, wholeRuns: Boolean): Candidate? {
        val v = outline.vertices; val n = v.size
        fun direction(e: Int) = atan2(outline.edgeEnd(e).y - outline.edgeStart(e).y, outline.edgeEnd(e).x - outline.edgeStart(e).x) * 180 / PI
        val base = direction(baseEdge)
        // 0: along the base edge, 1: square to it, 2: part of a corner.
        val kind = IntArray(n) { val d = offLineDeg(direction(it), base); if (d <= SIDE_DIRECTION_TOLERANCE_DEG) 0 else if (90.0 - d <= SIDE_DIRECTION_TOLERANCE_DEG) 1 else 2 }
        val first = (0 until n).firstOrNull { kind[it] != 2 && kind[(it + n - 1) % n] != kind[it] } ?: return null
        val sides = ArrayList<Side>()
        var bent = false
        var i = 0
        while (i < n) {
            val e = (first + i) % n
            if (kind[e] == 2) { i++; continue }
            var len = 1
            while (i + len < n && kind[(first + i + len) % n] == kind[e]) len++
            val run = (0 until len).map { (e + it) % n }
            val longest = run.maxByOrNull { outline.edgeLengthPx(it) } ?: e
            // A vertex inside the run is passed over only when it is no dent; every tap between the side's ends must be on the line within tap error.
            if (wholeRuns) for (m in 1 until len) if (cross(v[(e + m + n - 1) % n], v[(e + m) % n], v[(e + m + 1) % n]) <= 0) bent = true
            if (!(if (wholeRuns) straightBetween(outline, e, (e + len) % n) else straightBetween(outline, longest, (longest + 1) % n))) bent = true
            sides += if (wholeRuns) Side(e, (e + len) % n, kind[e], longest, run.sumOf { outline.edgeLengthPx(it) })
            else Side(longest, (longest + 1) % n, kind[e], longest, outline.edgeLengthPx(longest))
            i += len
        }
        if (sides.size != 4 || (0 until 4).any { sides[it].kind == sides[(it + 1) % 4].kind }) return null
        val sidesPx = sides.sumOf { it.lengthPx }
        if (bent) return Candidate(null, sidesPx, bentSide = true)
        val corners = ArrayList<TapPoint>(); val taps = ArrayList<CornerTaps>()
        var misfit = 0.0
        val cornerMisfit = DoubleArray(4)
        for (k in 0 until 4) {
            val before = sides[(k + 3) % 4]; val after = sides[k] // corner k is where side k - 1 meets side k
            val a0 = v[before.startVertex]; val a1 = v[before.endVertex]; val b0 = v[after.startVertex]; val b1 = v[after.endVertex]
            val corner = lineIntersection(a0, a1, b0, b1) ?: return null
            // The corner must lie beyond the end of the side before it and before the start of the side after it.
            if (dot(a0, a1, corner) < -1e-6 || dot(b1, b0, corner) < -1e-6) return null
            val arc = ArrayList<TapPoint>()
            var j = before.endVertex
            while (j != after.startVertex) {
                if (cross(v[(j + n - 1) % n], v[j], v[(j + 1) % n]) <= 0) return Candidate(null, sidesPx) // a rounding only bulges outward
                j = (j + 1) % n; if (j != after.startVertex) arc += v[j]
            }
            if (before.endVertex != after.startVertex) {
                if (cross(v[(j + n - 1) % n], v[j], v[(j + 1) % n]) <= 0) return Candidate(null, sidesPx)
                cornerMisfit[k] = roundingMisfitPx(corner, a1, b0, arc) ?: return Candidate(null, sidesPx)
                misfit = max(misfit, cornerMisfit[k])
            }
            corners += corner; taps += CornerTaps(a1, b0, arc)
        }
        // Do the taps show straight sides, or does one curve explain them at least as well?
        for (k in 0 until 4) {
            val next = (k + 1) % 4
            if (!taps[k].rounded || !taps[next].rounded) continue
            // Side k with the rounding at each end of it: from the end of side k - 1 to the start of side k + 1.
            val points = ArrayList<TapPoint>()
            var j = sides[(k + 3) % 4].endVertex
            while (true) { points += v[j]; if (j == sides[next].startVertex) break; j = (j + 1) % n }
            val circle = CurveFit.circleMisfitPx(points) ?: continue
            if (circle <= max(cornerMisfit[k], cornerMisfit[next])) return Candidate(null, sidesPx, onOneCurve = true)
        }
        if (taps.all { it.rounded }) {
            val ellipse = CurveFit.ellipseMisfitPx(v)
            if (ellipse != null && ellipse <= misfit) return Candidate(null, sidesPx, onOneCurve = true)
        }
        return Candidate(BoxShape.Box(outline, corners, sides.map { it.longestEdge }, taps), sidesPx, misfit)
    }

    /**
     * How far the taps from [endIn] over [arc] to [endOut] are from a quarter circle touching both sides that meet at [corner], in
     * pixels: the larger of half the difference of the two end distances and the largest distance of a rounding tap from the circle. Null when they cannot be a rounding: beyond the two tolerances, or no tap on the rounding at all (the two
     * ends are then joined by a straight line and nothing says it is curved).
     */
    private fun roundingMisfitPx(corner: TapPoint, endIn: TapPoint, endOut: TapPoint, arc: List<TapPoint>): Double? {
        if (arc.isEmpty()) return null
        val a = dist(corner, endIn); val b = dist(corner, endOut)
        if (a <= 0.0 || b <= 0.0 || percentDifference(a, b) > ROUNDING_ENDS_TOLERANCE_PERCENT) return null
        val r = (a + b) / 2
        val centre = TapPoint(endIn.x + endOut.x - corner.x, endIn.y + endOut.y - corner.y)
        val offCircle = arc.maxOf { abs(dist(it, centre) - r) }
        if (offCircle > r * ROUNDING_TAP_TOLERANCE_PERCENT / 100) return null
        return max(offCircle, abs(a - b) / 2)
    }

    /** (b - a) . (p - b): positive when p lies beyond b on the line from a. */
    private fun dot(a: TapPoint, b: TapPoint, p: TapPoint) = (b.x - a.x) * (p.x - b.x) + (b.y - a.y) * (p.y - b.y)

    private fun lineIntersection(a0: TapPoint, a1: TapPoint, b0: TapPoint, b1: TapPoint): TapPoint? {
        val dax = a1.x - a0.x; val day = a1.y - a0.y; val dbx = b1.x - b0.x; val dby = b1.y - b0.y
        val den = dax * dby - day * dbx
        if (abs(den) < 1e-9 * (abs(dax) + abs(day)) * (abs(dbx) + abs(dby))) return null
        val t = ((b0.x - a0.x) * dby - (b0.y - a0.y) * dbx) / den
        return TapPoint(a0.x + t * dax, a0.y + t * day)
    }
}

/** Where the box's corner radius came from. The three cases are different kinds of knowledge and are kept apart. */
public sealed interface CornerRadius {
    public val valueMm: Double
    public val valueClass: ValueClass
    public val basis: String

    /**
     * From the taps at the ends of the straight sides and on the rounding. ESTIMATED, PLACEHOLDER uncertainty.
     *
     * [estimate] is one number, the mean over the corners tapped as a rounding, because the case generator takes one radius. It is
     * evidence only for those corners. A corner tapped as one point was tapped as sharp: [perCornerMm] is null there, and using
     * [valueMm] on such a corner is an assumption the taps do not support (the basis text says so when [sharpCorners] is not 0).
     */
    public data class FromArcTaps(
        val estimate: TapEstimate,
        /** How many of the four corners were tapped as a rounding. The others were tapped as one point and say nothing. */
        val cornersUsed: Int,
        /** Largest minus smallest per-corner radius, mm; 0 with one corner. Large means the corners disagree. */
        val spreadMm: Double,
        /** The radius at each corner of the box, mm, in corner order; null where the corner was tapped as one point (sharp). */
        val perCornerMm: List<Double?>,
    ) : CornerRadius {
        /** How many corners were tapped as one point. Not 0 means the outline as tapped has both sharp and rounded corners. */
        public val sharpCorners: Int get() = perCornerMm.count { it == null }

        override val valueMm: Double get() = estimate.valueMm
        override val valueClass: ValueClass get() = ValueClass.ESTIMATED
        override val basis: String get() = estimate.basis
    }

    /**
     * From the automatic outline fit ([PhoneOutline]) on the straightened picture. A detection: it stays [Confirmation.PROPOSED]
     * until the user accepts it (ADR-0018 decision 2); nothing detected is applied silently. Its PLACEHOLDER uncertainty is the
     * detection's own ([detectionPlaceholder], model "outline-detect-0"), not the tap error: this value was not tapped.
     */
    public data class FromPictureDetection(
        val estimate: TapEstimate,
        /** False when the detector's two estimators disagree by more than 40 percent: show the radius as unsure. */
        val estimatorsAgree: Boolean,
    ) : CornerRadius {
        override val valueMm: Double get() = estimate.valueMm
        override val valueClass: ValueClass get() = ValueClass.ESTIMATED
        override val basis: String get() = estimate.basis
        public val confirmation: Confirmation get() = Confirmation.PROPOSED
    }

    /** No rounding was tapped and none was detected: a default, value class ASSUMED, for the user to change or type. */
    public data class AssumedDefault(override val valueMm: Double = DEFAULT_MM) : CornerRadius {
        override val valueClass: ValueClass get() = ValueClass.ASSUMED
        override val basis: String get() = "ASSUMED default of ${two(valueMm)} mm (corners as tapped: sharp); no rounding was tapped and none was detected; not estimated and not measured"
    }

    public companion object {
        /** Sharp corners, exactly as tapped. Chosen because it invents no number. */
        public const val DEFAULT_MM: Double = 0.0
    }
}

/**
 * A box from taps and two confirmed caliper readings. [length] and [width] **are the readings**, passed through unchanged with their
 * own provenance (ADR-0018 decision 5): the taps do not estimate them. What the taps give is [cornerRadius] and the positions in
 * [outlineMm] and [cornersMm], all ESTIMATED with PLACEHOLDER [uncertainty]. Frame: origin at the box's centre, x along [length],
 * y along [width] (down in the straightened view).
 */
public class BoxEstimate internal constructor(
    public val box: BoxShape.Box,
    public val length: CaliperReading,
    public val width: CaliperReading,
    /** 0 when [length] runs along sides 0 and 2 of [box], 1 when along sides 1 and 3. */
    public val lengthAlongSide: Int,
    public val tilt: TiltCheck,
    /** How far the taps and the two readings disagreed before the corners were fitted to both; says whether a notice is needed. */
    public val adjustment: OutlineAdjustment,
    public val cornerRadius: CornerRadius,
    /** Every outline vertex in the box frame. */
    public val outlineMm: List<PointMm>,
    public val cornersMm: List<PointMm>,
    public val uncertainty: Uncertainty,
    public val basis: String,
    /** The straightened picture, when a picture was given. Its [PhoneFrame.pxPerMm] is an output resolution, not a measurement. */
    public val frame: PhoneFrame?,
    private val rect: Rectification,
) {
    /** Value class of everything tap-derived in this estimate. The two readings keep their own. */
    public val valueClass: ValueClass get() = ValueClass.ESTIMATED

    /**
     * Any point of the tapped picture in the box frame, through the same straightening as [outlineMm] and [cornersMm]. Only a point
     * in the plane of the four corners is placed correctly. ESTIMATED with the PLACEHOLDER [uncertainty], never a measurement.
     */
    public fun toMm(p: TapPoint): PointMm = rect.toMm(p)
}

/** A grey picture, row-major, 0..255. Held in memory only; nothing here stores it (ADR-0018 decision 6). */
public class GrayPicture(public val gray: ByteArray, public val width: Int, public val height: Int)

public object BoxFromTaps {
    /**
     * [firstSide] is the box's overall outside size along sides 0 and 2 of [box], [secondSide] along sides 1 and 3. Both must be
     * confirmed caliper readings and two different measurements (one reading given for both sides, compared by its id, is not a
     * second reading, however square the box looks); otherwise the answer is [TapScaleResult.NeedsReading] naming the side, never
     * a size. The tilt check
     * on the raw corners runs before any straightening. It refuses when opposite sides differ beyond their gate, or when the
     * readings and the taps disagree by more than [OutlineAdjustment.MAX_PERCENT]; a smaller disagreement is fitted to both
     * readings and reported in [BoxEstimate.adjustment] (owner decision, 2026-12-19: the readings win over the taps). With a [picture] (which must be the one that
     * was tapped) the straightened view is made as [PhoneFrame.fromCorners] makes it. There is no straightened view
     * ([BoxEstimate.frame] is null, and so no radius is detected from it) when the picture is not the size of the outline's or
     * [outputPxPerMm] is not a finite number above zero or asks for more than [PhoneFrame.MAX_OUTPUT_PIXELS] pixels.
     *
     * [box] must be what [BoxFit.classify] gives for its outline. Anything else (a copy with other corners, sides or corner
     * taps) is refused with [ScaleRefusal.NOT_A_CLASSIFIED_BOX]: nothing is computed from a box that was not checked.
     *
     * Corner radius: from taps on the rounding when at least one corner has them (see [CornerRadius.FromArcTaps] for a box with
     * both sharp and rounded corners); otherwise, with a picture, proposed from the
     * automatic outline fit on the straightened view; otherwise an ASSUMED default.
     */
    public fun estimate(box: BoxShape.Box, firstSide: CaliperReading?, secondSide: CaliperReading?, picture: GrayPicture? = null, outputPxPerMm: Double = 4.0): TapScaleResult<BoxEstimate> {
        val o = box.outline
        if (BoxFit.classify(o) != box) {
            return TapScaleResult.Refused(ScaleRefusal.NOT_A_CLASSIFIED_BOX, "This is not the box that was found in the tapped outline. Check the outline again before measuring.")
        }
        fun wanted(side: Int): ReadingWanted { val e = box.sideEdges[side]; return ReadingWanted(e, (e + 1) % o.edgeCount, e, true) }
        val rect = when (val r = Rectification.of(box.corners, firstSide, secondSide, wanted(0), wanted(1), "the outside of the box along edge ${box.sideEdges[0] + 1}", "the outside of the box along edge ${box.sideEdges[1] + 1}")) {
            is TapScaleResult.NeedsReading -> return r
            is TapScaleResult.Refused -> return r
            is TapScaleResult.Ok -> r.value
        }
        firstSide!!; secondSide!!
        val lengthFirst = firstSide.valueMm >= secondSide.valueMm
        val length = if (lengthFirst) firstSide else secondSide; val width = if (lengthFirst) secondSide else firstSide
        val uncertainty = tapPlaceholder(rect.tilt.pxPerMm)
        val readings = "confirmed reading ${length.id} (${two(length.valueMm)} mm) by confirmed reading ${width.id} (${two(width.valueMm)} mm)"
        val basis = "ESTIMATED from ${o.vertices.size} taps on a photo, not measured; four corners straightened onto $readings; " +
            "tilt check on the raw taps: opposite sides ${one(rect.tilt.oppositeSidesPercent)} %, two scales ${one(rect.tilt.twoScalesPercent)} %; " + adjustedNote(rect.tilt) + "PLACEHOLDER uncertainty"

        val frame = if (picture != null && picture.width == o.imageWidth && picture.height == o.imageHeight && picture.gray.size == picture.width * picture.height) {
            PhoneFrame.straightenOrdered(picture.gray, picture.width, picture.height, rect.ordered.map { it.x to it.y }, rect.longMm, rect.shortMm, outputPxPerMm)
        } else null

        val eachCorner = box.cornerTaps.mapIndexed { k, t -> if (t.rounded) radiusAt(rect, box.corners[k], t) else null }
        val perCorner = eachCorner.filterNotNull()
        val sharp = eachCorner.size - perCorner.size
        val radius: CornerRadius = when {
            perCorner.isNotEmpty() -> CornerRadius.FromArcTaps(
                TapEstimate(
                    perCorner.average(), uncertainty,
                    "ESTIMATED from taps where the straight sides end and on the rounding at ${perCorner.size} of 4 corners, not measured; scale from $readings; " +
                        (if (sharp == 0) "one radius, the mean over the corners" else "one radius, the mean over those corners; the other $sharp were tapped as one point (sharp), so using this radius on them is ASSUMED and not shown by the taps") +
                        "; PLACEHOLDER uncertainty",
                ),
                perCorner.size, perCorner.max() - perCorner.min(), eachCorner,
            )
            frame != null -> PhoneOutline.fit(frame.gray, frame.width, frame.height)?.takeIf { !it.touchesBorder }?.let {
                CornerRadius.FromPictureDetection(
                    TapEstimate(
                        it.cornerRadiusPx / frame.pxPerMm, detectionPlaceholder(frame.pxPerMm),
                        "ESTIMATED by automatic outline detection in the straightened picture, not tapped and not measured; PROPOSED until accepted; scale from $readings; " +
                            "PLACEHOLDER uncertainty for the detection (an assumed outline error, not the tap error)",
                    ),
                    it.radiusEstimatesAgree,
                )
            } ?: CornerRadius.AssumedDefault()
            else -> CornerRadius.AssumedDefault()
        }
        return TapScaleResult.Ok(
            BoxEstimate(box, length, width, if (lengthFirst) 0 else 1, rect.tilt, rect.adjustment, radius, o.vertices.map { rect.toMm(it) }, box.corners.map { rect.toMm(it) }, uncertainty, basis, frame, rect),
        )
    }

    /**
     * Radius at one rounded corner, in the straightened frame where the corner is a right angle: the two distances from the corner
     * to the ends of the straight sides are each the radius, and each tap on the rounding lies one radius from the arc's centre.
     */
    private fun radiusAt(rect: Rectification, corner: TapPoint, t: CornerTaps): Double {
        val c = rect.toMm(corner); val a = rect.toMm(t.tangentIn); val b = rect.toMm(t.tangentOut)
        fun d(p: PointMm, q: PointMm) = sqrt((p.x - q.x) * (p.x - q.x) + (p.y - q.y) * (p.y - q.y))
        val centre = PointMm(a.x + b.x - c.x, a.y + b.y - c.y)
        val values = listOf(d(c, a), d(c, b)) + t.arcPoints.map { d(rect.toMm(it), centre) }
        return values.average()
    }
}
