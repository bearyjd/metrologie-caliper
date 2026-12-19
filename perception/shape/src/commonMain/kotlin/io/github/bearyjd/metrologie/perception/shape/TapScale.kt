package io.github.bearyjd.metrologie.perception.shape

import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.Uncertainty
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.core.model.canBeMeasured
import io.github.bearyjd.metrologie.core.model.isAccepted
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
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
    /** True when (b) is small enough to need no notice. Above it the box is still fitted to both readings, up to [twoScalesAdjustable]. */
    public val twoScalesOk: Boolean get() = twoScalesPercent <= MAX_TWO_SCALES_PERCENT
    /** True when (b) is at most [OutlineAdjustment.MAX_PERCENT]: the taps are fitted to both readings (owner decision, 2026-12-19). Above it the box is refused. */
    public val twoScalesAdjustable: Boolean get() = twoScalesPercent <= OutlineAdjustment.MAX_PERCENT
    /** Both numbers within their silent gates: nothing to tell the user. */
    public val passes: Boolean get() = oppositeSidesOk && twoScalesOk

    public companion object {
        /**
         * ASSUMED gate for (b), 3 percent: the value of [PhoneFrame.MAX_SKEW_PERCENT] (itself a HYPOTHESIS), so the tap path is not
         * looser than the automatic-outline path. No data behind it; ADR-0018 leaves the gates open until the experiment has run.
         * Since the owner decision of 2026-12-19 this is the limit for fitting the box to both readings **without a notice**; the
         * refusal moved to [OutlineAdjustment.MAX_PERCENT].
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
    /** How the readings were used and how far the taps were moved to meet them. Null on the four-corner path (see [tilt]). */
    val adjustment: OutlineAdjustment? = null,
    /** Straight-above path: the map that placed [verticesMm], for placing marks on the same photo. Null on the four-corner path. */
    val pictureToMm: PictureToMm? = null,
) {
    public val valueClass: ValueClass get() = ValueClass.ESTIMATED
}

/**
 * Millimetres for a general polygon outline. **Proposed, not accepted:** ADR-0018 decision 9 leaves the scale rule for a
 * non-rectangular outline open. Two paths are offered so a later step can try them; neither is tested on a real photo.
 */
public object OutlineScale {
    /**
     * ASSUMED gate, 3 percent, the same number as the box's two-scales gate; no data behind it. Since the owner decision of
     * 2026-12-19 it refuses only when the two edges are not roughly perpendicular ([AdjustmentKind.UNIFORM_CHECKED]); for roughly
     * perpendicular edges it is the limit below which the adjustment needs no notice ([OutlineAdjustment.SILENT_PERCENT]).
     */
    public const val MAX_CHECK_DISAGREEMENT_PERCENT: Double = OutlineAdjustment.SILENT_PERCENT

    /** ASSUMED: a check edge closer than this to the direction of the scale edge is refused, because a tilt about that direction would not show in it. */
    public const val MIN_CHECK_ANGLE_DEG: Double = 30.0

    /** The longest edge: a tap error is the smallest share of it. */
    public fun suggestScaleEdge(outline: TapOutline): Int = (0 until outline.edgeCount).maxByOrNull { outline.edgeLengthPx(it) } ?: 0

    /**
     * The edge to ask the second reading for; null when no edge is far enough from the direction of [scaleEdge].
     *
     * First choice: the longest edge that is roughly square to [scaleEdge] (within [OutlineAdjustment.PERPENDICULAR_TOLERANCE_DEG]
     * of a right angle, the same test as in [fromStraightAbove]), because only for such an edge is the outline adjusted to both
     * readings ([AdjustmentKind.PER_AXIS], owner decision 2026-12-19). A longer slanted edge is passed over for it: with a slanted
     * edge the second reading only checks the first and a disagreement above [MAX_CHECK_DISAGREEMENT_PERCENT] refuses.
     * When no edge is roughly square: the edge that is long and as square as possible (length times the sine of the angle), among
     * those at least [MIN_CHECK_ANGLE_DEG] off, as before.
     *
     * Not weighed here: a square edge that is short. A tap error is a larger share of a short edge, so the adjustment made from it
     * is less sure. The limits of the adjustment ([OutlineAdjustment.SILENT_PERCENT], [OutlineAdjustment.MAX_PERCENT]) still apply.
     */
    public fun suggestCheckEdge(outline: TapOutline, scaleEdge: Int): Int? =
        (0 until outline.edgeCount).filter { it != scaleEdge && roughlySquare(outline, scaleEdge, it) }.maxByOrNull { outline.edgeLengthPx(it) }
            ?: suggestCheckEdgeF4(outline, scaleEdge)

    /**
     * The edge step F4 suggested for the second reading, before F5 changed the rule: long and as square to [scaleEdge] as possible
     * (length times the sine of the angle), among the edges at least [MIN_CHECK_ANGLE_DEG] off; null when there is none.
     *
     * **Kept unchanged on purpose.** A project saved by F4 did not store which edge was suggested, so the reading for the second
     * edge was taken on the edge this rule names. A reader of such a record must use this rule and not [suggestCheckEdge], or the
     * reading lands on another edge (review of PR #134). It is null exactly when [suggestCheckEdge] is null.
     */
    public fun suggestCheckEdgeF4(outline: TapOutline, scaleEdge: Int): Int? =
        (0 until outline.edgeCount).filter { it != scaleEdge && sinBetween(outline, scaleEdge, it) >= sin(MIN_CHECK_ANGLE_DEG * PI / 180) }
            .maxByOrNull { outline.edgeLengthPx(it) * sinBetween(outline, scaleEdge, it) }

    /** The angle between two edges as lines, 0 to 90 degrees; NaN when one of them has no length. */
    internal fun angleBetweenDeg(outline: TapOutline, a: Int, b: Int): Double {
        val ax = outline.edgeEnd(a).x - outline.edgeStart(a).x; val ay = outline.edgeEnd(a).y - outline.edgeStart(a).y
        val bx = outline.edgeEnd(b).x - outline.edgeStart(b).x; val by = outline.edgeEnd(b).y - outline.edgeStart(b).y
        val lenA = sqrt(ax * ax + ay * ay)
        if (!(lenA > 0 && lenA.isFinite())) return Double.NaN
        val along = (bx * ax + by * ay) / lenA; val across = (by * ax - bx * ay) / lenA
        if (along == 0.0 && across == 0.0) return Double.NaN
        return atan2(abs(across), abs(along)) * 180 / PI
    }

    /** The one test for "roughly perpendicular": it decides both which edge is suggested and whether the outline is adjusted. */
    internal fun roughlySquare(outline: TapOutline, scaleEdge: Int, checkEdge: Int): Boolean =
        angleBetweenDeg(outline, scaleEdge, checkEdge) >= 90.0 - OutlineAdjustment.PERPENDICULAR_TOLERANCE_DEG

    /**
     * Millimetres for an outline that is not a box, from two confirmed readings on two of its edges. The readings are MEASURED and
     * the taps are ESTIMATED, so where they disagree **the outline is adjusted to the readings** (owner decision, 2026-12-19); it
     * is no longer refused at 3 percent.
     *
     * - The two edges are roughly perpendicular in the picture (within [OutlineAdjustment.PERPENDICULAR_TOLERANCE_DEG] of a right
     *   angle, ASSUMED): the reading on [scaleEdge] sets millimetres per pixel **along** that edge, and the reading on [checkEdge]
     *   sets millimetres per pixel **across** it, so that both edges come out at exactly their readings. Every other point moves
     *   with the same two scales ([AdjustmentKind.PER_AXIS]). Up to [OutlineAdjustment.SILENT_PERCENT] disagreement no notice is
     *   needed; up to [OutlineAdjustment.MAX_PERCENT] the result says a notice is ([OutlineAdjustment.level]); above it the answer
     *   is [ScaleRefusal.READINGS_AND_TAPS_DISAGREE], because the readings and the taps then probably describe different edges.
     * - Otherwise (the check edge is at least [MIN_CHECK_ANGLE_DEG] from the scale edge but not roughly perpendicular): one scale
     *   from [scaleEdge] for the whole outline, the second reading is only compared with it and never averaged in, and a
     *   disagreement above [MAX_CHECK_DISAGREEMENT_PERCENT] refuses, as before ([AdjustmentKind.UNIFORM_CHECKED]).
     *
     * The photo is ASSUMED to be from straight above: that cannot be tested for an unknown shape. The adjustment is one stretch
     * of the whole picture across the scale edge. It is right for a photo tilted about that edge (without visible perspective) and
     * wrong for one misplaced tap, a reading taken on another edge, or a tilt about any other direction; nothing here can tell
     * these apart. The adjusted outline is a derived value: ESTIMATED with PLACEHOLDER uncertainty, never MEASURED. Only the two
     * edge lengths are the readings. The origin of the result is the centre of the tapped outline's bounding box; the axes are
     * the picture's (no turn).
     *
     * With [checkEdge] null an edge is suggested ([suggestCheckEdge]) and the answer is [TapScaleResult.NeedsReading] naming it.
     * A [checkReading] given without its [checkEdge] is **not used**: nothing says which edge it was taken on; the
     * [TapScaleResult.NeedsReading] message then says so. The two readings must be two different measurements
     * ([sameMeasurement]): the scale reading given again for the second edge is answered with [TapScaleResult.NeedsReading].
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
        val cannot = TapScaleResult.Refused(ScaleRefusal.CANNOT_STRAIGHTEN, "The outline cannot be given a size from these two readings and these points. Check the points and the readings.")
        val lenA = outline.edgeLengthPx(scaleEdge); val lenB = outline.edgeLengthPx(check)
        if (!(lenA > 0 && lenB > 0 && lenA.isFinite() && lenB.isFinite())) return cannot
        // Unit vector along the scale edge and the one across it, in the picture.
        val ux = (outline.edgeEnd(scaleEdge).x - outline.edgeStart(scaleEdge).x) / lenA; val uy = (outline.edgeEnd(scaleEdge).y - outline.edgeStart(scaleEdge).y) / lenA
        val bx = outline.edgeEnd(check).x - outline.edgeStart(check).x; val by = outline.edgeEnd(check).y - outline.edgeStart(check).y
        val bAlong = bx * ux + by * uy; val bAcross = by * ux - bx * uy
        val angleDeg = atan2(abs(bAcross), abs(bAlong)) * 180 / PI
        val along = scaleReading.valueMm / lenA
        val disagreement = abs(lenB * along - checkReading.valueMm) / checkReading.valueMm * 100
        if (!(along > 0 && along.isFinite() && disagreement.isFinite())) return cannot
        val perAxis = roughlySquare(outline, scaleEdge, check)
        val causes = "A point may be off, a reading may belong to another edge, or the photo was not taken from straight above. Check the points and the readings, or retake the photo."
        if (!perAxis && disagreement > MAX_CHECK_DISAGREEMENT_PERCENT) {
            return TapScaleResult.Refused(
                ScaleRefusal.READINGS_AND_TAPS_DISAGREE,
                "The two readings disagree with the tapped outline by ${one(disagreement)} % (limit ${one(MAX_CHECK_DISAGREEMENT_PERCENT)} %). " +
                    "Edge ${check + 1} is ${one(angleDeg)} degrees from edge ${scaleEdge + 1}, not close enough to a right angle for the outline to be adjusted to both readings, so the second reading only checks the first. " +
                    "$causes Or pick an edge that runs square across edge ${scaleEdge + 1}.",
                disagreement,
            )
        }
        if (perAxis && disagreement > OutlineAdjustment.MAX_PERCENT) {
            return TapScaleResult.Refused(
                ScaleRefusal.READINGS_AND_TAPS_DISAGREE,
                "The two readings disagree with the tapped outline by ${one(disagreement)} % (limit ${one(OutlineAdjustment.MAX_PERCENT)} %). " +
                    "That is too much to adjust the outline to: the readings and the points probably describe different edges. $causes",
                disagreement,
            )
        }
        val across = if (perAxis) {
            // |M b| must be the second reading, with M = along on the edge's direction and across on the direction square to it.
            val square = (checkReading.valueMm * checkReading.valueMm - along * along * bAlong * bAlong) / (bAcross * bAcross)
            if (!(square > 0 && square.isFinite())) return cannot
            sqrt(square)
        } else along
        val nx = -uy; val ny = ux
        val xs = outline.vertices.map { it.x }; val ys = outline.vertices.map { it.y }
        val map = PictureToMm(
            (xs.min() + xs.max()) / 2, (ys.min() + ys.max()) / 2,
            along * ux * ux + across * nx * nx, along * ux * uy + across * nx * ny, along * ux * uy + across * nx * ny, along * uy * uy + across * ny * ny,
        )
        val verticesMm = outline.vertices.map { map.toMm(it) }
        if (verticesMm.any { !(it.x.isFinite() && it.y.isFinite()) }) return cannot
        val stretch = (across / along - 1) * 100
        val adjustment = OutlineAdjustment(if (perAxis) AdjustmentKind.PER_AXIS else AdjustmentKind.UNIFORM_CHECKED, disagreement, if (perAxis) stretch else 0.0, along, across, angleDeg)
        val head = "ESTIMATED from ${outline.vertices.size} taps on a photo, not measured; "
        val tail = "photo ASSUMED taken from straight above (not tested); origin at the centre of the outline; PLACEHOLDER uncertainty; polygon scale rule is Proposed in ADR-0018, not accepted"
        val basis = if (perAxis) {
            head + "ADJUSTED to the two confirmed readings, a derived outline and not a measurement (owner decision 2026-12-19): " +
                "scale along edge ${scaleEdge + 1} from confirmed reading ${scaleReading.id} (${two(scaleReading.valueMm)} mm); " +
                "scale across it from confirmed reading ${checkReading.id} (${two(checkReading.valueMm)} mm) on edge ${check + 1}; " +
                "before the adjustment edge ${check + 1} as tapped was ${one(disagreement)} % ${if (lenB * along < checkReading.valueMm) "shorter" else "longer"} than its reading; " +
                "the taps were ${if (stretch >= 0) "stretched" else "squeezed"} by ${one(abs(stretch))} % across edge ${scaleEdge + 1}" +
                (if (adjustment.level == AdjustmentLevel.NOTICE) " (above ${one(OutlineAdjustment.SILENT_PERCENT)} %: a point may be off, the photo may not be from straight above, or a reading may belong to another edge)" else "") + "; " +
                "only the lengths of edge ${scaleEdge + 1} and edge ${check + 1} are the MEASURED readings, every other position is ESTIMATED and moved with the same two scales; " +
                "the two edges are ${one(angleDeg)} degrees apart, taken as square (ASSUMED tolerance ${one(OutlineAdjustment.PERPENDICULAR_TOLERANCE_DEG)} degrees); " + tail
        } else {
            head + "scale from confirmed reading ${scaleReading.id} (${two(scaleReading.valueMm)} mm) on edge ${scaleEdge + 1}; " +
                "checked against confirmed reading ${checkReading.id} (${two(checkReading.valueMm)} mm) on edge ${check + 1}, disagreement ${one(disagreement)} %; " +
                "not adjusted to the second reading: the two edges are ${one(angleDeg)} degrees apart, not close enough to a right angle; " + tail
        }
        // The larger of the two scales: the tap error is worth the most millimetres there.
        return TapScaleResult.Ok(
            ScaledOutline(verticesMm, tapPlaceholder(1 / max(along, across)), basis, listOf(scaleReading.id, checkReading.id), disagreement, null, true, adjustment, map),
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
                    adjustedNote(rect.tilt) + "origin at the centre of the rectangle; PLACEHOLDER uncertainty; polygon rule is Proposed in ADR-0018, not accepted"
                val mm = outline.vertices.map { rect.toMm(it) }
                if (mm.any { !(it.x.isFinite() && it.y.isFinite()) }) return TapScaleResult.Refused(ScaleRefusal.CANNOT_STRAIGHTEN, "The four corners cannot be straightened. Tap them again.")
                TapScaleResult.Ok(ScaledOutline(mm, tapPlaceholder(rect.tilt.pxPerMm), basis, listOf(firstSide.id, secondSide.id), null, rect.tilt, false, rect.adjustment))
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
 * the tilt check on the raw taps runs first. It refuses when opposite sides differ beyond [TiltCheck.MAX_OPPOSITE_SIDES_PERCENT] or
 * when the readings and the taps disagree beyond [OutlineAdjustment.MAX_PERCENT]; between [TiltCheck.MAX_TWO_SCALES_PERCENT] and
 * that limit the corners are fitted to both readings and [adjustment] says a notice is needed (owner decision, 2026-12-19). Millimetre frame as [PhoneFrame]: origin at the centre,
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
    /** How far the taps and the two readings disagreed before the corners were fitted to both. */
    val adjustment: OutlineAdjustment get() = OutlineAdjustment(AdjustmentKind.BOX_BOTH_READINGS, tilt.twoScalesPercent, null, null, null, null)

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
            // The readings are MEASURED and the taps ESTIMATED: up to the upper limit the corners are fitted to both readings (owner decision, 2026-12-19).
            if (!tilt.twoScalesAdjustable) {
                return TapScaleResult.Refused(
                    ScaleRefusal.READINGS_AND_TAPS_DISAGREE,
                    "The two readings and the tapped outline disagree by ${one(tilt.twoScalesPercent)} % (limit ${one(OutlineAdjustment.MAX_PERCENT)} %). " +
                        "That is too much to adjust the outline to: a reading may be mistyped or belong to the other side, a corner point may be off, or the photo was not taken from straight above. " +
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

/**
 * The part of a basis text that says the four corners were fitted to readings they disagreed with by more than the silent limit.
 * Empty at or below it (the number is in the tilt check's own part of the text either way).
 */
internal fun adjustedNote(tilt: TiltCheck): String =
    if (tilt.twoScalesOk) "" else "ADJUSTED to the two confirmed readings although they disagree with the taps by ${one(tilt.twoScalesPercent)} % (above ${one(TiltCheck.MAX_TWO_SCALES_PERCENT)} %; owner decision 2026-12-19): " +
        "a derived outline and not a measurement; a corner point may be off, the photo may not be from straight above, or a reading may belong to the other side; "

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
