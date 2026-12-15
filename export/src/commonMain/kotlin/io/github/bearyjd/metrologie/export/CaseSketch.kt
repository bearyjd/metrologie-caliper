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

private fun CaseCutout.overlaps(o: CaseCutout): Boolean =
    maxOf(minOf(x0, x1), minOf(o.x0, o.x1)) < minOf(maxOf(x0, x1), maxOf(o.x0, o.x1)) &&
        maxOf(minOf(y0, y1), minOf(o.y0, o.y1)) < minOf(maxOf(y0, y1), maxOf(o.y0, o.y1))

/**
 * Corner radius and cut-outs read from a photo (docs/adr/0015). The cut-outs are ESTIMATED; so is the radius when
 * [cornerRadiusFitted] is true. When it is false no radius could be fitted to the photo and [cornerRadiusMm] is the default the
 * person saw and accepted: ASSUMED, not estimated. A sketch exists only once the user has confirmed every cut-out (export.json
 * says so), so build one from nothing else.
 */
public data class CaseSketch(val cornerRadiusMm: Double, val cutouts: List<CaseCutout>, val cornerRadiusFitted: Boolean = true) {
    /** Reasons this sketch cannot be exported for a phone of [lengthMm] x [widthMm]; empty when fine. */
    public fun problems(lengthMm: Double, widthMm: Double): List<String> = buildList {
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
    }

    /**
     * How many openings the case has: cut-outs whose rectangles overlap (directly or through a third) are one opening, because
     * the case has one hole where they cut the same material. Rectangles that only touch stay separate.
     */
    public val openingCount: Int by lazy(LazyThreadSafetyMode.NONE) {
        val group = IntArray(cutouts.size) { it }
        fun root(i: Int): Int { var r = i; while (group[r] != r) r = group[r]; return r }
        for (i in cutouts.indices) for (j in i + 1 until cutouts.size) if (cutouts[i].overlaps(cutouts[j])) group[root(i)] = root(j)
        cutouts.indices.map(::root).toSet().size
    }

    public companion object {
        public const val MAX_CUTOUTS: Int = 12
        public const val MIN_SIZE: Double = 0.5
        public const val EDGE_SLACK: Double = 3.0
    }
}
