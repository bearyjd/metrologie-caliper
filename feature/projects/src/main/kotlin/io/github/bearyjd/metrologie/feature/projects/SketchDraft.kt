package io.github.bearyjd.metrologie.feature.projects

import io.github.bearyjd.metrologie.export.BumpoutKind
import io.github.bearyjd.metrologie.export.CaseBumpout
import io.github.bearyjd.metrologie.export.CaseCutout
import io.github.bearyjd.metrologie.export.CaseSketch
import io.github.bearyjd.metrologie.export.CutoutPolygon
import io.github.bearyjd.metrologie.export.CutoutRole
import io.github.bearyjd.metrologie.export.OutlinePointMm
import kotlin.math.sqrt

/** What a marking on the phone sketch is for: the cut-out roles, and the bump-out for an attached plug (ADR-0017). */
enum class SketchRole { CAMERA, BUTTON, PORT, SPEAKER, BUMPOUT }

/** One marking of the sketch, in millimetres from the phone's centre as in [CaseCutout]. ESTIMATED from pixels, never measured. */
data class SketchMark(
    val role: SketchRole, val x0: Double, val y0: Double, val x1: Double, val y1: Double,
    /** Corners of a camera cut-out tapped point by point (ADR-0019); the box is then their bounding box. Empty for a dragged box. */
    val points: List<OutlinePointMm> = emptyList(),
    /** How far the plug stands out, exactly as typed (it may be unfinished or no number); unused for the other roles. */
    val protrusion: String = "",
    /** The user answered "Yes, use it" to the check that the typed number is in millimetres; cleared whenever the text changes. */
    val unitChecked: Boolean = false,
)

/**
 * The phone sketch as it is kept with the [WizardDraft]: numbers only. The photo, the four corner taps on it and a shape that was not
 * finished are not here, and no name or path of the photo is (OQ-44). [lengthMm] and [widthMm] are the typed sizes that gave the
 * sketch its scale (ASSUMED, not a caliper reading).
 */
data class SketchDraft(val lengthMm: Double, val widthMm: Double, val radiusMm: Double, val radiusUnsure: Boolean, val marks: List<SketchMark> = emptyList()) {
    /**
     * The sketch for other typed sizes. The scale comes only from the typed sizes (the four tapped corners ARE the length and the width),
     * so the same taps on the same photo have these places: along the length by one ratio, across by the other. The corner radius, one
     * number for both directions, takes the mean ratio (ASSUMED). How far a plug stands out was typed in millimetres and stays.
     */
    fun forSize(lengthMm: Double, widthMm: Double): SketchDraft {
        if (lengthMm == this.lengthMm && widthMm == this.widthMm) return this
        if (!(lengthMm > 0 && widthMm > 0 && lengthMm.isFinite() && widthMm.isFinite())) return this
        val kx = lengthMm / this.lengthMm; val ky = widthMm / this.widthMm
        return SketchDraft(lengthMm, widthMm, radiusMm * sqrt(kx * ky), radiusUnsure, marks.map { m ->
            m.copy(x0 = m.x0 * kx, y0 = m.y0 * ky, x1 = m.x1 * kx, y1 = m.y1 * ky, points = m.points.map { OutlinePointMm(it.x * kx, it.y * ky) })
        })
    }

    /** What is saved into the project. A bump-out without a usable number gets NaN, so the save is refused and never leaves it out silently. */
    fun toCaseSketch(): CaseSketch = caseSketchOf(
        radiusMm,
        marks.filter { it.role != SketchRole.BUMPOUT }.map { m -> CaseCutout(CutoutRole.valueOf(m.role.name), m.x0, m.y0, m.x1, m.y1, m.points) },
        marks.filter { it.role == SketchRole.BUMPOUT }.map { m -> CaseBumpout(BumpoutKind.EDGE, m.x0, m.y0, m.x1, m.y1, typedProtrusionMm(m.protrusion) ?: Double.NaN, m.unitChecked) },
    )

    /** One entry for the outline, then two per marking (the numbers, and the typed text by itself because it can hold any character). */
    internal fun encode(): List<String> = listOf("$lengthMm|$widthMm|$radiusMm|$radiusUnsure") + marks.flatMap { m ->
        listOf("${m.role.name}|${m.x0}|${m.y0}|${m.x1}|${m.y1}|${m.unitChecked}|${m.points.joinToString(" ") { "${it.x},${it.y}" }}", m.protrusion)
    }

    internal companion object {
        /** Null when [saved] is not what [encode] writes or holds a number that cannot be used. */
        fun decode(saved: List<String>): SketchDraft? {
            fun num(t: String?): Double? = t?.toDoubleOrNull()?.takeIf { it.isFinite() }
            if (saved.size % 2 != 1) return null
            val h = saved[0].split('|')
            if (h.size != 4) return null
            val l = num(h[0])?.takeIf { it > 0 } ?: return null
            val w = num(h[1])?.takeIf { it > 0 } ?: return null
            val radius = num(h[2]) ?: return null
            val unsure = h[3].toBooleanStrictOrNull() ?: return null
            val marks = saved.drop(1).chunked(2).map { (numbers, typed) ->
                val f = numbers.split('|')
                if (f.size != 7) return null
                val role = SketchRole.entries.firstOrNull { it.name == f[0] } ?: return null
                val points = if (f[6].isEmpty()) emptyList() else f[6].split(' ').map { t ->
                    val xy = t.split(',')
                    if (xy.size != 2) return null
                    OutlinePointMm(num(xy[0]) ?: return null, num(xy[1]) ?: return null)
                }
                if (points.size > CutoutPolygon.MAX_POINTS) return null
                SketchMark(
                    role, num(f[1]) ?: return null, num(f[2]) ?: return null, num(f[3]) ?: return null, num(f[4]) ?: return null,
                    points, typed.take(MAX_PROTRUSION_TEXT), f[5].toBooleanStrictOrNull() ?: return null,
                )
            }
            return SketchDraft(l, w, radius, unsure, marks)
        }
    }
}

/** Most characters the field for the plug's size takes. */
internal const val MAX_PROTRUSION_TEXT = 8
