package io.github.bearyjd.metrologie.export

import kotlin.math.max
import kotlin.math.min

/** Drawing layers. Dimension layers are named after the value class of the dimensioned parameter (CAD_INTEGRATION section 5). */
public enum class DrawLayer(public val dxfColor: Int, public val svgColor: String) {
    OUTLINE(7, "#000000"),
    MEASURED(5, "#0044cc"),
    INFERRED(3, "#007a00"),
    ASSUMED(30, "#cc6600"),
    ESTIMATED(1, "#cc0000"),
    NOTES(8, "#666666"),
}

/** 2D drawing entity in millimetres, y up. Dimensions are expanded into plain lines and text (no DIMENSION entities). */
public sealed interface DrawEntity {
    public val layer: DrawLayer
    public data class Line(val x1: Double, val y1: Double, val x2: Double, val y2: Double, override val layer: DrawLayer) : DrawEntity
    public data class Circle(val cx: Double, val cy: Double, val r: Double, override val layer: DrawLayer) : DrawEntity
    public data class Text(val x: Double, val y: Double, val height: Double, val text: String, override val layer: DrawLayer) : DrawEntity
}

/** A dimensioned drawing: entities plus the banner lines that SVG/DXF also embed. */
public class Drawing(public val title: String, public val banner: List<String>, public val entities: List<DrawEntity>) {
    public fun bounds(): DoubleArray {
        var x0 = Double.POSITIVE_INFINITY; var y0 = x0; var x1 = Double.NEGATIVE_INFINITY; var y1 = x1
        fun add(x: Double, y: Double) { x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y) }
        for (e in entities) when (e) {
            is DrawEntity.Line -> { add(e.x1, e.y1); add(e.x2, e.y2) }
            is DrawEntity.Circle -> { add(e.cx - e.r, e.cy - e.r); add(e.cx + e.r, e.cy + e.r) }
            is DrawEntity.Text -> { add(e.x, e.y); add(e.x + e.text.length * e.height * 0.62, e.y + e.height) }
        }
        return doubleArrayOf(x0, y0, x1, y1)
    }
}

/** Builds the dimensioned drawing of a part: plan view and a side view, every dimension labelled with value, class, sigma. */
public object Drawings {
    private const val TEXT_H = 3.0
    private const val ARROW = 2.0

    private class B(val m: ExportModel) {
        val e = ArrayList<DrawEntity>()
        fun line(x1: Double, y1: Double, x2: Double, y2: Double, l: DrawLayer = DrawLayer.OUTLINE) { e += DrawEntity.Line(x1, y1, x2, y2, l) }
        fun rect(x0: Double, y0: Double, x1: Double, y1: Double) {
            line(x0, y0, x1, y0); line(x1, y0, x1, y1); line(x1, y1, x0, y1); line(x0, y1, x0, y0)
        }
        fun text(x: Double, y: Double, s: String, l: DrawLayer, h: Double = TEXT_H) { e += DrawEntity.Text(x, y, h, s, l) }

        fun label(name: String, shown: Double? = null): Pair<String, DrawLayer> {
            val p = m.param(name)
            val v = shown ?: p.valueMm
            val star = if (p.placeholder) " *" else ""
            // The layer still names the value class; the text says SIMULATED in place of a class such as MEASURED.
            return "$name ${Fmt.num(v)} mm ${if (p.synthetic) "SIMULATED" else p.valueClass.name} s=${Fmt.num(p.sigmaMm, 4)}$star" to DrawLayer.valueOf(p.valueClass.name)
        }

        private fun arrow(x: Double, y: Double, dirX: Double, dirY: Double, l: DrawLayer) {
            // two barbs of length ARROW pointing at (x, y) from direction (dirX, dirY)
            val bx = x + dirX * ARROW; val by = y + dirY * ARROW
            val px = -dirY * ARROW / 4; val py = dirX * ARROW / 4
            line(x, y, bx + px, by + py, l); line(x, y, bx - px, by - py, l)
        }

        /** Horizontal dimension between x0 and x1 with the dimension line at y = [at]; extension lines start at [fromY]. */
        fun dimH(x0: Double, x1: Double, fromY: Double, at: Double, name: String, shown: Double? = null, labelX: Double? = null) {
            val (t, l) = label(name, shown)
            val s = if (at >= fromY) 1.0 else -1.0
            line(x0, fromY + s * 1.0, x0, at + s * 1.5, l); line(x1, fromY + s * 1.0, x1, at + s * 1.5, l)
            line(x0, at, x1, at, l)
            arrow(x0, at, 1.0, 0.0, l); arrow(x1, at, -1.0, 0.0, l)
            text(labelX ?: min(x0, x1), at + (if (s > 0) 1.5 else -TEXT_H - 1.5), t, l)
        }

        /** Vertical dimension between y0 and y1 with the dimension line at x = [at]. */
        fun dimV(y0: Double, y1: Double, fromX: Double, at: Double, name: String, shown: Double? = null, labelRight: Boolean = false) {
            val (t, l) = label(name, shown)
            val s = if (at >= fromX) 1.0 else -1.0
            line(fromX + s * 1.0, y0, at + s * 1.5, y0, l); line(fromX + s * 1.0, y1, at + s * 1.5, y1, l)
            line(at, y0, at, y1, l)
            arrow(at, y0, 0.0, 1.0, l); arrow(at, y1, 0.0, -1.0, l)
            val tx = if (labelRight) at + 1.5 else at - 1.5 - t.length * TEXT_H * 0.62
            text(tx, (y0 + y1) / 2 - TEXT_H / 2, t, l)
        }

        /** Diameter [y0] to [y1] dimensioned across the part itself at [x], with a leader up to the text at y = [textY]. */
        fun dimAcross(x: Double, y0: Double, y1: Double, textY: Double, name: String) {
            val (t, l) = label(name)
            line(x, y0, x, y1, l)
            arrow(x, y0, 0.0, 1.0, l); arrow(x, y1, 0.0, -1.0, l)
            line(x, y1, x, textY + TEXT_H, l)
            text(x + 1.5, textY, "DIA $t", l)
        }

        /** Diameter leader from the circle centre to [tx], [ty]. */
        fun dimDia(cx: Double, cy: Double, r: Double, tx: Double, ty: Double, name: String, shown: Double? = null) {
            val (t, l) = label(name, shown)
            line(cx - r, cy, cx + r, cy, l)
            line(cx + r, cy, tx, ty, l)
            text(tx, ty, "DIA $t", l)
        }
    }

    public fun of(m: ExportModel): Drawing {
        val part = PartGeometry.from(m)
        val b = B(m)
        var topY = 0.0
        when (part) {
            is PartGeometry.Plate -> {
                val (l, w, t) = Triple(part.l, part.w, part.t)
                b.rect(0.0, 0.0, l, w)
                for ((cx, cy) in part.holeCentres()) b.e += DrawEntity.Circle(cx, cy, part.d / 2, DrawLayer.OUTLINE)
                b.dimH(0.0, l, 0.0, -10.0, "L"); b.dimV(0.0, w, 0.0, -10.0, "W")
                b.dimH(0.0, part.ex, w, w + 10.0, "ex")
                b.dimH(part.ex, part.ex + part.px, w, w + 20.0, "px", labelX = part.ex)
                val ey = part.ey
                if (part.eyMm != null) b.dimV(0.0, ey, l, l + 6.0, "ey", labelRight = true)
                // no ey in the model: ASSUMED (= ex), drawn on the ASSUMED layer, not as a measured dimension
                else { b.line(l, 0.0, l + 8.0, 0.0, DrawLayer.ASSUMED); b.line(l, ey, l + 8.0, ey, DrawLayer.ASSUMED); b.line(l + 6.0, 0.0, l + 6.0, ey, DrawLayer.ASSUMED)
                b.text(l + 9.0, ey / 2, "ey ${Fmt.num(ey)} mm ASSUMED (= ex, layout convention)", DrawLayer.ASSUMED) }
                if (part.pyMm != null) b.dimV(ey, part.row2, l, l + 14.0, "py", labelRight = true)
                b.dimDia(part.holeCentres()[3].first, part.holeCentres()[3].second, part.d / 2, l + 9.0, w - 4.0, "d")
                // side view: width W (vertical) by thickness T (horizontal)
                val x0 = l + 90.0
                b.rect(x0, 0.0, x0 + t, w); b.dimH(x0, x0 + t, 0.0, -10.0, "T", labelX = x0 - 6.0)
                b.text(x0, w + 3.0, "side view", DrawLayer.NOTES)
                b.text(0.0, -22.0, "plan view", DrawLayer.NOTES)
                topY = w + 32.0
            }
            is PartGeometry.Block -> {
                val (l, w, h) = Triple(part.l, part.w, part.h)
                b.rect(0.0, 0.0, l, w); b.dimH(0.0, l, 0.0, -10.0, "L"); b.dimV(0.0, w, 0.0, -10.0, "W")
                val x0 = l + 40.0
                b.rect(x0, 0.0, x0 + h, w); b.dimH(x0, x0 + h, 0.0, -10.0, "H", labelX = x0 - 6.0)
                b.text(x0, w + 3.0, "side view", DrawLayer.NOTES)
                b.text(0.0, -22.0, "plan view", DrawLayer.NOTES)
                topY = w + 32.0
            }
            is PartGeometry.Cylinder -> {
                val (d, len) = part.d to part.len
                b.rect(0.0, 0.0, len, d); b.line(0.0, d / 2, len, d / 2, DrawLayer.NOTES)
                b.dimH(0.0, len, 0.0, -10.0, "L"); b.dimV(0.0, d, 0.0, -10.0, "D")
                val cx = len + 40.0 + d / 2
                b.e += DrawEntity.Circle(cx, d / 2, d / 2, DrawLayer.OUTLINE)
                b.dimDia(cx, d / 2, d / 2, cx + d / 2 + 4.0, d + 8.0, "D")
                b.text(0.0, -22.0, "side view", DrawLayer.NOTES); b.text(cx - d / 2, d + 3.0, "end view", DrawLayer.NOTES)
                topY = d + 32.0
            }
            is PartGeometry.BoredCylinder -> {
                val (d, len) = part.d to part.len
                val low = (d - part.bore) / 2; val high = (d + part.bore) / 2; val floor = len - (part.depth ?: len)
                // Cut through the axis, so the bore is drawn with full lines; no hatching.
                b.rect(0.0, 0.0, len, d); b.line(0.0, d / 2, len, d / 2, DrawLayer.NOTES)
                b.line(floor, low, len, low); b.line(floor, high, len, high)
                if (part.depth != null) { b.line(floor, low, floor, high); b.dimH(floor, len, d, d + 10.0, "Hb", labelX = floor) }
                b.dimH(0.0, len, 0.0, -10.0, "L"); b.dimV(0.0, d, 0.0, -10.0, "D"); b.dimV(low, high, len, len + 10.0, "Di", labelRight = true)
                val cx = len + 100.0 + d / 2
                b.e += DrawEntity.Circle(cx, d / 2, d / 2, DrawLayer.OUTLINE); b.e += DrawEntity.Circle(cx, d / 2, part.bore / 2, DrawLayer.OUTLINE)
                b.dimDia(cx, d / 2, d / 2, cx + d / 2 + 4.0, d + 8.0, "D"); b.dimDia(cx, d / 2, part.bore / 2, cx + d / 2 + 4.0, -8.0, "Di")
                b.text(0.0, -22.0, "section through the axis", DrawLayer.NOTES); b.text(cx - d / 2, d + 3.0, if (part.depth == null) "end view" else "end view (open end)", DrawLayer.NOTES)
                topY = d + 32.0
            }
            is PartGeometry.SteppedShaft -> {
                val z = part.positions; val widest = part.largestDiameter; val n = part.diameters.size
                fun low(k: Int) = (widest - part.diameters[k]) / 2
                fun high(k: Int) = (widest + part.diameters[k]) / 2
                for (k in 0 until n) { b.line(z[k], low(k), z[k + 1], low(k)); b.line(z[k], high(k), z[k + 1], high(k)) }
                for (k in 0..n) { val wide = listOf(k - 1, k).filter { it in 0 until n }.minByOrNull { low(it) }!!; b.line(z[k], low(wide), z[k], high(wide)) }
                b.line(0.0, widest / 2, z[n], widest / 2, DrawLayer.NOTES)
                // Texts are longer than most steps: the leftmost step gets the outermost line, so no leader or extension line crosses another step's text.
                for (k in 0 until n) {
                    b.dimH(z[k], z[k + 1], 0.0, -10.0 - 8.0 * (n - 1 - k), "l_${k + 1}", labelX = z[k] + 1.5)
                    b.dimAcross((z[k] + z[k + 1]) / 2, low(k), high(k), widest + 6.0 + 6.0 * (n - 1 - k), "D_${k + 1}")
                }
                b.text(0.0, -22.0 - 8.0 * (n - 1), "side view", DrawLayer.NOTES)
                topY = widest + 16.0 + 6.0 * n
            }
        }
        val lines = m.bannerLines() + (if (m.hasPlaceholder) listOf("* PLACEHOLDER uncertainty: unverified") else emptyList())
        lines.forEachIndexed { i, s -> b.text(0.0, topY + (lines.size - 1 - i) * (TEXT_H + 1.5), Fmt.oneLine(s), if (i == 1 || s.startsWith("WARNING") || s.startsWith("SYNTHETIC")) DrawLayer.ESTIMATED else DrawLayer.NOTES) }
        return Drawing(m.templateId, lines, b.e)
    }
}

/** SVG writer. y is flipped so the drawing is upright; layers are `<g id=LAYER>` groups. */
public object Svg {
    public fun write(d: Drawing): String {
        val b = d.bounds()
        val pad = 6.0
        val x0 = b[0] - pad; val y1 = b[3] + pad
        val w = b[2] - b[0] + 2 * pad; val h = b[3] - b[1] + 2 * pad
        fun X(x: Double) = Fmt.num(x - x0, 3)
        fun Y(y: Double) = Fmt.num(y1 - y, 3)
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"${Fmt.num(w, 2)}mm\" height=\"${Fmt.num(h, 2)}mm\" viewBox=\"0 0 ${Fmt.num(w, 3)} ${Fmt.num(h, 3)}\">\n")
        sb.append("<title>${Fmt.xmlEscape(d.title)}</title>\n")
        sb.append("<desc>").append(Fmt.xmlEscape(d.banner.joinToString("\n"))).append("</desc>\n")
        for (layer in DrawLayer.values()) {
            val es = d.entities.filter { it.layer == layer }
            if (es.isEmpty()) continue
            sb.append("<g id=\"${layer.name}\" stroke=\"${layer.svgColor}\" fill=\"none\" stroke-width=\"0.25\" font-family=\"monospace\">\n")
            for (e in es) when (e) {
                is DrawEntity.Line -> sb.append("<line x1=\"${X(e.x1)}\" y1=\"${Y(e.y1)}\" x2=\"${X(e.x2)}\" y2=\"${Y(e.y2)}\"/>\n")
                is DrawEntity.Circle -> sb.append("<circle cx=\"${X(e.cx)}\" cy=\"${Y(e.cy)}\" r=\"${Fmt.num(e.r, 3)}\"/>\n")
                is DrawEntity.Text -> sb.append("<text x=\"${X(e.x)}\" y=\"${Y(e.y)}\" font-size=\"${Fmt.num(e.height, 2)}\" fill=\"${layer.svgColor}\" stroke=\"none\">${Fmt.xmlEscape(e.text)}</text>\n")
            }
            sb.append("</g>\n")
        }
        sb.append("</svg>\n")
        return sb.toString()
    }
}

/**
 * ASCII DXF writer, AutoCAD R12 style (AC1009): HEADER, LTYPE and LAYER tables, ENTITIES with LINE, CIRCLE and
 * TEXT only. Dimensions are explicit geometry (no DIMENSION entities, no blocks), so every viewer draws the same.
 * Read and audited with ezdxf by the export check in CI (BACKLOG E6-6). UNVERIFIED in FreeCAD, LibreCAD or CAM tools (Experiment 12).
 */
public object Dxf {
    public fun write(d: Drawing): String {
        val sb = StringBuilder()
        fun g(code: Int, v: String) { sb.append(code.toString().padStart(3)).append('\n').append(v).append('\n') }
        fun g(code: Int, v: Double) = g(code, Fmt.num(v, 6))
        g(0, "SECTION"); g(2, "HEADER"); g(9, "\$ACADVER"); g(1, "AC1009"); g(9, "\$INSUNITS"); g(70, "4"); g(0, "ENDSEC")
        g(0, "SECTION"); g(2, "TABLES")
        g(0, "TABLE"); g(2, "LTYPE"); g(70, "1")
        g(0, "LTYPE"); g(2, "CONTINUOUS"); g(70, "0"); g(3, "Solid line"); g(72, "65"); g(73, "0"); g(40, "0.0")
        g(0, "ENDTAB")
        g(0, "TABLE"); g(2, "LAYER"); g(70, DrawLayer.values().size.toString())
        for (l in DrawLayer.values()) { g(0, "LAYER"); g(2, l.name); g(70, "0"); g(62, l.dxfColor.toString()); g(6, "CONTINUOUS") }
        g(0, "ENDTAB")
        g(0, "ENDSEC")
        g(0, "SECTION"); g(2, "ENTITIES")
        for (e in d.entities) when (e) {
            is DrawEntity.Line -> { g(0, "LINE"); g(8, e.layer.name); g(10, e.x1); g(20, e.y1); g(30, 0.0); g(11, e.x2); g(21, e.y2); g(31, 0.0) }
            is DrawEntity.Circle -> { g(0, "CIRCLE"); g(8, e.layer.name); g(10, e.cx); g(20, e.cy); g(30, 0.0); g(40, e.r) }
            is DrawEntity.Text -> { g(0, "TEXT"); g(8, e.layer.name); g(10, e.x); g(20, e.y); g(30, 0.0); g(40, e.height); g(1, Fmt.oneLine(e.text)) }
        }
        g(0, "ENDSEC"); g(0, "EOF")
        return sb.toString()
    }

}
