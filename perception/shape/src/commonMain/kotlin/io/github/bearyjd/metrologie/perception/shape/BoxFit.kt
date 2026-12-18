package io.github.bearyjd.metrologie.perception.shape

import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.Uncertainty
import io.github.bearyjd.metrologie.core.model.ValueClass
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/** The taps at one corner of a box. A corner tapped as one point has [tangentIn] equal to [tangentOut] and no [arcPoints]. */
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
    OPPOSITE_SIDES_UNEQUAL("Opposite sides are not close to the same length. Either the object is not a box, or the photo was taken at a slant. The outline is kept as tapped."),
}

/** Whether a tapped outline is a box (a rectangle, corners sharp or rounded) seen from above. Pixels only; no size. */
public sealed interface BoxShape {
    public val outline: TapOutline

    /**
     * [corners]: the four corners clockwise on screen, in picture pixels. For a corner tapped as its rounding this is where the two
     * straight sides would meet, a point that was not tapped. Side k runs from corner k to corner k + 1. [sideEdges] gives, for each
     * side, the outline edge that lies along it. [cornerTaps] k holds the taps at corner k.
     */
    public data class Box(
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
     * ASSUMED: with more than four vertices, an edge within this many degrees of the longest edge's direction, or of the direction
     * square to it, is part of a straight side; every other edge is part of a corner's rounding. The first chord of an evenly
     * tapped quarter arc with k taps between its ends is 45 / (k + 1) degrees off the side, so up to four taps between the two
     * ends of a rounding are told apart from the side; with more, the first of them is read as the end of the side.
     */
    public const val SIDE_DIRECTION_TOLERANCE_DEG: Double = 8.0

    /**
     * How a rounded corner is tapped (settled here as ADR-0018 decision 8 asks): tap the two points where the straight sides end,
     * with any number of points on the rounding between them. A sharp corner is one tap.
     */
    public fun classify(outline: TapOutline): BoxShape {
        val v = outline.vertices; val n = v.size
        val box = if (n == 4) BoxShape.Box(outline, v, listOf(0, 1, 2, 3), v.map { CornerTaps(it, it, emptyList()) })
        else roundedCandidate(outline) ?: return BoxShape.NotABox(outline, NotABoxReason.NOT_FOUR_STRAIGHT_SIDES)
        val c = box.corners
        for (i in 0 until 4) {
            val p = c[(i + 3) % 4]; val q = c[i]; val r = c[(i + 1) % 4]
            if (cross(p, q, r) <= 0) return BoxShape.NotABox(outline, NotABoxReason.NOT_FOUR_STRAIGHT_SIDES)
            if (abs(bendDeg(p, q, r) - 90.0) > CORNER_ANGLE_TOLERANCE_DEG) return BoxShape.NotABox(outline, NotABoxReason.CORNERS_NOT_SQUARE)
        }
        if ((TiltCheck.oppositeSidesPercent(c) ?: Double.MAX_VALUE) > OPPOSITE_SIDES_TOLERANCE_PERCENT) return BoxShape.NotABox(outline, NotABoxReason.OPPOSITE_SIDES_UNEQUAL)
        return box
    }

    private class Side(val startVertex: Int, val endVertex: Int, val kind: Int, val longestEdge: Int)

    private fun roundedCandidate(outline: TapOutline): BoxShape.Box? {
        val v = outline.vertices; val n = v.size
        val longest = (0 until n).maxByOrNull { outline.edgeLengthPx(it) } ?: return null
        fun direction(e: Int) = atan2(outline.edgeEnd(e).y - outline.edgeStart(e).y, outline.edgeEnd(e).x - outline.edgeStart(e).x) * 180 / PI
        fun offLine(a: Double, b: Double): Double { var d = abs(a - b) % 180.0; if (d > 90.0) d = 180.0 - d; return d }
        val base = direction(longest)
        // 0: along the longest edge, 1: square to it, 2: part of a rounding.
        val kind = IntArray(n) { val d = offLine(direction(it), base); if (d <= SIDE_DIRECTION_TOLERANCE_DEG) 0 else if (90.0 - d <= SIDE_DIRECTION_TOLERANCE_DEG) 1 else 2 }
        val first = (0 until n).firstOrNull { kind[it] != 2 && kind[(it + n - 1) % n] != kind[it] } ?: return null
        val sides = ArrayList<Side>()
        var i = 0
        while (i < n) {
            val e = (first + i) % n
            if (kind[e] == 2) { i++; continue }
            var len = 1
            while (i + len < n && kind[(first + i + len) % n] == kind[e]) len++
            val run = (0 until len).map { (e + it) % n }
            sides += Side(e, (e + len) % n, kind[e], run.maxByOrNull { outline.edgeLengthPx(it) } ?: e)
            i += len
        }
        if (sides.size != 4 || (0 until 4).any { sides[it].kind == sides[(it + 1) % 4].kind }) return null
        val corners = ArrayList<TapPoint>(); val taps = ArrayList<CornerTaps>()
        for (k in 0 until 4) {
            val before = sides[(k + 3) % 4]; val after = sides[k] // corner k is where side k - 1 meets side k
            val a0 = v[before.startVertex]; val a1 = v[before.endVertex]; val b0 = v[after.startVertex]; val b1 = v[after.endVertex]
            val corner = lineIntersection(a0, a1, b0, b1) ?: return null
            // The corner must lie beyond the end of the side before it and before the start of the side after it.
            if (dot(a0, a1, corner) < -1e-6 || dot(b1, b0, corner) < -1e-6) return null
            val arc = ArrayList<TapPoint>()
            var j = before.endVertex
            while (j != after.startVertex) { j = (j + 1) % n; if (j != after.startVertex) arc += v[j] }
            corners += corner; taps += CornerTaps(a1, b0, arc)
        }
        return BoxShape.Box(outline, corners, sides.map { it.longestEdge }, taps)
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

    /** From the taps at the ends of the straight sides (and on the rounding). ESTIMATED, PLACEHOLDER uncertainty. */
    public data class FromArcTaps(
        val estimate: TapEstimate,
        /** How many of the four corners were tapped as a rounding. The others were tapped as one point and say nothing. */
        val cornersUsed: Int,
        /** Largest minus smallest per-corner radius, mm; 0 with one corner. Large means the corners disagree. */
        val spreadMm: Double,
    ) : CornerRadius {
        override val valueMm: Double get() = estimate.valueMm
        override val valueClass: ValueClass get() = ValueClass.ESTIMATED
        override val basis: String get() = estimate.basis
    }

    /**
     * From the automatic outline fit ([PhoneOutline]) on the straightened picture. A detection: it stays [Confirmation.PROPOSED]
     * until the user accepts it (ADR-0018 decision 2); nothing detected is applied silently.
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
    public val cornerRadius: CornerRadius,
    /** Every outline vertex in the box frame. */
    public val outlineMm: List<PointMm>,
    public val cornersMm: List<PointMm>,
    public val uncertainty: Uncertainty,
    public val basis: String,
    /** The straightened picture, when a picture was given. Its [PhoneFrame.pxPerMm] is an output resolution, not a measurement. */
    public val frame: PhoneFrame?,
) {
    /** Value class of everything tap-derived in this estimate. The two readings keep their own. */
    public val valueClass: ValueClass get() = ValueClass.ESTIMATED
}

/** A grey picture, row-major, 0..255. Held in memory only; nothing here stores it (ADR-0018 decision 6). */
public class GrayPicture(public val gray: ByteArray, public val width: Int, public val height: Int)

public object BoxFromTaps {
    /**
     * [firstSide] is the box's overall outside size along sides 0 and 2 of [box], [secondSide] along sides 1 and 3. Both must be
     * confirmed caliper readings; otherwise the answer is [TapScaleResult.NeedsReading] naming the side, never a size. The tilt check
     * on the raw corners runs before any straightening and refuses beyond its gates. With a [picture] (which must be the one that
     * was tapped) the straightened view is made as [PhoneFrame.fromCorners] makes it.
     *
     * Corner radius: from taps on the rounding when at least one corner has them; otherwise, with a picture, proposed from the
     * automatic outline fit on the straightened view; otherwise an ASSUMED default.
     */
    public fun estimate(box: BoxShape.Box, firstSide: CaliperReading?, secondSide: CaliperReading?, picture: GrayPicture? = null, outputPxPerMm: Double = 4.0): TapScaleResult<BoxEstimate> {
        val o = box.outline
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
            "tilt check on the raw taps: opposite sides ${one(rect.tilt.oppositeSidesPercent)} %, two scales ${one(rect.tilt.twoScalesPercent)} %; PLACEHOLDER uncertainty"

        val frame = if (picture != null && picture.width == o.imageWidth && picture.height == o.imageHeight && picture.gray.size == picture.width * picture.height && outputPxPerMm > 0) {
            PhoneFrame.straightenOrdered(picture.gray, picture.width, picture.height, rect.ordered.map { it.x to it.y }, rect.longMm, rect.shortMm, outputPxPerMm)
        } else null

        val perCorner = box.cornerTaps.mapIndexedNotNull { k, t -> if (t.rounded) radiusAt(rect, box.corners[k], t) else null }
        val radius: CornerRadius = when {
            perCorner.isNotEmpty() -> CornerRadius.FromArcTaps(
                TapEstimate(
                    perCorner.average(), uncertainty,
                    "ESTIMATED from taps where the straight sides end at ${perCorner.size} of 4 corners, not measured; scale from $readings; one radius for all corners; PLACEHOLDER uncertainty",
                ),
                perCorner.size, perCorner.max() - perCorner.min(),
            )
            frame != null -> PhoneOutline.fit(frame.gray, frame.width, frame.height)?.takeIf { !it.touchesBorder }?.let {
                CornerRadius.FromPictureDetection(
                    TapEstimate(
                        it.cornerRadiusPx / frame.pxPerMm, uncertainty,
                        "ESTIMATED by automatic outline detection in the straightened picture, not tapped and not measured; PROPOSED until accepted; scale from $readings; PLACEHOLDER uncertainty",
                    ),
                    it.radiusEstimatesAgree,
                )
            } ?: CornerRadius.AssumedDefault()
            else -> CornerRadius.AssumedDefault()
        }
        return TapScaleResult.Ok(
            BoxEstimate(box, length, width, if (lengthFirst) 0 else 1, rect.tilt, radius, o.vertices.map { rect.toMm(it) }, box.corners.map { rect.toMm(it) }, uncertainty, basis, frame),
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
