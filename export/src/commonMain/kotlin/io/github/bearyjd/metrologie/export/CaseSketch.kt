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
public data class CaseCutout(val role: CutoutRole, val x0: Double, val y0: Double, val x1: Double, val y1: Double)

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
 * [slack] (rule 2 of [bumpPlacement]).
 *
 * Only the part of the box within [slack] of the edge counts. A box that does not reach the edge is first moved straight across it
 * until it touches (at most [slack], rule 2). On an edge parallel to two sides of the box this is the box's whole extent along the
 * edge, bit for bit, wherever the box lies across it. On an edge at an angle to the box, the corners of the box spread along the edge
 * the farther they are from it; taking all four (as the code did until the review of F6) made the footprint of a box over a long
 * plug several times wider than that of a box on the edge. With the part near the edge only, the upright box around a plug that
 * stands square on the edge gives the plug's width plus at most [slack] times (tan + 1/tan) of the angle between the edge and the
 * box, whatever the plug's length. Limit (ADR-0017): at a small angle that bound is large (17.5 mm at 10 degrees), a side of the box
 * runs within [slack] of the edge for a long way, and the footprint still grows with the reach, only less than before. The part is
 * not made thinner than [slack] because a thinner one makes the footprint of a box drawn a little off the edge narrower than the
 * plug, and a pocket that is too narrow is the worse error. ASSUMED rule, not tried on a print.
 */
internal fun footprintSpan(s: DoubleArray, n: DoubleArray, slack: Double): Pair<Double, Double>? {
    val nMin = n.min(); val nMax = n.max()
    if (nMin > slack || -nMax > slack) return null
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

internal fun bumpPlacement(b: CaseBumpout, lengthMm: Double, widthMm: Double): BumpPlacement =
    when (val side = nearestSide((b.x0 + b.x1) / 2, (b.y0 + b.y1) / 2, lengthMm, widthMm)) {
        Side.LEFT -> BumpPlacement(side, -lengthMm / 2 - b.x1, -lengthMm / 2 - b.x0, b.y0, b.y1, widthMm / 2, lengthMm)
        Side.RIGHT -> BumpPlacement(side, b.x0 - lengthMm / 2, b.x1 - lengthMm / 2, b.y0, b.y1, widthMm / 2, lengthMm)
        Side.TOP -> BumpPlacement(side, -widthMm / 2 - b.y1, -widthMm / 2 - b.y0, b.x0, b.x1, lengthMm / 2, widthMm)
        Side.BOTTOM -> BumpPlacement(side, b.y0 - widthMm / 2, b.y1 - widthMm / 2, b.x0, b.x1, lengthMm / 2, widthMm)
    }

/** Corner radius, cut-outs and bump-outs read from a photo (docs/adr/0015, 0017). All ESTIMATED; the script labels them so. */
public data class CaseSketch(val cornerRadiusMm: Double, val cutouts: List<CaseCutout>, val bumpouts: List<CaseBumpout> = emptyList()) {
    /**
     * Reasons this sketch cannot be exported for a phone of [lengthMm] x [widthMm]; empty when fine. With [dimensionFree] (saving a sketch drawn
     * before the phone is measured) the checks that need the real phone size are skipped for bump-outs (on the phone, at an edge); the rest stay.
     */
    public fun problems(lengthMm: Double, widthMm: Double, dimensionFree: Boolean = false): List<String> = buildList {
        val halfShort = min(lengthMm, widthMm) / 2
        if (!(cornerRadiusMm.isFinite() && cornerRadiusMm in 0.0..halfShort)) add("corner radius ${Fmt.num(cornerRadiusMm)} mm is not between 0 and half the width")
        if (cutouts.size > MAX_CUTOUTS) add("more than $MAX_CUTOUTS cut-outs")
        cutouts.forEachIndexed { i, c ->
            val v = listOf(c.x0, c.y0, c.x1, c.y1)
            when {
                v.any { !it.isFinite() } -> add("cut-out ${i + 1} has a value that is not a number")
                c.x1 - c.x0 < MIN_SIZE || c.y1 - c.y0 < MIN_SIZE -> add("cut-out ${i + 1} (${c.role}) is smaller than $MIN_SIZE mm")
                abs((c.x0 + c.x1) / 2) > lengthMm / 2 || abs((c.y0 + c.y1) / 2) > widthMm / 2 -> add("cut-out ${i + 1} (${c.role}) is centred outside the phone")
                c.x0 < -lengthMm / 2 - EDGE_SLACK || c.x1 > lengthMm / 2 + EDGE_SLACK || c.y0 < -widthMm / 2 - EDGE_SLACK || c.y1 > widthMm / 2 + EDGE_SLACK ->
                    add("cut-out ${i + 1} (${c.role}) sticks out of the phone by more than $EDGE_SLACK mm")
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
                    val p = bumpPlacement(b, lengthMm, widthMm)
                    if (-p.outer <= EDGE_SLACK && p.inner <= EDGE_SLACK) placed = p
                    when {
                        -p.outer > EDGE_SLACK -> add(notAtAnEdge("bump-out $n", "the phone", "it ends ${Fmt.num(-p.outer)} mm short of the nearest edge"))
                        p.inner > EDGE_SLACK -> add(notAtAnEdge("bump-out $n", "the phone", "it is ${Fmt.num(p.inner)} mm away from the nearest edge"))
                        -p.inner >= p.across - EDGE_SLACK -> add(reachesAnotherEdge("bump-out $n", "the phone", "it reaches from one edge across the phone to the opposite edge"))
                        p.lo < -p.half - EDGE_SLACK || p.hi > p.half + EDGE_SLACK ->
                            add("bump-out $n runs past the end of the edge it sits on by more than $EDGE_SLACK mm: a bump-out is built on one edge only, so move it away from the corner")
                    }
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
         * one that meets no edge it is the bounding box too (it is refused by [problems]). ESTIMATED, as every sketched box.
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
            val span = footprintSpan(if (alongY) ys else xs, n, EDGE_SLACK) ?: return all
            return if (alongY) doubleArrayOf(x0, span.first, x1, span.second) else doubleArrayOf(span.first, y0, span.second, y1)
        }
        public const val MAX_CUTOUTS: Int = 12
        public const val MIN_SIZE: Double = 0.5
        public const val EDGE_SLACK: Double = 3.0
    }
}
