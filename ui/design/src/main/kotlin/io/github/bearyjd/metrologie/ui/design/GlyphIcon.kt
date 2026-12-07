package io.github.bearyjd.metrologie.ui.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Draws a [Glyph]. Decorative: the caller supplies the text label next to it (never colour or glyph alone), so the
 * icon itself carries no content description.
 */
@Composable
fun GlyphIcon(glyph: Glyph, tint: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) {
    Canvas(modifier.size(size)) { drawGlyph(glyph, tint) }
}

internal fun DrawScope.drawGlyph(glyph: Glyph, tint: Color) {
    val s = this.size.minDimension
    val w = s * 0.11f
    val stroke = Stroke(width = w, cap = StrokeCap.Round)
    val c = Offset(s / 2, s / 2)
    val r = s / 2 - w
    fun circle(fill: Boolean = false) {
        if (fill) drawCircle(tint, r, c) else drawCircle(tint, r, c, style = stroke)
    }
    fun check(color: Color) {
        val p = Path().apply {
            moveTo(s * 0.28f, s * 0.52f); lineTo(s * 0.44f, s * 0.68f); lineTo(s * 0.73f, s * 0.34f)
        }
        drawPath(p, color, style = Stroke(width = w * 1.1f, cap = StrokeCap.Round))
    }
    when (glyph) {
        Glyph.CHECK_CIRCLE -> { circle(); check(tint) }
        Glyph.EMPTY_CIRCLE -> circle()
        Glyph.HALF_CIRCLE -> {
            circle()
            drawArc(tint, 90f, 180f, true, Offset(w * 1.8f, w * 1.8f), Size(s - w * 3.6f, s - w * 3.6f))
        }
        Glyph.SLASHED_CIRCLE -> {
            circle()
            drawLine(tint, Offset(s * 0.22f, s * 0.78f), Offset(s * 0.78f, s * 0.22f), w)
        }
        Glyph.QUESTION_CIRCLE -> {
            circle()
            val p = Path().apply {
                moveTo(s * 0.36f, s * 0.38f)
                cubicTo(s * 0.36f, s * 0.2f, s * 0.64f, s * 0.2f, s * 0.64f, s * 0.38f)
                cubicTo(s * 0.64f, s * 0.5f, s * 0.5f, s * 0.5f, s * 0.5f, s * 0.62f)
            }
            drawPath(p, tint, style = Stroke(width = w, cap = StrokeCap.Round))
            drawCircle(tint, w * 0.7f, Offset(s * 0.5f, s * 0.77f))
        }
        Glyph.PLAY -> {
            val p = Path().apply { moveTo(s * 0.25f, s * 0.15f); lineTo(s * 0.85f, s * 0.5f); lineTo(s * 0.25f, s * 0.85f); close() }
            drawPath(p, tint)
        }
        Glyph.WARNING -> {
            val p = Path().apply { moveTo(s * 0.5f, s * 0.08f); lineTo(s * 0.94f, s * 0.88f); lineTo(s * 0.06f, s * 0.88f); close() }
            drawPath(p, tint, style = Stroke(width = w, cap = StrokeCap.Round))
            drawLine(tint, Offset(s * 0.5f, s * 0.38f), Offset(s * 0.5f, s * 0.62f), w)
            drawCircle(tint, w * 0.65f, Offset(s * 0.5f, s * 0.76f))
        }
        Glyph.SHIELD_CHECK -> {
            val p = Path().apply {
                moveTo(s * 0.5f, s * 0.06f); lineTo(s * 0.88f, s * 0.2f); lineTo(s * 0.86f, s * 0.55f)
                quadraticTo(s * 0.8f, s * 0.82f, s * 0.5f, s * 0.95f)
                quadraticTo(s * 0.2f, s * 0.82f, s * 0.14f, s * 0.55f); lineTo(s * 0.12f, s * 0.2f); close()
            }
            drawPath(p, tint, style = stroke)
            check(tint)
        }
        Glyph.TILDE -> {
            val p = Path().apply {
                moveTo(s * 0.1f, s * 0.55f)
                cubicTo(s * 0.25f, s * 0.2f, s * 0.4f, s * 0.2f, s * 0.5f, s * 0.5f)
                cubicTo(s * 0.6f, s * 0.8f, s * 0.75f, s * 0.8f, s * 0.9f, s * 0.45f)
            }
            drawPath(p, tint, style = Stroke(width = w * 1.2f, cap = StrokeCap.Round))
        }
        Glyph.FX -> {
            // "fx" drawn as strokes: an italic f and a cross.
            val f = Path().apply {
                moveTo(s * 0.42f, s * 0.9f); lineTo(s * 0.42f, s * 0.3f); quadraticTo(s * 0.42f, s * 0.12f, s * 0.6f, s * 0.14f)
            }
            drawPath(f, tint, style = stroke)
            drawLine(tint, Offset(s * 0.26f, s * 0.46f), Offset(s * 0.62f, s * 0.46f), w)
            drawLine(tint, Offset(s * 0.62f, s * 0.5f), Offset(s * 0.92f, s * 0.88f), w)
            drawLine(tint, Offset(s * 0.92f, s * 0.5f), Offset(s * 0.62f, s * 0.88f), w)
        }
        Glyph.LOCK -> {
            drawRect(tint, Offset(s * 0.2f, s * 0.46f), Size(s * 0.6f, s * 0.44f), style = stroke)
            val arc = Path().apply {
                moveTo(s * 0.32f, s * 0.46f); lineTo(s * 0.32f, s * 0.32f)
                quadraticTo(s * 0.32f, s * 0.1f, s * 0.5f, s * 0.1f); quadraticTo(s * 0.68f, s * 0.1f, s * 0.68f, s * 0.32f)
                lineTo(s * 0.68f, s * 0.46f)
            }
            drawPath(arc, tint, style = stroke)
        }
    }
}
