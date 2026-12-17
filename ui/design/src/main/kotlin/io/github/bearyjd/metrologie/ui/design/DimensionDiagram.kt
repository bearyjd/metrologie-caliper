package io.github.bearyjd.metrologie.ui.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.hypot

/**
 * Schematic of the part with the dimensions drawn in the status vocabulary of VIEWFINDER_UX 3.2: the active one in
 * amber with thick line and end brackets, confirmed in green with a clean value, captured-unconfirmed amber thin with
 * `?`, pending dashed grey, conflict vermillion with a zig-zag and `!`, waived dotted. Every status also changes line
 * pattern, terminator and value text, so it survives greyscale. The diagram renders [dims]; it never derives status.
 *
 * [activeLabel] only feeds the accessibility description (the diagram itself is a drawing).
 */
@Composable
fun DimensionDiagram(
    shape: DiagramShape,
    dims: List<DiagramDim>,
    modifier: Modifier = Modifier,
    activeLabel: String? = null,
) {
    val colors = MetrologieTheme.colors
    val outline = MaterialTheme.colorScheme.onSurface
    val surface = MaterialTheme.colorScheme.surface
    val measurer = rememberTextMeasurer()
    val drawn = DiagramGeometry.dedupe(dims)
    val confirmed = drawn.count { it.status == StatusKind.CONFIRMED }
    val pending = drawn.count { it.status == StatusKind.PENDING }
    val summary = listOf(
        activeLabel?.let { stringResource(R.string.diagram_active, it) } ?: stringResource(R.string.diagram_none_active),
        stringResource(R.string.diagram_confirmed_count, confirmed),
        stringResource(R.string.diagram_pending_count, pending),
    ).joinToString(". ")
    val description = stringResource(R.string.diagram_description, summary)
    Canvas(
        modifier.fillMaxWidth().aspectRatio(1.5f).semantics { contentDescription = description }.testTag("dimension_diagram"),
    ) {
        val layout = DiagramGeometry.layout(shape, size, margin = 16.dp.toPx())
        drawBody(layout, outline, surface, colors.strokeScale)
        if (layout.shape is DiagramShape.Plate) drawEdgeLetters(layout, measurer, outline)
        for (d in drawn) {
            val seg = DiagramGeometry.segment(layout, d.anchor) ?: continue
            drawDimension(seg, d, colors, measurer, outline, surface)
        }
    }
}

/** Letters the two reference edges the instructions name: B is the left edge, C the top edge (the plate template's x = 0 and y = 0). */
private fun DrawScope.drawEdgeLetters(layout: DiagramLayout, measurer: TextMeasurer, color: Color) {
    val style = TextStyle(color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    val pad = 4.dp.toPx()
    val b = measurer.measure("B", style)
    drawText(b, topLeft = Offset(layout.body.left + pad, layout.body.center.y - b.size.height / 2f))
    val c = measurer.measure("C", style)
    drawText(c, topLeft = Offset(layout.body.center.x - c.size.width / 2f, layout.body.top + pad / 2))
}

private fun DrawScope.drawBody(layout: DiagramLayout, outline: Color, fill: Color, scale: Float) {
    val sw = 2.dp.toPx() * scale
    val b = layout.body
    when (layout.shape) {
        DiagramShape.Cylinder -> {
            drawRoundRect(fill, b.topLeft, b.size, CornerRadius(b.height * 0.08f))
            drawRoundRect(outline, b.topLeft, b.size, CornerRadius(b.height * 0.08f), style = Stroke(sw))
            drawLine(outline, Offset(b.left + b.width * 0.06f, b.top), Offset(b.left + b.width * 0.06f, b.bottom), sw * 0.5f)
        }
        else -> {
            drawRect(fill, b.topLeft, b.size)
            drawRect(outline, b.topLeft, b.size, style = Stroke(sw))
        }
    }
    (layout.shape as? DiagramShape.Plate)?.let { p ->
        for (j in 0 until p.ny) for (i in 0 until p.nx) {
            val c = layout.holeCentre(i, j)
            drawCircle(fill, layout.holeRadius, c)
            drawCircle(outline, layout.holeRadius, c, style = Stroke(sw))
        }
    }
    layout.side?.let {
        drawRect(fill, it.topLeft, it.size)
        drawRect(outline, it.topLeft, it.size, style = Stroke(sw))
    }
}

private fun DrawScope.drawDimension(seg: DimSegment, d: DiagramDim, colors: MetrologieColors, measurer: TextMeasurer, text: Color, halo: Color) {
    val st = d.status
    val tone = colors.of(st.tone)
    val line = st.line
    val sw = line.strokeDp.dp.toPx() * colors.strokeScale
    val alpha = if (st == StatusKind.PENDING) 0.65f else 1f
    val color = tone.copy(alpha = alpha)
    val dx = seg.b.x - seg.a.x
    val dy = seg.b.y - seg.a.y
    val len = hypot(dx, dy).coerceAtLeast(1f)
    val ux = dx / len
    val uy = dy / len
    val perp = Offset(-uy, ux)
    val effect = line.dash?.let { PathEffect.dashPathEffect(floatArrayOf(it[0].dp.toPx(), it[1].dp.toPx())) }
    val cap = if (st == StatusKind.WAIVED) StrokeCap.Round else StrokeCap.Butt

    // Halo under the line so it stays legible over the outline and holes.
    drawLine(halo.copy(alpha = 0.85f), seg.a, seg.b, sw + 3.dp.toPx())

    if (line.zigzag) {
        val mid = Offset((seg.a.x + seg.b.x) / 2, (seg.a.y + seg.b.y) / 2)
        val z = 6.dp.toPx()
        val p = Path().apply {
            moveTo(seg.a.x, seg.a.y)
            lineTo(mid.x - ux * z * 1.5f, mid.y - uy * z * 1.5f)
            lineTo(mid.x - ux * z * 0.5f + perp.x * z, mid.y - uy * z * 0.5f + perp.y * z)
            lineTo(mid.x + ux * z * 0.5f - perp.x * z, mid.y + uy * z * 0.5f - perp.y * z)
            lineTo(mid.x + ux * z * 1.5f, mid.y + uy * z * 1.5f)
            lineTo(seg.b.x, seg.b.y)
        }
        drawPath(p, color, style = Stroke(sw, cap = cap))
    } else {
        drawLine(color, seg.a, seg.b, sw, cap = cap, pathEffect = effect)
    }
    // Terminators.
    val head = 8.dp.toPx() * (if (st == StatusKind.NEXT) 1.3f else 1f)
    fun arrow(tip: Offset, dirX: Float, dirY: Float) {
        val bx = tip.x - dirX * head
        val by = tip.y - dirY * head
        val l = Offset(bx + (-dirY) * head * 0.4f, by + dirX * head * 0.4f)
        val r = Offset(bx - (-dirY) * head * 0.4f, by - dirX * head * 0.4f)
        when (line.terminator) {
            Terminator.FILLED_ARROW -> drawPath(Path().apply { moveTo(tip.x, tip.y); lineTo(l.x, l.y); lineTo(r.x, r.y); close() }, color)
            Terminator.OPEN_ARROW -> {
                drawLine(color, tip, l, sw); drawLine(color, tip, r, sw)
            }
            Terminator.HOLLOW -> drawCircle(color, head * 0.3f, tip, style = Stroke(sw))
            Terminator.NONE -> Unit
        }
    }
    arrow(seg.a, -ux, -uy)
    arrow(seg.b, ux, uy)
    if (st == StatusKind.NEXT) {
        // Double bracket at the contact endpoints: the amber item shows where the jaws go.
        val k = 10.dp.toPx()
        for ((e, sign) in listOf(seg.a to 1f, seg.b to -1f)) {
            for (o in listOf(0f, 5.dp.toPx())) {
                val ex = e.x + sign * ux * o
                val ey = e.y + sign * uy * o
                drawLine(color, Offset(ex + perp.x * k, ey + perp.y * k), Offset(ex - perp.x * k, ey - perp.y * k), sw * 0.6f)
            }
        }
    }
    // Value label.
    val label = when {
        d.valueText != null -> ValueFormat.withStatus(d.valueText, st)
        st == StatusKind.PENDING -> "?"
        else -> null
    } ?: return
    val style = TextStyle(
        fontSize = if (st == StatusKind.NEXT) 14.sp else 12.sp, fontFamily = FontFamily.Monospace,
        fontWeight = if (st == StatusKind.NEXT) FontWeight.Bold else FontWeight.Normal, color = colors.textOf(st.tone, text),
    )
    val layout = measurer.measure(label, style)
    val mid = Offset((seg.a.x + seg.b.x) / 2, (seg.a.y + seg.b.y) / 2)
    val off = 4.dp.toPx()
    val raw = Offset(
        mid.x + seg.normal.x * (off + (if (seg.normal.x > 0) 0f else layout.size.width / 2f)) - (if (seg.normal.x == 0f) layout.size.width / 2f else 0f),
        mid.y + seg.normal.y * (off + layout.size.height) - (if (seg.normal.y == 0f) layout.size.height / 2f else 0f),
    )
    // Never clipped by the canvas edge (the right-hand height label used to lose its last digit).
    val pos = Offset(raw.x.coerceIn(2f, (size.width - layout.size.width - 2f).coerceAtLeast(2f)), raw.y.coerceIn(1f, (size.height - layout.size.height - 1f).coerceAtLeast(1f)))
    drawRect(halo.copy(alpha = 0.85f), pos - Offset(2f, 1f), Size(layout.size.width + 4f, layout.size.height + 2f))
    drawText(layout, topLeft = pos)
}

@Preview(name = "Plate 2x2, mixed status", showBackground = true, widthDp = 380)
@Composable
private fun PlatePreview() = MetrologieTheme {
    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DimensionDiagram(
            DiagramShape.Plate(2, 2),
            listOf(
                DiagramDim(DiagramAnchor.Length, StatusKind.CONFIRMED, "59.98"),
                DiagramDim(DiagramAnchor.Width, StatusKind.PENDING, null),
                DiagramDim(DiagramAnchor.Height, StatusKind.CAPTURED, "4.01"),
                DiagramDim(DiagramAnchor.HoleDia(0, 0), StatusKind.CONFIRMED, "5.02"),
                DiagramDim(DiagramAnchor.HoleDia(1, 0), StatusKind.PENDING, null),
                DiagramDim(DiagramAnchor.EdgeX(0, false), StatusKind.NEXT, null),
                DiagramDim(DiagramAnchor.EdgeY(1, false), StatusKind.CONFLICT, "7.9"),
                DiagramDim(DiagramAnchor.PitchX(0, 1, false), StatusKind.WAIVED, null),
            ),
            activeLabel = "datum edge B to hole 1",
        )
    }
}

@Preview(name = "Block and cylinder, dark", showBackground = true, backgroundColor = 0xFF121316, widthDp = 380)
@Composable
private fun BlockCylinderPreview() = MetrologieTheme(darkTheme = true) {
    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DimensionDiagram(DiagramShape.Block, listOf(
            DiagramDim(DiagramAnchor.Length, StatusKind.CONFIRMED, "60.01"), DiagramDim(DiagramAnchor.Width, StatusKind.NEXT, null),
            DiagramDim(DiagramAnchor.Height, StatusKind.PENDING, null)))
        DimensionDiagram(DiagramShape.Cylinder, listOf(
            DiagramDim(DiagramAnchor.Diameter, StatusKind.NEXT, null), DiagramDim(DiagramAnchor.Length, StatusKind.PENDING, null)))
    }
}
