package io.github.bearyjd.metrologie.ui.design

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size

/** Part templates the schematic can draw. [Generic] draws a plain block and lists dimensions as text only. */
sealed interface DiagramShape {
    /** Rectangular plate seen from above with an [nx] x [ny] grid of through holes (plus a thickness slab). */
    data class Plate(val nx: Int, val ny: Int) : DiagramShape
    data object Block : DiagramShape
    data object Cylinder : DiagramShape
    data object Generic : DiagramShape
}

/** What a plan item measures, in schematic terms. Resolved by the feature module; the diagram never computes status. */
sealed interface DiagramAnchor {
    data object Length : DiagramAnchor
    data object Width : DiagramAnchor
    data object Height : DiagramAnchor
    data object Diameter : DiagramAnchor
    data class HoleDia(val i: Int, val j: Int) : DiagramAnchor

    /** Datum edge to the nearest hole wall along x in row [j] (far = from the opposite end). */
    data class EdgeX(val j: Int, val far: Boolean) : DiagramAnchor
    data class EdgeY(val i: Int, val far: Boolean) : DiagramAnchor

    /** Between hole (i,j) and (i+1,j): the web (span = false) or far wall to far wall (span = true). */
    data class PitchX(val i: Int, val j: Int, val span: Boolean) : DiagramAnchor
    data class PitchY(val i: Int, val j: Int, val span: Boolean) : DiagramAnchor
}

/** One dimension to draw. [valueText] is final text (already in the class's own format); null draws `?` or nothing. */
data class DiagramDim(val anchor: DiagramAnchor, val status: StatusKind, val valueText: String?)

/** A dimension line in canvas pixels. [normal] points away from the part (for the label offset). */
data class DimSegment(val a: Offset, val b: Offset, val normal: Offset)

class DiagramLayout(val body: Rect, val side: Rect?, val shape: DiagramShape) {
    val holeRadius: Float get() = body.height * 0.09f

    private fun frac(idx: Int, n: Int, margin: Float): Float = if (n <= 1) 0.5f else margin + (1f - 2 * margin) * idx / (n - 1)

    fun holeCentre(i: Int, j: Int): Offset {
        val p = shape as? DiagramShape.Plate ?: return body.center
        return Offset(body.left + body.width * frac(i, p.nx, 0.17f), body.top + body.height * frac(j, p.ny, 0.25f))
    }
}

object DiagramGeometry {
    /** Highest priority first: what is drawn when two plan items share one anchor (e.g. a length and its recheck). */
    private val priority = listOf(
        StatusKind.NEXT, StatusKind.CONFLICT, StatusKind.CAPTURED, StatusKind.CONFIRMED, StatusKind.UNVERIFIED,
        StatusKind.WAIVED, StatusKind.PENDING,
    )

    /** One dim per anchor: the active/most urgent status wins. Order: lowest priority first so the active one draws last. */
    fun dedupe(dims: List<DiagramDim>): List<DiagramDim> =
        dims.groupBy { it.anchor }
            .map { (_, v) -> v.minBy { priority.indexOf(it.status) } }
            .sortedByDescending { priority.indexOf(it.status) }

    fun layout(shape: DiagramShape, size: Size, margin: Float): DiagramLayout {
        val inner = Rect(margin, margin, size.width - margin, size.height - margin)
        val hasSide = shape is DiagramShape.Plate || shape == DiagramShape.Block
        val bodyAreaW = if (hasSide) inner.width * 0.66f else inner.width * 0.88f
        val bodyAreaH = inner.height * 0.82f
        val aspect = when (shape) {
            DiagramShape.Cylinder -> 40f / 30f
            else -> 3f / 2f
        }
        var w = bodyAreaW
        var h = w / aspect
        if (h > bodyAreaH) { h = bodyAreaH; w = h * aspect }
        val body = Rect(inner.left, inner.top + (bodyAreaH - h) / 2, inner.left + w, inner.top + (bodyAreaH - h) / 2 + h)
        val side = if (hasSide) {
            val thick = if (shape == DiagramShape.Block) h * 0.5f else (h * 0.1f).coerceAtLeast(14f)
            val sw = inner.width * 0.09f
            val left = inner.left + inner.width * 0.74f
            Rect(left, body.center.y - thick / 2, left + sw, body.center.y + thick / 2)
        } else null
        return DiagramLayout(body, side, shape)
    }

    /** The dimension line for [anchor], or null when the shape cannot show it (it is then listed as text). */
    fun segment(layout: DiagramLayout, anchor: DiagramAnchor): DimSegment? {
        val b = layout.body
        val gap = b.height * 0.14f
        val r = layout.holeRadius
        val plate = layout.shape as? DiagramShape.Plate
        return when (anchor) {
            DiagramAnchor.Length -> DimSegment(Offset(b.left, b.bottom + gap), Offset(b.right, b.bottom + gap), Offset(0f, 1f))
            DiagramAnchor.Width -> if (layout.shape == DiagramShape.Cylinder || layout.shape == DiagramShape.Generic) null
            else DimSegment(Offset(b.right + gap, b.top), Offset(b.right + gap, b.bottom), Offset(1f, 0f))
            DiagramAnchor.Diameter -> if (layout.shape != DiagramShape.Cylinder) null
            else DimSegment(Offset(b.right + gap, b.top), Offset(b.right + gap, b.bottom), Offset(1f, 0f))
            DiagramAnchor.Height -> layout.side?.let { DimSegment(Offset(it.right + gap * 0.6f, it.top), Offset(it.right + gap * 0.6f, it.bottom), Offset(1f, 0f)) }
            is DiagramAnchor.HoleDia -> plate?.let {
                val c = layout.holeCentre(anchor.i, anchor.j)
                DimSegment(Offset(c.x - r, c.y), Offset(c.x + r, c.y), Offset(0f, -1f))
            }
            is DiagramAnchor.EdgeX -> plate?.let {
                val c = layout.holeCentre(if (anchor.far) it.nx - 1 else 0, anchor.j)
                if (anchor.far) DimSegment(Offset(c.x + r, c.y), Offset(b.right, c.y), Offset(0f, -1f))
                else DimSegment(Offset(b.left, c.y), Offset(c.x - r, c.y), Offset(0f, -1f))
            }
            is DiagramAnchor.EdgeY -> plate?.let {
                val c = layout.holeCentre(anchor.i, if (anchor.far) it.ny - 1 else 0)
                if (anchor.far) DimSegment(Offset(c.x, c.y + r), Offset(c.x, b.bottom), Offset(1f, 0f))
                else DimSegment(Offset(c.x, b.top), Offset(c.x, c.y - r), Offset(1f, 0f))
            }
            is DiagramAnchor.PitchX -> plate?.let {
                val a = layout.holeCentre(anchor.i, anchor.j)
                val c = layout.holeCentre(anchor.i + 1, anchor.j)
                if (anchor.span) DimSegment(Offset(a.x - r, a.y - r * 1.6f), Offset(c.x + r, c.y - r * 1.6f), Offset(0f, -1f))
                else DimSegment(Offset(a.x + r, a.y), Offset(c.x - r, c.y), Offset(0f, -1f))
            }
            is DiagramAnchor.PitchY -> plate?.let {
                val a = layout.holeCentre(anchor.i, anchor.j)
                val c = layout.holeCentre(anchor.i, anchor.j + 1)
                if (anchor.span) DimSegment(Offset(a.x + r * 1.6f, a.y - r), Offset(c.x + r * 1.6f, c.y + r), Offset(1f, 0f))
                else DimSegment(Offset(a.x, a.y + r), Offset(c.x, c.y - r), Offset(1f, 0f))
            }
        }
    }
}
