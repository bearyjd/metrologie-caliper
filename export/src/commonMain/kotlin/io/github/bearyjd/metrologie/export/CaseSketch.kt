package io.github.bearyjd.metrologie.export

import kotlin.math.abs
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
 * The footprint is the plug seen from the back, in the same phone-centre millimetres as [CaseCutout]. [protrusionMm] is how far the plug
 * stands out of the phone body: a number the user TYPED from a caliper depth reading, never a captured reading. The footprint is ESTIMATED
 * from pixels; the protrusion is ESTIMATED too (typed, PLACEHOLDER uncertainty); the clearance around it is ASSUMED ([CaseDesign.BUMP_CLEARANCE]).
 */
public data class CaseBumpout(val kind: BumpoutKind, val x0: Double, val y0: Double, val x1: Double, val y1: Double, val protrusionMm: Double)

/** The four side walls, in the order the cut-out rule tries them on a tie (left = the phone's minimum-x end). */
internal enum class Side { LEFT, RIGHT, TOP, BOTTOM }

/** The side wall nearest the point ([mx], [my]) in phone-centre millimetres: the rule the button and port cut-outs use. */
internal fun nearestSide(mx: Double, my: Double, lengthMm: Double, widthMm: Double): Side {
    val dLeft = mx + lengthMm / 2; val dRight = lengthMm / 2 - mx; val dTop = my + widthMm / 2; val dBottom = widthMm / 2 - my
    return when (minOf(dLeft, dRight, dTop, dBottom)) { dLeft -> Side.LEFT; dRight -> Side.RIGHT; dTop -> Side.TOP; else -> Side.BOTTOM }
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
            when {
                v.any { !it.isFinite() } -> { add("bump-out $n has a value that is not a number"); return@forEachIndexed }
                b.kind == BumpoutKind.BACK -> { add("bump-out $n: a plug that stands out of the back is not built yet; only a plug on an edge is"); return@forEachIndexed }
                b.x1 - b.x0 < MIN_SIZE || b.y1 - b.y0 < MIN_SIZE -> add("bump-out $n is smaller than $MIN_SIZE mm")
                dimensionFree -> {}
                abs((b.x0 + b.x1) / 2) > lengthMm / 2 || abs((b.y0 + b.y1) / 2) > widthMm / 2 -> add("bump-out $n is centred outside the phone")
                b.x0 < -lengthMm / 2 - EDGE_SLACK || b.x1 > lengthMm / 2 + EDGE_SLACK || b.y0 < -widthMm / 2 - EDGE_SLACK || b.y1 > widthMm / 2 + EDGE_SLACK ->
                    add("bump-out $n sticks out of the phone by more than $EDGE_SLACK mm")
                else -> {
                    val gap = when (nearestSide((b.x0 + b.x1) / 2, (b.y0 + b.y1) / 2, lengthMm, widthMm)) {
                        Side.LEFT -> b.x0 + lengthMm / 2; Side.RIGHT -> lengthMm / 2 - b.x1; Side.TOP -> b.y0 + widthMm / 2; Side.BOTTOM -> widthMm / 2 - b.y1
                    }
                    if (gap > EDGE_SLACK) add("bump-out $n is not at an edge of the phone (${Fmt.num(gap)} mm away): a plug on an edge stands out of that edge, so draw its footprint touching the edge")
                }
            }
            if (b.protrusionMm !in MIN_PROTRUSION..MAX_PROTRUSION)
                add("bump-out $n: how far the plug stands out must be between ${Fmt.num(MIN_PROTRUSION)} and ${Fmt.num(MAX_PROTRUSION)} mm (typed ${Fmt.num(b.protrusionMm)}); below $MIN_PROTRUSION mm is inside the fit gap, above $MAX_PROTRUSION mm is more likely a typing slip such as centimetres for millimetres")
            cutouts.forEachIndexed { j, c ->
                if (c.x0 < b.x1 && b.x0 < c.x1 && c.y0 < b.y1 && b.y0 < c.y1) add("bump-out $n overlaps cut-out ${j + 1} (${c.role}): move one of them")
            }
        }
    }

    public companion object {
        public const val MAX_BUMPOUTS: Int = 1
        /** ASSUMED limits: under 0.5 mm the bulge is inside the fit gap and the 0.3 mm mesh step; over 20 mm is far more than a plug and most likely a unit slip. */
        public const val MIN_PROTRUSION: Double = 0.5
        public const val MAX_PROTRUSION: Double = 20.0
        public const val MAX_CUTOUTS: Int = 12
        public const val MIN_SIZE: Double = 0.5
        public const val EDGE_SLACK: Double = 3.0
    }
}
