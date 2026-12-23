package io.github.bearyjd.metrologie.export

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** What a cut-out is for. Camera goes through the back; the others open a notch in a side wall (height is not visible from above). */
public enum class CutoutRole { CAMERA, BUTTON, PORT, SPEAKER }

/**
 * A cut-out sketched on a photo of the phone's back, in millimetres from the phone's centre: x along the length (right in the
 * picture), y along the width (down in the picture), as the picture shows it. ESTIMATED from pixels, never measured.
 */
public data class CaseCutout(
    val role: CutoutRole, val x0: Double, val y0: Double, val x1: Double, val y1: Double,
    /**
     * Corners of a cut-out tapped point by point (ADR-0019), in the order tapped, same millimetres as the box; empty for a box.
     * When not empty the box is the bounding box of these points: make one with [polygon]. Only a [CutoutRole.CAMERA] opening may have them.
     */
    val points: List<OutlinePointMm> = emptyList(),
) {
    public val isPolygon: Boolean get() = points.isNotEmpty()

    /** The export id is hashed from this text (`ExportSuite.exportId`): for a box it is the text from before [points] existed, so no id changes. */
    override fun toString(): String = "CaseCutout(role=$role, x0=$x0, y0=$y0, x1=$x1, y1=$y1${if (points.isEmpty()) "" else ", points=$points"})"

    public companion object {
        /** A cut-out through the tapped [points] with its bounding box. Whether the points make a usable shape is said by [CaseSketch.problems]. */
        public fun polygon(role: CutoutRole, points: List<OutlinePointMm>): CaseCutout {
            require(points.isNotEmpty()) { "a polygon cut-out needs points" }
            return CaseCutout(role, points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y }, points)
        }
    }
}

/** Where an attached plug stands out of the phone. Only [EDGE] is built (ADR-0017); [BACK] is kept so the data model can hold it, and is refused at export. */
public enum class BumpoutKind { EDGE, BACK }

/**
 * A bump-out sketched on the photo (ADR-0017): the case wall bulges outward around an attached plug and has a pocket inside.
 * The rectangle is the box the user dragged, kept as drawn, in the same phone-centre millimetres as [CaseCutout]. It marks the place
 * where the plug meets an edge of the object and may lie on the object, across the edge, or over the visible plug outside it
 * (ADR-0017, note of 2026-12-19; the rule is [bumpPlacement]). Only its extent ALONG that edge is used: it is the width of the
 * footprint, and it is taken from the part of the box within [CaseSketch.EDGE_SLACK] of the edge ([footprintSpan]). On an edge
 * parallel to the box's sides that is the whole extent, so how far the box reaches across the edge changes nothing. On an edge at an
 * angle to them the footprint is wider than the plug, by a bounded amount at a clear angle and still by part of the reach at a
 * small one (limits in ADR-0017). [protrusionMm] is how far the
 * plug stands out of the phone body: a number the user TYPED from a caliper depth reading, never a captured reading and never taken from the picture.
 * The footprint is ESTIMATED from pixels; the protrusion is ESTIMATED too (typed, PLACEHOLDER uncertainty); the clearance around it
 * is ASSUMED ([CaseDesign.BUMP_CLEARANCE]).
 *
 * [unitChecked]: the user was shown the typed number on the screen where it is typed and confirmed that it is in millimetres. It is
 * asked for, and looked at, only when the number is above [CaseSketch.PROTRUSION_CHECK_ABOVE]. It says nothing about whether the
 * number is right, and it does not make the number a measurement.
 */
public data class CaseBumpout(val kind: BumpoutKind, val x0: Double, val y0: Double, val x1: Double, val y1: Double, val protrusionMm: Double, val unitChecked: Boolean = false) {
    /**
     * The export id is hashed from this text (`ExportSuite.exportId`). Without the confirmation it is the text from before
     * [unitChecked] existed, so the id of an export that has no confirmed number does not change.
     */
    override fun toString(): String = "CaseBumpout(kind=$kind, x0=$x0, y0=$y0, x1=$x1, y1=$y1, protrusionMm=$protrusionMm${if (unitChecked) ", unitChecked=true" else ""})"
}

/** What the limits say about a typed protrusion ([CaseSketch.protrusionStatus]). */
public enum class ProtrusionStatus {
    /** Not a finite number. Refused. */
    NOT_A_NUMBER,
    /** Below [CaseSketch.MIN_PROTRUSION]. Refused. */
    TOO_SMALL,
    /** Within the limits that need no question. */
    PLAIN,
    /** Above [CaseSketch.PROTRUSION_CHECK_ABOVE] and at most [CaseSketch.MAX_PROTRUSION]: used only once the user has confirmed that it is in millimetres. */
    NEEDS_UNIT_CHECK,
    /** Above [CaseSketch.MAX_PROTRUSION]. Refused. */
    TOO_LARGE,
}

/** The four side walls, in the order the cut-out rule tries them on a tie (left = the phone's minimum-x end). */
internal enum class Side { LEFT, RIGHT, TOP, BOTTOM }

/** The side wall nearest the point ([mx], [my]) in phone-centre millimetres: the rule the button and port cut-outs use. */
internal fun nearestSide(mx: Double, my: Double, lengthMm: Double, widthMm: Double): Side {
    val dLeft = mx + lengthMm / 2; val dRight = lengthMm / 2 - mx; val dTop = my + widthMm / 2; val dBottom = widthMm / 2 - my
    return when (minOf(dLeft, dRight, dTop, dBottom)) { dLeft -> Side.LEFT; dRight -> Side.RIGHT; dTop -> Side.TOP; else -> Side.BOTTOM }
}

/**
 * Where the dragged box of an EDGE bump-out lies against the edge it belongs to (box case; the outline case does the same in the
 * frame of a polygon edge, see [OutlinePlan]). The rule, ASSUMED and not tried on a print (ADR-0017, note of 2026-12-19):
 *
 * 1. The edge is the one nearest the box's centre ([nearestSide], the rule the button and port cut-outs use). The distances are
 *    signed, so the rule also holds for a centre outside the object: a box drawn over a plug below the bottom edge has its centre
 *    past that edge, and that edge is the nearest.
 * 2. The box must meet that edge: seen across the edge, it may end at most [CaseSketch.EDGE_SLACK] short of it on the inside
 *    ([outer] at least minus the slack) and may begin at most that far away from it on the outside ([inner] at most the slack).
 *    A box on the object touching the edge, a box across the edge, and a box only over the visible plug all meet it.
 * 2b. Near miss (step F7): a box that misses the edge by more than the slack and by at most [CaseSketch.EDGE_NEAR_MISS], on either
 *    side of it, is accepted too and read exactly as a box on the edge (the same edge, the same footprint), but the user is told
 *    so in a notice ([PlugNearMiss]). It is refused when another edge is about as near ([nearMissAmbiguous]): the
 *    edge is never guessed. Beyond [CaseSketch.EDGE_NEAR_MISS] the box is refused as before.
 * 3. The footprint is the box's extent along the edge ([lo] to [hi]); it must stay on the edge (within the slack of its two ends).
 * 4. How far the box reaches past the edge is not used. How far the plug stands out is the typed number, never the picture.
 * 5. The box must not reach the opposite edge as well (its [inner] face within the slack of that edge, or past it): the edge the plug
 *    is on would then be decided by the centre or by the tie order of [nearestSide], without the user knowing. Refused
 *    ([CaseSketch.reachesAnotherEdge]). E1 refused such a box because it stuck out of the phone; rule 2 removed that check.
 */
internal class BumpPlacement(
    val side: Side,
    /** The box's face nearest the object's middle, seen across the edge: millimetres past the edge, negative while on the object. */
    val inner: Double,
    /** The box's face farthest from the object's middle, seen across the edge: millimetres past the edge, negative while on the object. */
    val outer: Double,
    /** The footprint: the box's extent along the edge, in phone-centre millimetres. */
    val lo: Double, val hi: Double,
    /** Half the length of the edge. */
    val half: Double,
    /** The object's size across the edge: the distance from the edge to the opposite one. */
    val across: Double,
)

/**
 * The footprint of a dragged box on an edge: its extent along the edge, from the corners of the box in the edge's frame, in order
 * round the box ([s] along the edge, [n] across it, positive out of the object). Null when the box does not meet the edge within
 * [reach] (rule 2 of [bumpPlacement]; [reach] is [slack] by default, and [CaseSketch.EDGE_NEAR_MISS] where a near miss is
 * accepted, rule 2b).
 *
 * Only the part of the box within [slack] of the edge counts. A box that does not reach the edge is first moved straight across it
 * until it touches (at most [reach]), so a box that
 * misses the edge gives the footprint of the same box on the edge. On an edge parallel to two sides of the box this is the box's whole extent along the
 * edge, bit for bit, wherever the box lies across it. On an edge at an angle to the box, the corners of the box spread along the edge
 * the farther they are from it; taking all four (as the code did until the review of F6) made the footprint of a box over a long
 * plug several times wider than that of a box on the edge. With the part near the edge only, the upright box around a plug that
 * stands square on the edge gives the plug's width plus at most [slack] times (tan + 1/tan) of the angle between the edge and the
 * box, whatever the plug's length. Limit (ADR-0017): at a small angle that bound is large (17.5 mm at 10 degrees), a side of the box
 * runs within [slack] of the edge for a long way, and the footprint still grows with the reach, only less than before. The part is
 * not made thinner than [slack] because a thinner one makes the footprint of a box drawn a little off the edge narrower than the
 * plug, and a pocket that is too narrow is the worse error. ASSUMED rule, not tried on a print.
 */
internal fun footprintSpan(s: DoubleArray, n: DoubleArray, slack: Double, reach: Double = slack): Pair<Double, Double>? {
    val nMin = n.min(); val nMax = n.max()
    if (nMin > reach || -nMax > reach) return null
    val from = min(nMax, 0.0) - slack; val to = max(nMin, 0.0) + slack
    var lo = Double.MAX_VALUE; var hi = -Double.MAX_VALUE
    for (i in s.indices) {
        val k = (i + 1) % s.size
        if (n[i] in from..to) { lo = min(lo, s[i]); hi = max(hi, s[i]) }
        for (c in doubleArrayOf(from, to)) {
            val di = n[i] - c; val dk = n[k] - c
            if ((di < 0 && dk > 0) || (di > 0 && dk < 0)) { val v = s[i] + (s[k] - s[i]) * (di / (di - dk)); lo = min(lo, v); hi = max(hi, v) }
        }
    }
    return if (lo <= hi) lo to hi else null
}

internal fun bumpPlacement(b: CaseBumpout, lengthMm: Double, widthMm: Double, onSide: Side? = null): BumpPlacement =
    when (val side = onSide ?: nearestSide((b.x0 + b.x1) / 2, (b.y0 + b.y1) / 2, lengthMm, widthMm)) {
        Side.LEFT -> BumpPlacement(side, -lengthMm / 2 - b.x1, -lengthMm / 2 - b.x0, b.y0, b.y1, widthMm / 2, lengthMm)
        Side.RIGHT -> BumpPlacement(side, b.x0 - lengthMm / 2, b.x1 - lengthMm / 2, b.y0, b.y1, widthMm / 2, lengthMm)
        Side.TOP -> BumpPlacement(side, -widthMm / 2 - b.y1, -widthMm / 2 - b.y0, b.x0, b.x1, lengthMm / 2, widthMm)
        Side.BOTTOM -> BumpPlacement(side, b.y0 - widthMm / 2, b.y1 - widthMm / 2, b.x0, b.x1, lengthMm / 2, widthMm)
    }

/**
 * How far a box misses an edge, seen across it: 0 when it touches or crosses the edge's line, else the gap between the line and the
 * box's nearest face ([inner] and [outer] as in [BumpPlacement]).
 */
internal fun missDistance(inner: Double, outer: Double): Double = max(0.0, max(inner, -outer))

/**
 * True when a box that misses the edge of [p] by [miss] (a near miss, rule 2b of [bumpPlacement]) is about as near another edge, so
 * which edge the plug is on would be a guess. Another edge counts when the box could be read on it (it misses that edge by at most
 * [CaseSketch.EDGE_NEAR_MISS] and its extent along it stays on that edge, within the slack) and it misses it by less than [miss]
 * plus [CaseSketch.EDGE_SLACK]: the slack is what a drag is allowed to be off without a word, so a difference smaller than that
 * does not tell two edges apart. This is the case near a corner, and the case of a box whose centre is nearest one edge while
 * the box itself touches another. ASSUMED rule, not tried on a device.
 */
internal fun nearMissAmbiguous(b: CaseBumpout, p: BumpPlacement, miss: Double, lengthMm: Double, widthMm: Double): Boolean =
    Side.entries.any { other ->
        if (other == p.side) return@any false
        val q = bumpPlacement(b, lengthMm, widthMm, other)
        val d = missDistance(q.inner, q.outer)
        d <= CaseSketch.EDGE_NEAR_MISS && q.lo >= -q.half - CaseSketch.EDGE_SLACK && q.hi <= q.half + CaseSketch.EDGE_SLACK && d < miss + CaseSketch.EDGE_SLACK
    }

/**
 * A bump-out box that missed the edge by a few millimetres and was read on the nearest edge all the same (rule 2b of [bumpPlacement]):
 * the facts of the notice, so a screen can word it from its own string resources. [sentence] is the English text of the exported files.
 */
public data class PlugNearMiss(
    /** Which bump-out, counted from 1. */
    val number: Int,
    /** How far the box missed the edge, in millimetres, already rounded for display ([CaseSketch.MM_DECIMALS]). */
    val distanceMm: String,
    /** The box lies on the object and ends short of the edge; otherwise it lies outside the object. */
    val inside: Boolean,
) {
    /**
     * The same sentence for the box and the outline case. It makes no claim: the footprint stays ESTIMATED from a drag, and whether
     * the bulge is where the plug is has not been checked by anything. The app's `plug_notice_*` strings say the same (tested).
     */
    public val sentence: String get() =
        "bump-out $number: the plug box was $distanceMm mm from the nearest edge (${if (inside) "it ended short of the edge" else "it lay outside the edge"}), " +
            "so the bulge is built at that edge and the width of the box along the edge was used. Check that the case bulge is where the plug is. " +
            "The place and width of the bulge are an estimate from a box dragged on a photo, not a measurement"
}

/** Corner radius, cut-outs and bump-outs read from a photo (docs/adr/0015, 0017). All ESTIMATED, except a radius with [cornerAssumed]; the script labels them so. */
public data class CaseSketch(
    val cornerRadiusMm: Double, val cutouts: List<CaseCutout>, val bumpouts: List<CaseBumpout> = emptyList(),
    /** No rounding was found or tapped on the photo: [cornerRadiusMm] is a default the app took, ASSUMED and not an estimate. */
    val cornerAssumed: Boolean = false,
) {
    /** The text goes into the export id ([ExportSuite.exportId]), so a sketch with an estimated radius keeps the text, and the id, it always had. */
    override fun toString(): String =
        "CaseSketch(cornerRadiusMm=$cornerRadiusMm, cutouts=$cutouts, bumpouts=$bumpouts" + (if (cornerAssumed) ", cornerAssumed=true)" else ")")

    /**
     * Reasons this sketch cannot be exported for a phone of [lengthMm] x [widthMm]; empty when fine. With [dimensionFree] (saving a sketch drawn
     * before the phone is measured) the checks that need the real phone size are skipped for bump-outs (on the phone, at an edge); the rest stay.
     */
    public fun problems(lengthMm: Double, widthMm: Double, dimensionFree: Boolean = false): List<String> = check(lengthMm, widthMm, dimensionFree, null)

    /**
     * What the user must be told about a sketch that IS exported for a phone of [lengthMm] x [widthMm]: for a bump-out box that
     * missed the edge by more than [EDGE_SLACK] and at most [EDGE_NEAR_MISS], that the bulge was built at the nearest edge all the
     * same ([PlugNearMiss.sentence]). Empty when there is nothing to say and when the sketch has [problems] (nothing is built then). A
     * notice is not an error and not a claim that the bulge is in the right place.
     */
    public fun notices(lengthMm: Double, widthMm: Double): List<String> = nearMisses(lengthMm, widthMm).map { it.sentence }

    /** The facts behind [notices], for a screen that words them itself. */
    public fun nearMisses(lengthMm: Double, widthMm: Double): List<PlugNearMiss> {
        val found = ArrayList<PlugNearMiss>()
        return if (check(lengthMm, widthMm, false, found).isEmpty()) found else emptyList()
    }

    /**
     * What is wrong with a sketch whose tapped cut-out, together with the others, would cut a piece of the case loose on a phone of [lengthMm] x [widthMm]
     * ([CutoutPolygon.cutsLoose]); null when nothing is, when the sketch has [problems], and for a sketch without a tapped shape. Not one
     * of the [problems]: it depends on the phone's size, and a caliper reading can still change that after the sketch was
     * saved. The app refuses such a sketch before the project is made and when the saved sketch is edited; an export then only leaves out the case STL and 3MF.
     */
    public fun looseProblem(lengthMm: Double, widthMm: Double): String? =
        if (cutouts.none { it.isPolygon } || problems(lengthMm, widthMm).isNotEmpty() || !CutoutPolygon.cutsLoose(cutouts, cornerRadiusMm, lengthMm, widthMm)) null
        else "cut-outs at the edge of the phone would together cut a piece of the case loose: move one of them, or keep the shape inside the edge"

    private fun usableBox(c: CaseCutout): Boolean = !c.isPolygon && listOf(c.x0, c.y0, c.x1, c.y1).all { it.isFinite() } && c.x1 - c.x0 >= MIN_SIZE && c.y1 - c.y0 >= MIN_SIZE

    private fun check(lengthMm: Double, widthMm: Double, dimensionFree: Boolean, nearMisses: MutableList<PlugNearMiss>?): List<String> = buildList {
        val halfShort = min(lengthMm, widthMm) / 2
        if (!(cornerRadiusMm.isFinite() && cornerRadiusMm in 0.0..halfShort)) add("corner radius ${Fmt.num(cornerRadiusMm)} mm is not between 0 and half the width")
        if (cutouts.size > MAX_CUTOUTS) add("more than $MAX_CUTOUTS cut-outs")
        cutouts.forEachIndexed { i, c ->
            val v = listOf(c.x0, c.y0, c.x1, c.y1)
            if (c.isPolygon) CutoutPolygon.problem(c)?.let { add("cut-out ${i + 1} (${c.role}) $it"); return@forEachIndexed }
            when {
                v.any { !it.isFinite() } -> add("cut-out ${i + 1} has a value that is not a number")
                c.x1 - c.x0 < MIN_SIZE || c.y1 - c.y0 < MIN_SIZE -> add("cut-out ${i + 1} (${c.role}) is smaller than $MIN_SIZE mm")
                abs((c.x0 + c.x1) / 2) > lengthMm / 2 || abs((c.y0 + c.y1) / 2) > widthMm / 2 -> add("cut-out ${i + 1} (${c.role}) is centred outside the phone")
                c.x0 < -lengthMm / 2 - EDGE_SLACK || c.x1 > lengthMm / 2 + EDGE_SLACK || c.y0 < -widthMm / 2 - EDGE_SLACK || c.y1 > widthMm / 2 + EDGE_SLACK ->
                    add("cut-out ${i + 1} (${c.role}) sticks out of the phone by more than $EDGE_SLACK mm")
            }
        }
        // A tapped shape next to another opening (ADR-0019). Boxes among themselves are not looked at: what they export must not change.
        val shapes = cutouts.map { it.isPolygon && CutoutPolygon.problem(it) == null }
        if (cutouts.size <= MAX_CUTOUTS) cutouts.forEachIndexed { i, a ->
            for (j in i + 1 until cutouts.size) {
                val b = cutouts[j]
                if (a.role != CutoutRole.CAMERA || b.role != CutoutRole.CAMERA || !(shapes[i] || shapes[j]) || !(shapes[i] || usableBox(a)) || !(shapes[j] || usableBox(b))) continue
                if (CutoutPolygon.tooClose(a, b))
                    add("cut-outs ${i + 1} and ${j + 1} (${CutoutRole.CAMERA}) overlap or leave a strip of case thinner than ${Fmt.num(CutoutPolygon.MIN_STRIP_MM)} mm between them: tap one shape round both, or move them apart")
            }
        }
        if (bumpouts.size > MAX_BUMPOUTS) add("more than $MAX_BUMPOUTS bump-out")
        bumpouts.forEachIndexed { i, b ->
            val n = i + 1
            val v = listOf(b.x0, b.y0, b.x1, b.y1, b.protrusionMm)
            var placed: BumpPlacement? = null // set when the box meets an edge
            when {
                v.any { !it.isFinite() } -> { add("bump-out $n has a value that is not a number"); return@forEachIndexed }
                b.kind == BumpoutKind.BACK -> { add("bump-out $n: a plug that stands out of the back is not built yet; only a plug on an edge is"); return@forEachIndexed }
                b.x1 - b.x0 < MIN_SIZE || b.y1 - b.y0 < MIN_SIZE -> add("bump-out $n is smaller than $MIN_SIZE mm")
                dimensionFree -> {}
                else -> {
                    // The dragged box may lie on the phone, across the edge or over the visible plug outside it: see [bumpPlacement].
                    // A box that misses the edge by a few millimetres is read on that edge all the same, with a notice (rule 2b).
                    val p = bumpPlacement(b, lengthMm, widthMm)
                    val miss = missDistance(p.inner, p.outer); val nearMiss = miss > EDGE_SLACK && miss <= EDGE_NEAR_MISS
                    val ambiguous = nearMiss && nearMissAmbiguous(b, p, miss, lengthMm, widthMm)
                    if (miss <= EDGE_NEAR_MISS && !ambiguous) placed = p
                    var refused = true
                    when {
                        ambiguous -> add(nearMoreThanOneEdge("bump-out $n", "the phone", miss))
                        -p.outer > EDGE_NEAR_MISS -> add(notAtAnEdge("bump-out $n", "the phone", "it ends ${Fmt.num(-p.outer, MM_DECIMALS)} mm short of the nearest edge"))
                        p.inner > EDGE_NEAR_MISS -> add(notAtAnEdge("bump-out $n", "the phone", "it is ${Fmt.num(p.inner, MM_DECIMALS)} mm away from the nearest edge"))
                        -p.inner >= p.across - EDGE_SLACK -> add(reachesAnotherEdge("bump-out $n", "the phone", "it reaches from one edge across the phone to the opposite edge"))
                        p.lo < -p.half - EDGE_SLACK || p.hi > p.half + EDGE_SLACK ->
                            add("bump-out $n runs past the end of the edge it sits on by more than $EDGE_SLACK mm: a bump-out is built on one edge only, so move it away from the corner")
                        else -> refused = false
                    }
                    if (nearMiss && !refused) nearMisses?.add(nearMiss(n, miss, inside = p.outer < 0))
                }
            }
            protrusionProblem("bump-out $n", b)?.let { add(it) }
            // Overlap with a cut-out. Two tests, one sentence:
            // (a) the drawn boxes overlap (the E1 rule);
            // (b) the bump-out and an opening in a side wall are built on the same edge and their extents along it overlap. Both are
            //     built at the edge wherever their boxes lie across it, so (a) alone misses a box drawn only over the visible plug
            //     with the port drawn on the phone at the same place: the usual case, the plug sits in the port. The opening would
            //     cut through the walls of the bulge. Needs the phone's size, so it is skipped with [dimensionFree].
            val at = placed
            cutouts.forEachIndexed { j, c ->
                val boxes = c.x0 < b.x1 && b.x0 < c.x1 && c.y0 < b.y1 && b.y0 < c.y1
                val onEdge = at != null && c.role != CutoutRole.CAMERA && listOf(c.x0, c.y0, c.x1, c.y1).all { it.isFinite() } &&
                    nearestSide((c.x0 + c.x1) / 2, (c.y0 + c.y1) / 2, lengthMm, widthMm) == at.side &&
                    (if (at.side == Side.LEFT || at.side == Side.RIGHT) c.y0 < at.hi && at.lo < c.y1 else c.x0 < at.hi && at.lo < c.x1)
                if (boxes || onEdge) add("bump-out $n overlaps cut-out ${j + 1} (${c.role}): move one of them")
            }
        }
    }

    public companion object {
        public const val MAX_BUMPOUTS: Int = 1
        /** ASSUMED lower limit: under 0.5 mm the bulge is inside the fit gap and the 0.3 mm mesh step. */
        public const val MIN_PROTRUSION: Double = 0.5

        /**
         * ASSUMED: a typed protrusion above this is used only after the user has confirmed, on the screen where it is typed, that the
         * number is in millimetres ([CaseBumpout.unitChecked]). Up to and including this value nothing is asked.
         *
         * Until 2026-12-19 this was a hard ceiling (20 mm, chosen in step E1 to catch a typing slip). On that day the owner measured
         * the plug of a real phone with a caliper: it stands out 22.27 mm, and the number was refused. A real measurement must not
         * be refused by a guess, so the guard against a slip is now a question, not a refusal. The value itself was kept: it is
         * still only a guess at where a plug ends and a slip begins.
         */
        public const val PROTRUSION_CHECK_ABOVE: Double = 20.0

        /**
         * ASSUMED hard limit, not verified by anything: 4 times [PROTRUSION_CHECK_ABOVE]. The one plug that has been measured stands
         * out 22.27 mm; nothing is known about other plugs, so the limit is set well above it. A number above 80 mm is more likely a
         * missing decimal point (2227 typed for 22.27), a number in another unit, or the length of a cable than a rigid plug that a
         * case wall is to enclose, and it is refused. A longer real plug would need this limit changed, with the reason recorded.
         */
        public const val MAX_PROTRUSION: Double = 80.0

        /** What the limits say about a typed protrusion of [mm] millimetres. Whether the user has confirmed the unit is not looked at here. */
        public fun protrusionStatus(mm: Double): ProtrusionStatus = when {
            !mm.isFinite() -> ProtrusionStatus.NOT_A_NUMBER
            mm < MIN_PROTRUSION -> ProtrusionStatus.TOO_SMALL
            mm <= PROTRUSION_CHECK_ABOVE -> ProtrusionStatus.PLAIN
            mm <= MAX_PROTRUSION -> ProtrusionStatus.NEEDS_UNIT_CHECK
            else -> ProtrusionStatus.TOO_LARGE
        }

        /** True when [b]'s typed protrusion may be used: within the limits and, above [PROTRUSION_CHECK_ABOVE], confirmed to be in millimetres. */
        public fun protrusionUsable(b: CaseBumpout): Boolean = when (protrusionStatus(b.protrusionMm)) {
            ProtrusionStatus.PLAIN -> true
            ProtrusionStatus.NEEDS_UNIT_CHECK -> b.unitChecked
            else -> false
        }

        /** Part of the sentence that asks for the unit to be confirmed; the screens that ask the question themselves look for it. */
        public const val UNIT_CHECK_PHRASE: String = "confirm that the number is in millimetres"

        /** Why [b]'s typed protrusion cannot be used, or null when it can. [name] is "bump-out 1". The same sentence for the box and the outline case. */
        internal fun protrusionProblem(name: String, b: CaseBumpout): String? = when (protrusionStatus(b.protrusionMm)) {
            ProtrusionStatus.PLAIN -> null
            ProtrusionStatus.NEEDS_UNIT_CHECK ->
                if (b.unitChecked) null
                else "$name: how far the plug stands out was typed as ${Fmt.num(b.protrusionMm)}, which is more than ${Fmt.num(PROTRUSION_CHECK_ABOVE)} mm; on the screen where it is typed, $UNIT_CHECK_PHRASE, or type it again"
            else ->
                "$name: how far the plug stands out must be between ${Fmt.num(MIN_PROTRUSION)} and ${Fmt.num(MAX_PROTRUSION)} mm (typed ${Fmt.num(b.protrusionMm)}); below $MIN_PROTRUSION mm is inside the fit gap, above ${Fmt.num(MAX_PROTRUSION)} mm is more likely a typing slip (a missing decimal point, or another unit) than a plug"
        }

        /** The notice for a dragged box that missed the edge by [mm] (more than [EDGE_SLACK], at most [EDGE_NEAR_MISS]) and was read on that edge all the same. */
        internal fun nearMiss(number: Int, mm: Double, inside: Boolean): PlugNearMiss = PlugNearMiss(number, Fmt.num(mm, MM_DECIMALS), inside)

        /** The refusal for a near miss ([mm] from the edge nearest the box's centre) with another edge about as near. [where] as in [notAtAnEdge]. */
        internal fun nearMoreThanOneEdge(name: String, where: String, mm: Double): String =
            "$name is not at an edge of $where (it is ${Fmt.num(mm, MM_DECIMALS)} mm from the nearest edge) and another edge is about as near, so it is not clear which edge the plug is on: " +
                "drag the box over the place where the plug meets the edge of $where; the box may reach past the edge"

        /** The refusal for a dragged box that does not meet any edge. It says what to do. [where] is "the phone" or "the outline". */
        internal fun notAtAnEdge(name: String, where: String, how: String): String =
            "$name is not at an edge of $where ($how): drag the box over the place where the plug meets the edge of $where; the box may reach past the edge"

        /**
         * The refusal for a dragged box that meets the edge it is read on and another one on the far side as well (rule 5 of
         * [bumpPlacement]; in the outline case, a box that also sticks out of the outline somewhere else). [where] as in [notAtAnEdge].
         */
        internal fun reachesAnotherEdge(name: String, where: String, how: String): String =
            "$name is at more than one edge of $where ($how), so it is not clear which edge the plug is on: drag the box over the place where the plug meets one edge of $where; the box may reach past that edge, but not across $where"

        /**
         * The box to pass on for a "sticks out" rectangle that was dragged on a photo in which the object lies at an angle: [xs],
         * [ys] are its four corners in phone-centre millimetres, in order round the rectangle, for a phone of [lengthMm] x [widthMm].
         * Returns x0, y0, x1, y1.
         *
         * The bounding box of the turned rectangle is wider along the edge the farther the rectangle reaches across it, so along
         * the edge (the one nearest the bounding box's centre, [nearestSide]) the extent is the footprint of [footprintSpan]: the
         * part of the rectangle within [EDGE_SLACK] of the edge. Across the edge it stays the bounding box, so the rule of
         * [bumpPlacement] sees the true reach. For a rectangle that is not turned the result is the bounding box, bit for bit; for
         * one that is farther than [EDGE_NEAR_MISS] from the edge it is the bounding box too (it is refused by [problems]). ESTIMATED, as every sketched box.
         */
        public fun bumpoutBox(xs: DoubleArray, ys: DoubleArray, lengthMm: Double, widthMm: Double): DoubleArray {
            val x0 = xs.min(); val x1 = xs.max(); val y0 = ys.min(); val y1 = ys.max()
            val all = doubleArrayOf(x0, y0, x1, y1)
            if (all.any { !it.isFinite() } || !lengthMm.isFinite() || !widthMm.isFinite()) return all
            val side = nearestSide((x0 + x1) / 2, (y0 + y1) / 2, lengthMm, widthMm)
            val alongY = side == Side.LEFT || side == Side.RIGHT
            val n = when (side) {
                Side.LEFT -> DoubleArray(xs.size) { -lengthMm / 2 - xs[it] }
                Side.RIGHT -> DoubleArray(xs.size) { xs[it] - lengthMm / 2 }
                Side.TOP -> DoubleArray(ys.size) { -widthMm / 2 - ys[it] }
                Side.BOTTOM -> DoubleArray(ys.size) { ys[it] - widthMm / 2 }
            }
            val span = footprintSpan(if (alongY) ys else xs, n, EDGE_SLACK, EDGE_NEAR_MISS) ?: return all
            return if (alongY) doubleArrayOf(x0, span.first, x1, span.second) else doubleArrayOf(span.first, y0, span.second, y1)
        }
        public const val MAX_CUTOUTS: Int = 12
        public const val MIN_SIZE: Double = 0.5
        /**
         * How far a sketched box may be off an edge without a word: a cut-out may stick out of the object by this much, and a
         * bump-out box may miss the edge by this much (rule 2 of [bumpPlacement]). ASSUMED, no data.
         */
        public const val EDGE_SLACK: Double = 3.0

        /**
         * ASSUMED, no data behind the value: a bump-out box that misses the edge by more than [EDGE_SLACK] and by at most this many
         * millimetres is still read on the nearest edge, and the user is told so ([PlugNearMiss], step F7).
         *
         * Why there is a second band at all: on 2026-12-19 the owner dragged the box over the visible plug on the phone and it was
         * refused for being 5.2 mm from the edge. A finger drag on a photo misses by that much easily, and the tapped outline had
         * been adjusted to the caliper readings by 7 percent (step F5), which moves the edge under a mark that was drawn before.
         * Why 15: it is about three times the one miss that has been seen, and five times the slack. That is all; one run is not
         * a distribution, and the right value is not known. A larger miss is more likely a box drawn on the wrong thing (a button,
         * a camera, a shadow, a neighbouring object) or on the wrong side of a small object than a plug box that slipped, and
         * building a bulge for it at "the nearest edge" would be a guess the user did not make; it stays refused, with what to do.
         * A notice is not a refusal and not a claim: nothing here says the bulge is in the right place.
         */
        public const val EDGE_NEAR_MISS: Double = 15.0

        /**
         * Decimals of a distance in a bump-out message. A box dragged with a finger on a photo is not known to a tenth of a
         * millimetre; more digits (the run of 2026-12-19 showed "5.232393 mm") would be arithmetic, not accuracy. The number the
         * user typed for how far the plug stands out is shown as typed, not rounded: it is their input.
         */
        internal const val MM_DECIMALS: Int = 1
    }
}
