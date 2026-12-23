package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.Uncertainty
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.core.model.canBeMeasured
import io.github.bearyjd.metrologie.core.model.isAccepted
import io.github.bearyjd.metrologie.export.BumpoutKind
import io.github.bearyjd.metrologie.export.CaseBumpout
import io.github.bearyjd.metrologie.export.CaseCutout
import io.github.bearyjd.metrologie.export.CaseOutline
import io.github.bearyjd.metrologie.export.CaseReading
import io.github.bearyjd.metrologie.export.CaseSketch
import io.github.bearyjd.metrologie.export.CutoutRole
import io.github.bearyjd.metrologie.export.OutlinePointMm
import io.github.bearyjd.metrologie.export.PlugNearMiss
import io.github.bearyjd.metrologie.export.ProtrusionStatus
import io.github.bearyjd.metrologie.perception.shape.AdjustmentKind
import io.github.bearyjd.metrologie.perception.shape.AdjustmentLevel
import io.github.bearyjd.metrologie.perception.shape.BoxFit
import io.github.bearyjd.metrologie.perception.shape.BoxFromTaps
import io.github.bearyjd.metrologie.perception.shape.BoxShape
import io.github.bearyjd.metrologie.perception.shape.CaliperReading
import io.github.bearyjd.metrologie.perception.shape.CornerRadius
import io.github.bearyjd.metrologie.perception.shape.OutlineFromTaps
import io.github.bearyjd.metrologie.perception.shape.OutlineResult
import io.github.bearyjd.metrologie.perception.shape.OutlineScale
import io.github.bearyjd.metrologie.perception.shape.TapOutline
import io.github.bearyjd.metrologie.perception.shape.TapPoint
import io.github.bearyjd.metrologie.perception.shape.TapScaleResult
import kotlin.math.abs
import kotlin.math.round

/** A point on the photo, in picture pixels (x to the right, y down). A tap: raw input of record (ADR-0018 decision 1). */
public data class OutlinePoint(val x: Double, val y: Double)

/** What a rectangle dragged on the photo marks. */
public enum class MarkKind {
    /** An opening through the back of the case (the generator's through-floor hole). */
    OPENING_BACK,
    /** An opening in the side wall nearest the mark (the generator's side notch). */
    OPENING_SIDE,
    /** Something attached that stands out of an edge: the wall bulges around it (ADR-0017, EDGE kind). Needs [OutlineMark.protrusionMm]. */
    STANDS_OUT,
}

/**
 * A feature the user marked on the photo: two opposite corners of a dragged rectangle, in picture pixels. [protrusionMm] is how far a
 * [MarkKind.STANDS_OUT] feature stands out: a number the user TYPED from a caliper reading (as in ADR-0017). It is not a captured
 * reading and is never called measured. Null until typed.
 *
 * The rectangle of a [MarkKind.STANDS_OUT] mark is kept as dragged. It marks the place where the thing meets the edge of the object
 * and may lie over the visible plug, outside the outline: the generator uses only its extent along that edge
 * (`CaseBumpout`, ADR-0017 note of 2026-12-19). [protrusionChecked]: the user confirmed, on the screen where the number is typed,
 * that it is in millimetres. Asked only for a number above `CaseSketch.PROTRUSION_CHECK_ABOVE`; it does not make the number a reading.
 */
public data class OutlineMark(val kind: MarkKind, val a: OutlinePoint, val b: OutlinePoint, val protrusionMm: Double? = null, val protrusionChecked: Boolean = false)

/**
 * The outline of an object as the user tapped it on a photo (ADR-0018). Only pixels and the picture's pixel size: the photo itself is
 * not kept (ADR-0018 decision 6, default until OQ-44 is decided). Nothing here has a size in millimetres; sizes come from the
 * caliper readings of the project.
 *
 * [scaleEdge] and [checkEdge] are used only when the outline is not a box: the outline edges (index into the outline's corners, see
 * [OutlineShape.vertices]) the first and the second reading are taken on. Null means "the suggested edge" while the outline is being tapped; a saved
 * outline names both ([PhotoOutline.withEdgesNamed]), because a reading is bound to its edge only through these numbers.
 */
public data class TappedOutline(
    val imageWidth: Int,
    val imageHeight: Int,
    val taps: List<OutlinePoint>,
    val marks: List<OutlineMark> = emptyList(),
    val scaleEdge: Int? = null,
    val checkEdge: Int? = null,
) {
    public companion object {
        /** ASSUMED cap on marked features; the case generator takes at most 12 cut-outs and one bump-out. */
        public const val MAX_MARKS: Int = 8
    }
}

/** A reading of the project as the outline logic needs it: the id it has in the ledger, its value and its two provenance axes. */
public data class OutlineReading(val id: String, val valueMm: Double, val confirmation: Confirmation, val source: ValueSource) {
    /** The rule of ADR-0015 item 1: accepted, from the instrument or typed from it, a length above zero. */
    public val usable: Boolean get() = confirmation.isAccepted && source.canBeMeasured && valueMm.isFinite() && valueMm > 0
}

/** The three readings a tapped outline needs. A slot holds the accepted reading, else the one waiting to be confirmed, else null. */
public data class OutlineReadings(val first: OutlineReading? = null, val second: OutlineReading? = null, val height: OutlineReading? = null)

/** What the taps were read as. Pixels only. */
public sealed interface OutlineShape {
    /** The outline's corners in order (clockwise on screen); edge i runs from corner i to corner i + 1. Empty when there is no outline. */
    public val vertices: List<OutlinePoint>

    /** The taps do not make an outline; [message] says why in plain words. */
    public data class Invalid(val message: String) : OutlineShape { override val vertices: List<OutlinePoint> get() = emptyList() }

    /**
     * A rectangle, corners sharp or rounded (ADR-0018 decision 8, accepted). [firstEdge] lies along the pair of sides that is longer
     * in the picture and takes the first reading; [secondEdge] lies along the other pair. [roundedCorners] of the four were tapped
     * as a rounding. The recogniser is a heuristic with stated limits (PHOTO_FIRST_DESIGN "Known limits of F2"): the user confirms
     * the outline on screen.
     */
    public data class Box(override val vertices: List<OutlinePoint>, val firstEdge: Int, val secondEdge: Int, val roundedCorners: Int) : OutlineShape

    /**
     * Any other simple polygon. **Proposed, not accepted** in ADR-0018 (decision 9): the photo is ASSUMED to be from straight above,
     * which nothing in the taps can test. [whyNotABox] is the recogniser's plain reason. [firstEdge] sets the scale, [secondEdge]
     * checks it (null when no edge runs across the first).
     */
    public data class Polygon(override val vertices: List<OutlinePoint>, val whyNotABox: String, val firstEdge: Int, val secondEdge: Int?) : OutlineShape
}

public enum class NeedKind { FIRST_SIDE, SECOND_SIDE, HEIGHT, STANDS_OUT }

public enum class NeedState { MISSING, NOT_CONFIRMED, DONE }

/**
 * One line of the needs-a-reading list. [edge] is the outline edge to show for the two side readings; [markIndex] is the mark a
 * [NeedKind.STANDS_OUT] line belongs to. [valueMm] is the value entered so far (confirmed or not), null when missing.
 */
public data class NeedItem(val kind: NeedKind, val state: NeedState, val edge: Int? = null, val markIndex: Int? = null, val valueMm: Double? = null)

/** How the two side readings were used on the tapped outline. The names are the stored form (`tap-outline-derived`), so they do not change. */
public enum class OutlineAdjustmentKind {
    /** Not a box, edges A and B roughly square to each other: one scale along edge A, another across it; both edges equal their readings. */
    PER_AXIS,
    /** Not a box, edges not roughly square: one scale from edge A; edge B only checked it. Nothing was stretched. */
    UNIFORM_CHECKED,
    /** A box: the four corners were fitted to both readings. */
    BOX_BOTH_READINGS,
}

/**
 * The record of how far the tapped outline was moved to meet the confirmed readings (ADR-0018 decision 4 as amended by the owner on
 * 2026-12-19: the readings, which are MEASURED, win over the taps, which are ESTIMATED). A derived value, recomputed from the raw
 * taps and the readings; the taps are not changed. It is not a statement that the adjusted outline is right: only the two side
 * lengths are readings, everything else on the outline stays ESTIMATED with PLACEHOLDER uncertainty.
 *
 * [disagreementPercent]: how far the taps and the readings were apart before the adjustment. [stretchPercent]: for
 * [OutlineAdjustmentKind.PER_AXIS], how much the taps were stretched (above zero) or squeezed (below zero) across edge A; zero for
 * [OutlineAdjustmentKind.UNIFORM_CHECKED]; null for a box. [noticeNeeded]: the disagreement is above the silent limit, so the user is
 * told on the "Make the case" screen and in the export.
 */
public data class OutlineAdjustmentInfo(val kind: OutlineAdjustmentKind, val disagreementPercent: Double, val stretchPercent: Double?, val noticeNeeded: Boolean) {
    /**
     * The plain sentence for the export text, or null when no notice is needed. The numbers have one decimal: more would be
     * arithmetic, not accuracy.
     */
    public val notice: String? get() {
        if (!noticeNeeded) return null
        val why = "A large adjustment can mean a point is off, the photo was not taken from straight above, or a reading belongs to another edge. " +
            "The adjusted outline is still an estimate (PLACEHOLDER uncertainty), not a measurement; only the two readings are measured."
        val s = stretchPercent
        return if (kind == OutlineAdjustmentKind.PER_AXIS && s != null) {
            "ADJUSTED TO THE CALIPER READINGS: the taps and the two readings disagreed by ${one(disagreementPercent)} %, so the tapped outline was " +
                "${if (s >= 0) "stretched" else "squeezed"} by ${one(abs(s))} % across edge A so that edge A and edge B have the lengths of their caliper readings. $why"
        } else {
            "ADJUSTED TO THE CALIPER READINGS: the taps and the two readings disagreed by ${one(disagreementPercent)} %, and the tapped outline was fitted to side A and side B as read with the caliper. $why"
        }
    }

    private fun one(x: Double): String = (round(x * 10) / 10).toString()
}

/**
 * What the taps and the readings give together. Every number is ESTIMATED with PLACEHOLDER uncertainty ([sigmaMm]); none is a
 * measurement and none may be shown as one. [cornerRadiusMm] is null for a polygon; [cornerRadiusAssumed] is true when no rounding
 * was tapped, so the radius is the ASSUMED default 0 (sharp corners as tapped) and not an estimate.
 */
public data class OutlineDerived(
    val verticesMm: List<OutlinePoint>,
    val cornerRadiusMm: Double?,
    val cornerRadiusAssumed: Boolean,
    val sigmaMm: Double,
    val basis: String,
    val readingIds: List<String>,
    internal val uncertainty: Uncertainty,
    /** How far the outline was moved to meet the two side readings. Null only for values built before this record existed. */
    val adjustment: OutlineAdjustmentInfo? = null,
)

/** What the case export gets for a tapped outline. Internal: only the session builds a case from it. */
internal sealed interface OutlineCasePlan {
    /** A box: the rounded-rectangle generator, with the tap-derived radius and the marked features (ADR-0018 decision 8). */
    data class BoxCase(val sketch: CaseSketch) : OutlineCasePlan
    /** Any other polygon: the outline generator of step F3. */
    data class PolygonCase(val outline: CaseOutline, val features: CaseSketch) : OutlineCasePlan
}

/**
 * The outline judged against the readings: the shape, the needs-a-reading list in the order to ask, and every reason a case cannot be
 * made yet ([problems], plain sentences; empty when it can).
 */
public data class OutlineEvaluation internal constructor(
    val shape: OutlineShape,
    val needs: List<NeedItem>,
    val problems: List<String>,
    val derived: OutlineDerived?,
    internal val plan: OutlineCasePlan? = null,
    /**
     * Things the user must be told about a case that can be made, which are not reasons against making it: a "sticks out" box that
     * missed the edge by a few millimetres and was read on the nearest edge all the same (ADR-0017, note on step F7). Empty while
     * there are [problems]. The export writes the same sentences into the case files by itself (`ExportSuite.generate`), so they
     * are not in [exportNotes]. A screen words them from its string resources; [notices] is the generator's English text.
     */
    val nearMisses: List<PlugNearMiss> = emptyList(),
) {
    /** [nearMisses] as sentences. */
    val notices: List<String> get() = nearMisses.map { PhotoOutline.plain(it.sentence) }

    val ready: Boolean get() = problems.isEmpty() && plan != null

    /** The sentences that go into the export text with the case files: the adjustment notice, when one is needed. */
    val exportNotes: List<String> get() = listOfNotNull(derived?.adjustment?.notice)
}

/** The tapped outline of the open project with its evaluation and the plan items its three readings are captured on. */
public data class OutlineView(
    val outline: TappedOutline,
    val evaluation: OutlineEvaluation,
    val firstItem: io.github.bearyjd.metrologie.core.model.PlanItemId?,
    val secondItem: io.github.bearyjd.metrologie.core.model.PlanItemId?,
    val heightItem: io.github.bearyjd.metrologie.core.model.PlanItemId?,
)

/**
 * Pure logic of the "Photograph something" flow (ADR-0018 step F4): what the taps are, which readings are needed, and whether a case
 * can be made. No Android, no I/O, no clock. Nothing here turns a tap into a measurement: sizes come only from confirmed caliper
 * readings, and a missing or unconfirmed reading is a problem, never a default.
 */
public object PhotoOutline {
    /** What [o]'s taps are read as. */
    public fun shape(o: TappedOutline): OutlineShape = when (val c = classify(o)) {
        is Classified.Bad -> OutlineShape.Invalid(c.message)
        is Classified.Box -> c.shape
        is Classified.Poly -> c.shape
    }

    /**
     * The side readings that would not be on the edge they were taken on if [next] replaced [saved]. A reading on side A or side B
     * is bound to an edge only through the outline, so this is what decides whether a reading may stay when the outline is saved again.
     *
     * Both sides when the two outlines cannot be compared edge by edge: another picture size, another number of points or corners,
     * or another kind of shape (box, other outline, none). Otherwise a side whose edge has another number than before: the other pair
     * of a box became the longer one in the picture, or another edge was chosen or is now suggested. A point that was only moved
     * keeps the edges' numbers, so the readings stay; that such a point still marks the same corner of the object is not something
     * the taps can show (the scale check is the only test of it).
     */
    public fun movedSides(saved: TappedOutline, next: TappedOutline): Set<NeedKind> {
        val both = setOf(NeedKind.FIRST_SIDE, NeedKind.SECOND_SIDE)
        if (saved.imageWidth != next.imageWidth || saved.imageHeight != next.imageHeight || saved.taps.size != next.taps.size) return both
        val a = shape(saved); val b = shape(next)
        if (a.vertices.size != b.vertices.size) return both
        val before: Pair<Int, Int?>; val after: Pair<Int, Int?>
        when {
            a is OutlineShape.Box && b is OutlineShape.Box -> { before = a.firstEdge to a.secondEdge; after = b.firstEdge to b.secondEdge }
            a is OutlineShape.Polygon && b is OutlineShape.Polygon -> { before = a.firstEdge to a.secondEdge; after = b.firstEdge to b.secondEdge }
            else -> return both
        }
        return buildSet { if (before.first != after.first) add(NeedKind.FIRST_SIDE); if (before.second != after.second) add(NeedKind.SECOND_SIDE) }
    }

    /** Why a save is refused while a reading sits on a side that [movedSides] names. */
    internal fun movedReason(kind: NeedKind): String {
        val side = if (kind == NeedKind.FIRST_SIDE) "A" else "B"
        return "The outline changed, and side $side is now another edge than the one its reading was taken on. Take the reading for side $side again."
    }

    /**
     * [o] with the two edges its side readings are taken on written out, for storing. Only an outline that is not a box has them
     * (a box has fixed sides); anything else comes back unchanged. A stored outline must name its edges: "the suggested edge" is
     * worked out by a rule, and when the rule changes, a reading stored under the old suggestion would be read as the length of
     * another edge (review of PR #134). The check edge stays null when no edge runs across the first.
     */
    public fun withEdgesNamed(o: TappedOutline): TappedOutline {
        val p = shape(o) as? OutlineShape.Polygon ?: return o
        return o.copy(scaleEdge = p.firstEdge, checkEdge = p.secondEdge)
    }

    /**
     * A stored outline read back. A record of an outline that is not a box and names no usable second edge was written by step F4,
     * which stored "the suggested edge" as nothing and suggested by its own rule ([OutlineScale.suggestCheckEdgeF4]). The reading
     * for edge B of such a project was taken on that edge, so that edge is named here. Since F5 the save names both edges
     * ([withEdgesNamed]); it writes none only when no edge runs across the first, and then the F4 rule finds none either.
     * The first edge's rule (the longest edge) has not changed.
     */
    internal fun fromStored(o: TappedOutline): TappedOutline {
        val p = classify(o) as? Classified.Poly ?: return o
        val scale = p.shape.firstEdge
        if (o.checkEdge != null && o.checkEdge in 0 until p.outline.edgeCount && o.checkEdge != scale) return o.copy(scaleEdge = scale)
        return o.copy(scaleEdge = scale, checkEdge = OutlineScale.suggestCheckEdgeF4(p.outline, scale))
    }

    private sealed interface Classified {
        class Bad(val message: String) : Classified
        class Box(val outline: TapOutline, val box: BoxShape.Box, val firstOnPair0: Boolean, val shape: OutlineShape.Box) : Classified
        class Poly(val outline: TapOutline, val shape: OutlineShape.Polygon) : Classified
    }

    private fun classify(o: TappedOutline): Classified {
        val outline = when (val r = OutlineFromTaps.build(o.taps.map { TapPoint(it.x, it.y) }, o.imageWidth, o.imageHeight)) {
            is OutlineResult.Refused -> return Classified.Bad(r.message)
            is OutlineResult.Ok -> r.outline
        }
        val vertices = outline.vertices.map { OutlinePoint(it.x, it.y) }
        return when (val b = BoxFit.classify(outline)) {
            is BoxShape.Box -> {
                // The first reading goes on the pair of sides that is longer in the picture. A fixed rule, so the user is shown which side is meant.
                val firstOnPair0 = b.sidePx(0) + b.sidePx(2) >= b.sidePx(1) + b.sidePx(3)
                val first = if (firstOnPair0) 0 else 1
                Classified.Box(outline, b, firstOnPair0, OutlineShape.Box(vertices, b.sideEdges[first], b.sideEdges[1 - first], b.cornerTaps.count { it.rounded }))
            }
            is BoxShape.NotABox -> {
                val n = outline.edgeCount
                val scale = o.scaleEdge?.takeIf { it in 0 until n } ?: OutlineScale.suggestScaleEdge(outline)
                // A chosen check edge is kept even when it is a poor one: the scale step then refuses it with its reason, instead of the choice being dropped silently.
                val check = o.checkEdge?.takeIf { it in 0 until n && it != scale } ?: OutlineScale.suggestCheckEdge(outline, scale)
                Classified.Poly(outline, OutlineShape.Polygon(vertices, b.message, scale, check))
            }
        }
    }

    /** The needs-a-reading list and the export plan for [o] with the readings [r]. */
    public fun evaluate(o: TappedOutline, r: OutlineReadings): OutlineEvaluation {
        val c = classify(o)
        if (c is Classified.Bad) return OutlineEvaluation(OutlineShape.Invalid(c.message), emptyList(), listOf(c.message), null)
        val box = c as? Classified.Box
        val shape: OutlineShape = box?.shape ?: (c as Classified.Poly).shape
        val firstEdge = box?.shape?.firstEdge ?: (c as Classified.Poly).shape.firstEdge
        val secondEdge = box?.shape?.secondEdge ?: (c as Classified.Poly).shape.secondEdge

        val needs = ArrayList<NeedItem>()
        val problems = ArrayList<String>()
        fun need(kind: NeedKind, reading: OutlineReading?, edge: Int?, name: String) {
            val state = when { reading == null -> NeedState.MISSING; reading.usable -> NeedState.DONE; else -> NeedState.NOT_CONFIRMED }
            needs += NeedItem(kind, state, edge, null, reading?.valueMm)
            when {
                reading == null -> problems += "A reading is missing: measure $name with the caliper."
                !reading.confirmation.isAccepted -> problems += "The reading for $name is not confirmed yet. Confirm it, or take it again."
                !reading.usable -> problems += "The value for $name is not a caliper reading above zero. Take it again with the caliper."
            }
        }
        need(NeedKind.FIRST_SIDE, r.first, firstEdge, if (box != null) "the long side of the box (side A)" else "edge A of the outline")
        need(NeedKind.SECOND_SIDE, r.second, secondEdge, if (box != null) "the short side of the box (side B)" else "edge B of the outline")
        need(NeedKind.HEIGHT, r.height, null, "the height of the object")
        if (o.marks.size > TappedOutline.MAX_MARKS) problems += "There are more than ${TappedOutline.MAX_MARKS} marked features. Remove some."
        o.marks.forEachIndexed { i, m ->
            if (m.kind != MarkKind.STANDS_OUT) return@forEachIndexed
            val p = m.protrusionMm
            val ok = p != null && p.isFinite() && p > 0
            // A number above the limit that needs a question is "entered, not confirmed" until the user has said it is in millimetres.
            // The reason is in the problems of the generator below, which refuses the case until then.
            val unconfirmed = ok && CaseSketch.protrusionStatus(p!!) == ProtrusionStatus.NEEDS_UNIT_CHECK && !m.protrusionChecked
            needs += NeedItem(NeedKind.STANDS_OUT, if (!ok) NeedState.MISSING else if (unconfirmed) NeedState.NOT_CONFIRMED else NeedState.DONE, null, i, p?.takeIf { ok })
            if (!ok) problems += "A number is missing: how far marked feature ${i + 1} stands out. Measure it with the caliper and type it."
        }
        if (shape is OutlineShape.Polygon && shape.secondEdge == null) {
            problems += "No other edge runs across edge A, so the scale cannot be checked. Choose another edge for the first reading."
        }

        val first = r.first?.takeIf { it.usable }; val second = r.second?.takeIf { it.usable }; val height = r.height?.takeIf { it.usable }
        if (first == null || second == null) return OutlineEvaluation(shape, needs, problems, null)

        var derived: OutlineDerived? = null
        var plan: OutlineCasePlan? = null
        var nearMisses = emptyList<PlugNearMiss>()
        if (box != null) {
            val l = caliper(first); val w = caliper(second)
            val est = when (val e = BoxFromTaps.estimate(box.box, if (box.firstOnPair0) l else w, if (box.firstOnPair0) w else l)) {
                is TapScaleResult.Ok -> e.value
                is TapScaleResult.NeedsReading -> return OutlineEvaluation(shape, needs, problems + e.message, null)
                is TapScaleResult.Refused -> return OutlineEvaluation(shape, needs, problems + e.message, null)
            }
            // The estimate's frame has x along the larger reading. The case has x along the first reading (the block's length), so turn
            // the frame by a quarter when the first reading is the smaller one (a near-square box). A turn, not a mirror.
            val firstPair = if (box.firstOnPair0) 0 else 1
            val turn = est.lengthAlongSide != firstPair
            fun frame(p: TapPoint): OutlinePoint { val q = est.toMm(p); return if (turn) OutlinePoint(q.y, -q.x) else OutlinePoint(q.x, q.y) }
            val radius = est.cornerRadius
            derived = OutlineDerived(
                box.outline.vertices.map(::frame), radius.valueMm, radius is CornerRadius.AssumedDefault, est.uncertainty.standard,
                est.basis + "; corner radius: " + radius.basis, listOf(first.id, second.id), est.uncertainty,
                OutlineAdjustmentInfo(OutlineAdjustmentKind.BOX_BOTH_READINGS, est.adjustment.disagreementPercent, null, est.adjustment.level == AdjustmentLevel.NOTICE),
            )
            val (cuts, bumps) = features(o.marks, first.valueMm to second.valueMm, ::frame)
            val sketch = CaseSketch(radius.valueMm, cuts, bumps, cornerAssumed = radius is CornerRadius.AssumedDefault)
            // Nothing is left out silently: a feature or a radius that does not fit the measured box refuses the case (ADR-0018 decision 7).
            val bad = sketch.problems(first.valueMm, second.valueMm).map { plain(it) }
            problems += bad
            if (bad.isEmpty()) { plan = OutlineCasePlan.BoxCase(sketch); nearMisses = sketch.nearMisses(first.valueMm, second.valueMm) }
        } else {
            val poly = c as Classified.Poly
            val check = poly.shape.secondEdge ?: return OutlineEvaluation(shape, needs, problems, null)
            val scaled = when (val s = OutlineScale.fromStraightAbove(poly.outline, poly.shape.firstEdge, caliper(first), check, caliper(second))) {
                is TapScaleResult.Ok -> s.value
                is TapScaleResult.NeedsReading -> return OutlineEvaluation(shape, needs, problems + s.message, null)
                is TapScaleResult.Refused -> return OutlineEvaluation(shape, needs, problems + s.message.replace("edge ${poly.shape.firstEdge + 1}", "edge A").replace("Edge ${check + 1}", "Edge B").replace("edge ${check + 1}", "edge B"), null)
            }
            // Marks are placed with the map that placed the outline's own points: the same two scales about the same centre.
            val map = scaled.pictureToMm; val adj = scaled.adjustment
            if (map == null || adj == null) return OutlineEvaluation(shape, needs, problems + "The outline could not be given a size. Check the points and the readings.", null)
            fun frame(p: TapPoint): OutlinePoint { val q = map.toMm(p); return OutlinePoint(q.x, q.y) }
            val basis = scaled.basis
            val info = OutlineAdjustmentInfo(
                when (adj.kind) { AdjustmentKind.PER_AXIS -> OutlineAdjustmentKind.PER_AXIS; AdjustmentKind.UNIFORM_CHECKED -> OutlineAdjustmentKind.UNIFORM_CHECKED; AdjustmentKind.BOX_BOTH_READINGS -> OutlineAdjustmentKind.BOX_BOTH_READINGS },
                adj.disagreementPercent, adj.stretchPercent, adj.level == AdjustmentLevel.NOTICE,
            )
            derived = OutlineDerived(scaled.verticesMm.map { OutlinePoint(it.x, it.y) }, null, false, scaled.uncertainty.standard, basis, scaled.readingIds, scaled.uncertainty, info)
            val (cuts, bumps) = features(o.marks, frame = ::frame)
            val outline = CaseOutline(scaled.verticesMm.map { OutlinePointMm(it.x, it.y) }, height?.let(::caseReading), listOf(caseReading(first), caseReading(second)), basis)
            if (height != null) {
                val bad = outline.problems(cuts, bumps).map { plain(it) }
                problems += bad
                if (bad.isEmpty()) { plan = OutlineCasePlan.PolygonCase(outline, CaseSketch(0.0, cuts, bumps)); nearMisses = outline.nearMisses(cuts, bumps) }
            }
        }
        if (height == null) plan = null
        return OutlineEvaluation(shape, needs, problems.distinct(), derived, plan.takeIf { problems.isEmpty() }, if (problems.isEmpty()) nearMisses else emptyList())
    }

    /**
     * The marks as the generator's cut-outs and bump-out, in the case frame: the bounding box of each dragged rectangle after mapping. ESTIMATED.
     * A "sticks out" rectangle is passed on as dragged, also when it lies over the visible plug outside the outline: the generator
     * takes the footprint from its extent along the edge it meets and refuses a rectangle that meets no edge.
     *
     * [boxMm] (box case: length and width): the object may lie at an angle in the photo, and the bounding box of the turned
     * rectangle is wider along the edge the farther the rectangle reaches across it. For a "sticks out" rectangle the extent along
     * the edge is therefore taken from the part near the edge ([CaseSketch.bumpoutBox]); for an object that is not turned that is the
     * bounding box. In the outline case the picture is not turned by the mapping, and the generator does the same on its slanted edges.
     */
    private fun features(marks: List<OutlineMark>, boxMm: Pair<Double, Double>? = null, frame: (TapPoint) -> OutlinePoint): Pair<List<CaseCutout>, List<CaseBumpout>> {
        val cuts = ArrayList<CaseCutout>(); val bumps = ArrayList<CaseBumpout>()
        for (m in marks) {
            val pts = listOf(TapPoint(m.a.x, m.a.y), TapPoint(m.b.x, m.a.y), TapPoint(m.b.x, m.b.y), TapPoint(m.a.x, m.b.y)).map(frame)
            val x0 = pts.minOf { it.x }; val x1 = pts.maxOf { it.x }; val y0 = pts.minOf { it.y }; val y1 = pts.maxOf { it.y }
            when (m.kind) {
                MarkKind.OPENING_BACK -> cuts += CaseCutout(CutoutRole.CAMERA, x0, y0, x1, y1)
                MarkKind.OPENING_SIDE -> cuts += CaseCutout(CutoutRole.PORT, x0, y0, x1, y1)
                MarkKind.STANDS_OUT -> {
                    val r = if (boxMm == null) doubleArrayOf(x0, y0, x1, y1)
                    else CaseSketch.bumpoutBox(DoubleArray(4) { pts[it].x }, DoubleArray(4) { pts[it].y }, boxMm.first, boxMm.second)
                    bumps += CaseBumpout(BumpoutKind.EDGE, r[0], r[1], r[2], r[3], m.protrusionMm ?: Double.NaN, m.protrusionChecked)
                }
            }
        }
        return cuts to bumps
    }

    /** The generator's reasons are written for the phone case; here the object is any part, and a sentence starts with a capital. */
    internal fun plain(reason: String): String =
        reason.replace("the phone", "the object").replace("phone", "object").replaceFirstChar { it.uppercase() }.let { if (it.endsWith(".")) it else "$it." }

    private fun caliper(r: OutlineReading) = CaliperReading(r.id, r.valueMm, r.confirmation, r.source)
    private fun caseReading(r: OutlineReading) = CaseReading(r.id, r.valueMm, r.confirmation, r.source)
}
