package io.github.bearyjd.metrologie.perception.shape

import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.Uncertainty
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.core.model.canBeMeasured
import io.github.bearyjd.metrologie.core.model.isAccepted
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A caliper reading as this module needs it: its id (for the basis text), its value and the two provenance axes that decide whether
 * it may set a scale. The reading itself lives in the session with its raw value; nothing here changes or re-labels it.
 */
public data class CaliperReading(val id: String, val valueMm: Double, val confirmation: Confirmation, val source: ValueSource) {
    /**
     * Only an accepted reading from the instrument or typed from it may set the scale (ADR-0015 item 1, ADR-0018 decision 4).
     * A proposed or rejected reading, a prior, a template default, a vision or depth value never does.
     */
    public val setsScale: Boolean get() = confirmation.isAccepted && source.canBeMeasured && valueMm.isFinite() && valueMm > 0
}

/** A position in the straightened plane, millimetres. ESTIMATED from taps; never a measurement. */
public data class PointMm(val x: Double, val y: Double)

/** One number in millimetres derived from taps. Its value class is fixed: a tap-derived value is never MEASURED (DATA_MODEL I-4). */
public data class TapEstimate(val valueMm: Double, val uncertainty: Uncertainty, val basis: String) {
    public val valueClass: ValueClass get() = ValueClass.ESTIMATED
}

/** What has to be measured, named so the UI can point at it. Vertex indices are into [TapOutline.vertices]. */
public data class ReadingWanted(
    val fromVertex: Int,
    val toVertex: Int,
    /** The outline edge this is, or the straight side it runs along; null when the two vertices are not neighbours. */
    val edge: Int?,
    /** True when the reading wanted is the object's overall outside size along that side, not the distance between the two points. */
    val overallSize: Boolean,
)

public enum class ScaleRefusal {
    NO_SUCH_EDGE,
    CHECK_ON_SAME_EDGE,
    CHECK_EDGE_TOO_PARALLEL,
    BAD_REFERENCE_CORNERS,
    OPPOSITE_SIDES_DIFFER,
    READINGS_AND_TAPS_DISAGREE,
    CANNOT_STRAIGHTEN,
    NOT_A_CLASSIFIED_BOX,
}

/** Result of anything that needs confirmed readings. There is no variant that carries a size without them. */
public sealed interface TapScaleResult<out T> {
    public data class Ok<T>(val value: T) : TapScaleResult<T>

    /** A reading is missing, not confirmed, or not from the caliper. No size is given. */
    public data class NeedsReading(val wanted: ReadingWanted, val message: String) : TapScaleResult<Nothing>

    /** [disagreementPercent] is the number that was over its gate, when the refusal is about one. */
    public data class Refused(val reason: ScaleRefusal, val message: String, val disagreementPercent: Double? = null, val tilt: TiltCheck? = null) : TapScaleResult<Nothing>
}

/**
 * The tilt check of ADR-0018 decision 4, computed on the raw corner taps before any straightening.
 *
 * [oppositeSidesPercent]: the larger of the two percent differences in pixel length between opposite sides (needs no reading).
 * [twoScalesPercent]: percent difference between pixels per millimetre along the first pair of sides and along the second pair.
 * A rectangle photographed from straight above gives zero for both, up to tap error and lens distortion.
 */
public data class TiltCheck(val oppositeSidesPercent: Double, val twoScalesPercent: Double, val pxPerMm: Double) {
    public val oppositeSidesOk: Boolean get() = oppositeSidesPercent <= MAX_OPPOSITE_SIDES_PERCENT
    public val twoScalesOk: Boolean get() = twoScalesPercent <= MAX_TWO_SCALES_PERCENT
    public val passes: Boolean get() = oppositeSidesOk && twoScalesOk

    public companion object {
        /**
         * ASSUMED gate for (b), 3 percent: the value of [PhoneFrame.MAX_SKEW_PERCENT] (itself a HYPOTHESIS), so the tap path is not
         * looser than the automatic-outline path. No data behind it; ADR-0018 leaves the gates open until the experiment has run.
         */
        public const val MAX_TWO_SCALES_PERCENT: Double = PhoneFrame.MAX_SKEW_PERCENT

        /** ASSUMED gate for (a), 3 percent: the same number for want of data. Whether taps on a real photo can meet it is UNVERIFIED. */
        public const val MAX_OPPOSITE_SIDES_PERCENT: Double = 3.0

        /** Number (a) alone; null unless [corners] are four points with a finite length above zero between each two neighbours. */
        public fun oppositeSidesPercent(corners: List<TapPoint>): Double? {
            if (corners.size != 4) return null
            val s = DoubleArray(4) { dist(corners[it], corners[(it + 1) % 4]) }
            if (s.any { !(it > 0 && it.isFinite()) }) return null
            return max(percentDifference(s[0], s[2]), percentDifference(s[1], s[3]))
        }

        /**
         * [corners] in order round the quadrilateral; [firstSideMm] is the confirmed size along sides 0 and 2, [secondSideMm] along
         * sides 1 and 3. Null unless there are four corners with a finite length above zero between each two neighbours and both
         * sizes are positive: four points on one spot have no tilt to report, not a tilt of "not a number".
         */
        public fun onRawTaps(corners: List<TapPoint>, firstSideMm: Double, secondSideMm: Double): TiltCheck? {
            if (corners.size != 4 || !(firstSideMm > 0 && secondSideMm > 0 && firstSideMm.isFinite() && secondSideMm.isFinite())) return null
            val s = DoubleArray(4) { dist(corners[it], corners[(it + 1) % 4]) }
            if (s.any { !(it > 0 && it.isFinite()) }) return null
            val scaleFirst = (s[0] + s[2]) / 2 / firstSideMm; val scaleSecond = (s[1] + s[3]) / 2 / secondSideMm
            return TiltCheck(max(percentDifference(s[0], s[2]), percentDifference(s[1], s[3])), percentDifference(scaleFirst, scaleSecond), sqrt(scaleFirst * scaleSecond))
        }
    }
}

/**
 * An outline in millimetres. ESTIMATED with PLACEHOLDER uncertainty; [basis] names the readings that set and checked the scale.
 * Axes: x to the right and y down as in the straightened view; where the origin is, is said in [basis].
 */
public data class ScaledOutline(
    val verticesMm: List<PointMm>,
    val uncertainty: Uncertainty,
    val basis: String,
    /** Ids of the confirmed readings used, scale first. */
    val readingIds: List<String>,
    /** Straight-above path: how far the check reading was from the tapped length, percent. Null on the four-corner path. */
    val checkDisagreementPercent: Double?,
    /** Four-corner path: the tilt check on the raw reference taps. Null on the straight-above path. */
    val tilt: TiltCheck?,
    /** True when the photo was ASSUMED to be from straight above because nothing in the taps could straighten it. */
    val straightAboveAssumed: Boolean,
) {
    public val valueClass: ValueClass get() = ValueClass.ESTIMATED
}

/**
 * Millimetres for a general polygon outline. **Proposed, not accepted:** ADR-0018 decision 9 leaves the scale rule for a
 * non-rectangular outline open. Two paths are offered so a later step can try them; neither is tested on a real photo.
 */
public object OutlineScale {
    /** ASSUMED gate, 3 percent, the same number as the box's two-scales gate; no data behind it. */
    public const val MAX_CHECK_DISAGREEMENT_PERCENT: Double = 3.0

    /** ASSUMED: a check edge closer than this to the direction of the scale edge is refused, because a tilt about that direction would not show in it. */
    public const val MIN_CHECK_ANGLE_DEG: Double = 30.0

    /** The longest edge: a tap error is the smallest share of it. */
    public fun suggestScaleEdge(outline: TapOutline): Int = (0 until outline.edgeCount).maxByOrNull { outline.edgeLengthPx(it) } ?: 0

    /** The edge that is long and as square to [scaleEdge] as possible; null when no edge is far enough from its direction. */
    public fun suggestCheckEdge(outline: TapOutline, scaleEdge: Int): Int? =
        (0 until outline.edgeCount).filter { it != scaleEdge && sinBetween(outline, scaleEdge, it) >= sin(MIN_CHECK_ANGLE_DEG * PI / 180) }
            .maxByOrNull { outline.edgeLengthPx(it) * sinBetween(outline, scaleEdge, it) }

    /**
     * One confirmed reading on [scaleEdge] sets millimetres per pixel; a second confirmed reading on [checkEdge] is only compared
     * with it and never averaged in. The photo is ASSUMED to be from straight above: that cannot be tested for an unknown shape, and
     * the check only catches a tilt or a wrong reading large enough to show between these two edges. Disagreement above
     * [MAX_CHECK_DISAGREEMENT_PERCENT] refuses. The origin of the result is the centre of the outline's bounding box.
     *
     * With [checkEdge] null an edge is suggested ([suggestCheckEdge]) and the answer is [TapScaleResult.NeedsReading] naming it.
     * A [checkReading] given without its [checkEdge] is **not used**: nothing says which edge it was taken on, so it cannot
     * check anything; the [TapScaleResult.NeedsReading] message then says so. The two readings must be two different
     * measurements ([sameMeasurement]): the scale reading given again as the check reading would check nothing and is answered
     * with [TapScaleResult.NeedsReading] for the check edge.
     */
    public fun fromStraightAbove(outline: TapOutline, scaleEdge: Int, scaleReading: CaliperReading?, checkEdge: Int?, checkReading: CaliperReading?): TapScaleResult<ScaledOutline> {
        val n = outline.edgeCount
        if (scaleEdge !in 0 until n || (checkEdge != null && checkEdge !in 0 until n)) return TapScaleResult.Refused(ScaleRefusal.NO_SUCH_EDGE, "That edge is not part of the outline.")
        needs(scaleReading, edgeWanted(outline, scaleEdge), "edge ${scaleEdge + 1}")?.let { return it }
        val check = checkEdge ?: suggestCheckEdge(outline, scaleEdge)
            ?: return TapScaleResult.Refused(ScaleRefusal.CHECK_EDGE_TOO_PARALLEL, "No other edge is far enough from the direction of edge ${scaleEdge + 1} to check the scale.")
        if (check == scaleEdge) return TapScaleResult.Refused(ScaleRefusal.CHECK_ON_SAME_EDGE, "The second reading must be on a different edge from the first.")
        if (sinBetween(outline, scaleEdge, check) < sin(MIN_CHECK_ANGLE_DEG * PI / 180)) {
            return TapScaleResult.Refused(ScaleRefusal.CHECK_EDGE_TOO_PARALLEL, "Edge ${check + 1} runs almost the same way as edge ${scaleEdge + 1}, so it cannot check the scale. Pick an edge that goes across.")
        }
        if (checkEdge == null && checkReading != null) {
            return TapScaleResult.NeedsReading(
                edgeWanted(outline, check),
                "A second reading was given without saying which edge it was taken on, so it was not used. Measure edge ${check + 1} with the caliper, or say which edge that reading belongs to.",
            )
        }
        needs(checkReading, edgeWanted(outline, check), "edge ${check + 1}")?.let { return it }
        scaleReading!!; checkReading!!
        if (sameMeasurement(scaleReading, checkReading)) {
            return TapScaleResult.NeedsReading(
                edgeWanted(outline, check),
                "The reading for edge ${check + 1} is the same measurement as the one for edge ${scaleEdge + 1} (reading ${scaleReading.id}), so it checks nothing. Measure edge ${check + 1} with the caliper as a reading of its own.",
            )
        }
        val mmPerPx = scaleReading.valueMm / outline.edgeLengthPx(scaleEdge)
        val disagreement = abs(outline.edgeLengthPx(check) * mmPerPx - checkReading.valueMm) / checkReading.valueMm * 100
        if (disagreement > MAX_CHECK_DISAGREEMENT_PERCENT) {
            return TapScaleResult.Refused(
                ScaleRefusal.READINGS_AND_TAPS_DISAGREE,
                "The two readings disagree with the tapped outline by ${one(disagreement)} % (limit ${one(MAX_CHECK_DISAGREEMENT_PERCENT)} %). " +
                    "A point may be off, a reading may belong to another edge, or the photo was not taken from straight above. Check the points and the readings, or retake the photo.",
                disagreement,
            )
        }
        val xs = outline.vertices.map { it.x }; val ys = outline.vertices.map { it.y }
        val cx = (xs.min() + xs.max()) / 2; val cy = (ys.min() + ys.max()) / 2
        val basis = "ESTIMATED from ${outline.vertices.size} taps on a photo, not measured; scale from confirmed reading ${scaleReading.id} (${two(scaleReading.valueMm)} mm) on edge ${scaleEdge + 1}; " +
            "checked against confirmed reading ${checkReading.id} (${two(checkReading.valueMm)} mm) on edge ${check + 1}, disagreement ${one(disagreement)} %; " +
            "photo ASSUMED taken from straight above (not tested); origin at the centre of the outline; PLACEHOLDER uncertainty; " +
            "polygon scale rule is Proposed in ADR-0018, not accepted"
        return TapScaleResult.Ok(
            ScaledOutline(outline.vertices.map { PointMm((it.x - cx) * mmPerPx, (it.y - cy) * mmPerPx) }, tapPlaceholder(1 / mmPerPx), basis, listOf(scaleReading.id, checkReading.id), disagreement, null, true),
        )
    }

    /**
     * Straightens a polygon from four of its vertices that the user states are the corners of a true rectangle. Those four
     * [referenceVertices] (indices into [TapOutline.vertices], in outline order) are mapped onto a rectangle of the two confirmed
     * sizes by a homography, after the tilt check on the raw taps; **every other vertex is mapped through the same homography**.
     * [firstSide] is the size from reference corner 0 to 1 (and 2 to 3), [secondSide] from 1 to 2 (and 3 to 0). Only points in the
     * plane of the four corners are placed correctly. Origin: the centre of the rectangle, x along its longer reading.
     */
    public fun fromReferenceRectangle(outline: TapOutline, referenceVertices: List<Int>, firstSide: CaliperReading?, secondSide: CaliperReading?): TapScaleResult<ScaledOutline> {
        val n = outline.vertices.size
        val ok = referenceVertices.size == 4 && referenceVertices.all { it in 0 until n } && referenceVertices.toSet().size == 4 &&
            (0 until 4).count { referenceVertices[(it + 1) % 4] < referenceVertices[it] } == 1 // in outline order, starting anywhere
        if (!ok) return TapScaleResult.Refused(ScaleRefusal.BAD_REFERENCE_CORNERS, "Pick four different corners of the outline, in the order they come round it.")
        val corners = referenceVertices.map { outline.vertices[it] }
        fun wanted(k: Int): ReadingWanted {
            val a = referenceVertices[k]; val b = referenceVertices[(k + 1) % 4]
            return ReadingWanted(a, b, if (b == (a + 1) % n) a else null, false)
        }
        return when (val r = Rectification.of(corners, firstSide, secondSide, wanted(0), wanted(1), "from corner ${referenceVertices[0] + 1} to corner ${referenceVertices[1] + 1}", "from corner ${referenceVertices[1] + 1} to corner ${referenceVertices[2] + 1}")) {
            is TapScaleResult.NeedsReading -> r
            is TapScaleResult.Refused -> r
            is TapScaleResult.Ok -> {
                val rect = r.value
                val basis = "ESTIMATED from ${outline.vertices.size} taps on a photo, not measured; straightened from four reference corners (${referenceVertices.joinToString { (it + 1).toString() }}) " +
                    "stated to be a rectangle of confirmed reading ${firstSide!!.id} (${two(firstSide.valueMm)} mm) by confirmed reading ${secondSide!!.id} (${two(secondSide.valueMm)} mm); " +
                    "the other points mapped through the same homography; tilt check on the raw taps: opposite sides ${one(rect.tilt.oppositeSidesPercent)} %, two scales ${one(rect.tilt.twoScalesPercent)} %; " +
                    "origin at the centre of the rectangle; PLACEHOLDER uncertainty; polygon rule is Proposed in ADR-0018, not accepted"
                TapScaleResult.Ok(ScaledOutline(outline.vertices.map { rect.toMm(it) }, tapPlaceholder(rect.tilt.pxPerMm), basis, listOf(firstSide.id, secondSide.id), null, rect.tilt, false))
            }
        }
    }

    private fun edgeWanted(outline: TapOutline, edge: Int) = ReadingWanted(edge, (edge + 1) % outline.edgeCount, edge, false)

    private fun sinBetween(o: TapOutline, a: Int, b: Int): Double {
        val ax = o.edgeEnd(a).x - o.edgeStart(a).x; val ay = o.edgeEnd(a).y - o.edgeStart(a).y
        val bx = o.edgeEnd(b).x - o.edgeStart(b).x; val by = o.edgeEnd(b).y - o.edgeStart(b).y
        return abs(ax * by - ay * bx) / (sqrt(ax * ax + ay * ay) * sqrt(bx * bx + by * by))
    }
}

/**
 * Four corner taps mapped onto a rectangle of two confirmed sizes (ADR-0018 decision 4). Both readings are inputs of the mapping;
 * the tilt check on the raw taps runs first and refuses beyond its gates. Millimetre frame as [PhoneFrame]: origin at the centre,
 * x along the longer reading, y along the shorter (down in the straightened view), not mirrored.
 */
internal class Rectification private constructor(
    /** Corners clockwise on screen, turned so that the edge from 0 to 1 carries [longMm]. */
    val ordered: List<TapPoint>,
    val longMm: Double,
    val shortMm: Double,
    val tilt: TiltCheck,
    private val h: DoubleArray,
) {
    fun toMm(p: TapPoint): PointMm {
        val den = h[6] * p.x + h[7] * p.y + 1.0
        return PointMm((h[0] * p.x + h[1] * p.y + h[2]) / den, (h[3] * p.x + h[4] * p.y + h[5]) / den)
    }

    companion object {
        /**
         * [corners]: four points clockwise on screen. [first] is the size along sides 0 and 2, [second] along sides 1 and 3.
         * They must be two different measurements ([sameMeasurement]); one reading given for both is answered with
         * [TapScaleResult.NeedsReading] for the second side, never a size.
         */
        fun of(corners: List<TapPoint>, first: CaliperReading?, second: CaliperReading?, firstWanted: ReadingWanted, secondWanted: ReadingWanted, firstName: String, secondName: String): TapScaleResult<Rectification> {
            needs(first, firstWanted, firstName)?.let { return it }
            needs(second, secondWanted, secondName)?.let { return it }
            first!!; second!!
            if (sameMeasurement(first, second)) {
                return TapScaleResult.NeedsReading(
                    secondWanted,
                    "The same measurement (reading ${first.id}) was given for both sizes. One reading cannot be two sides, even when they look equal. Measure $secondName with the caliper as a reading of its own.",
                )
            }
            val turns = (0 until 4).map { cross(corners[it], corners[(it + 1) % 4], corners[(it + 2) % 4]) }
            if (!turns.all { it > 0 }) return TapScaleResult.Refused(ScaleRefusal.CANNOT_STRAIGHTEN, "The four corners do not make a four-sided shape without dents. Tap them again in order.")
            val tilt = TiltCheck.onRawTaps(corners, first.valueMm, second.valueMm)
                ?: return TapScaleResult.Refused(ScaleRefusal.CANNOT_STRAIGHTEN, "The four corners cannot be straightened. Tap them again.")
            if (!tilt.oppositeSidesOk) {
                return TapScaleResult.Refused(
                    ScaleRefusal.OPPOSITE_SIDES_DIFFER,
                    "Opposite sides of the tapped outline differ by ${one(tilt.oppositeSidesPercent)} % in the picture (limit ${one(TiltCheck.MAX_OPPOSITE_SIDES_PERCENT)} %). " +
                        "The photo was probably not taken from straight above, or a corner point is off. Move the points, or retake the photo from straight above.",
                    tilt.oppositeSidesPercent, tilt,
                )
            }
            if (!tilt.twoScalesOk) {
                return TapScaleResult.Refused(
                    ScaleRefusal.READINGS_AND_TAPS_DISAGREE,
                    "The two readings and the tapped outline disagree by ${one(tilt.twoScalesPercent)} % (limit ${one(TiltCheck.MAX_TWO_SCALES_PERCENT)} %). " +
                        "A reading may be mistyped or belong to the other side, a corner point may be off, or the photo was not taken from straight above. " +
                        "Check the readings and the points, or retake the photo. Nothing was averaged or adjusted.",
                    tilt.twoScalesPercent, tilt,
                )
            }
            val start = if (first.valueMm >= second.valueMm) 0 else 1
            val q = List(4) { corners[(it + start) % 4] }
            val long = max(first.valueMm, second.valueMm); val short = min(first.valueMm, second.valueMm)
            val h = PhoneFrame.solveHomography(
                DoubleArray(4) { q[it].x }, DoubleArray(4) { q[it].y },
                doubleArrayOf(-long / 2, long / 2, long / 2, -long / 2), doubleArrayOf(-short / 2, -short / 2, short / 2, short / 2),
            ) ?: return TapScaleResult.Refused(ScaleRefusal.CANNOT_STRAIGHTEN, "The four corners cannot be straightened. Tap them again.")
            return TapScaleResult.Ok(Rectification(q, long, short, tilt, h))
        }
    }
}

/** Null when [reading] may set the scale; otherwise the typed "needs a reading" answer. Never a size. */
internal fun needs(reading: CaliperReading?, wanted: ReadingWanted, name: String): TapScaleResult.NeedsReading? = when {
    reading == null -> TapScaleResult.NeedsReading(wanted, "Measure $name with the caliper. Without that reading the outline has no size.")
    !reading.confirmation.isAccepted -> TapScaleResult.NeedsReading(wanted, "The reading for $name is not confirmed yet. Confirm it, or measure again.")
    !reading.source.canBeMeasured -> TapScaleResult.NeedsReading(wanted, "The value for $name is not a caliper reading. A guess or a default cannot set the size; measure it with the caliper.")
    !(reading.valueMm.isFinite() && reading.valueMm > 0) -> TapScaleResult.NeedsReading(wanted, "The reading for $name is not a length above zero. Measure it again.")
    else -> null
}

/**
 * True when [a] and [b] are one measurement given twice. A reading is identified by its [CaliperReading.id], the id it has in the
 * session; value, confirmation and source are not compared, because two different measurements may rightly have the same value
 * (the two sides of a square). The caller must give each measurement its own id: two readings passed with one id are taken to be
 * the same measurement whatever their values, since nothing else here could tell them apart.
 */
internal fun sameMeasurement(a: CaliperReading, b: CaliperReading): Boolean = a.id == b.id

/**
 * PLACEHOLDER uncertainty for a tap-derived length: an ASSUMED tap error of [PLACEHOLDER_TAP_SIGMA_PX] pixels turned into millimetres.
 * The pixel figure is a stand-in, not a measured finger error (ADR-0001, ADR-0018 "Open questions").
 */
internal fun tapPlaceholder(pxPerMm: Double): Uncertainty =
    Uncertainty.placeholder(PLACEHOLDER_TAP_SIGMA_PX / pxPerMm, "tap position on a photo, assumed ${one(PLACEHOLDER_TAP_SIGMA_PX)} px, not measured", "tap-0")

public const val PLACEHOLDER_TAP_SIGMA_PX: Double = 3.0

/**
 * PLACEHOLDER uncertainty for a corner radius found by the automatic outline fit ([PhoneOutline]) in a straightened picture of
 * [framePxPerMm] pixels per millimetre (the fit's own picture, not the tapped one). Kept apart from [tapPlaceholder] because the
 * value was detected, not tapped. ASSUMED: the detected outline is off by [PLACEHOLDER_OUTLINE_SIGMA_PX] pixel of that picture
 * at a corner; the fit takes the radius as the corner gap over (sqrt 2 - 1), so the radius is off by that much more. A stand-in,
 * not a measured detection error: the accuracy of that radius is a HYPOTHESIS (see [PhoneOutlineFit]).
 */
internal fun detectionPlaceholder(framePxPerMm: Double): Uncertainty =
    Uncertainty.placeholder(
        PLACEHOLDER_OUTLINE_SIGMA_PX / (sqrt(2.0) - 1.0) / framePxPerMm,
        "corner radius from automatic outline detection, assumed outline error ${one(PLACEHOLDER_OUTLINE_SIGMA_PX)} px in the straightened picture, not measured",
        "outline-detect-0",
    )

public const val PLACEHOLDER_OUTLINE_SIGMA_PX: Double = 1.0

internal fun percentDifference(a: Double, b: Double): Double = abs(a - b) / ((a + b) / 2) * 100
internal fun one(x: Double): String = (round(x * 10) / 10).toString()
internal fun two(x: Double): String = (round(x * 100) / 100).toString()
