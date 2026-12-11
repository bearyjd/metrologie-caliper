package io.github.bearyjd.metrologie.perception.fiducial

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * The printable board as a one-page PDF whose page is exactly the paper size, so a viewer or print dialog has nothing to
 * "fit": PDF user units are 1/72 inch and the board is drawn at its millimetre size. The PDF is derived from
 * [BoardSvg.render] output, so the two files cannot disagree about the layout; only the elements that generator writes
 * (rect, text, g, title; no transforms) are understood, and anything else fails loudly instead of printing wrong.
 *
 * Printing it at "Actual size" gives the designed size, but that is still unverified until the printed scale bar has
 * been measured (BoardSvg.VERIFY_NOTICE). A PDF viewer or print driver can still rescale, and many print dialogs ignore
 * the PrintScaling hint. Evidence: the file's structure and geometry are DEMONSTRATED by unit tests. The one print made
 * from it measured 99.5 mm for the 100 mm bar (2026-12-11, one printer): 0.5% short, cause unexplained, so exact printed
 * size is NOT established.
 */
public object BoardPdf {
    private const val PT_PER_MM = 72.0 / 25.4

    public fun render(layout: BoardLayout, page: PageSize = PageSize.A4, quietMm: Double = 10.0, scaleBarMm: Double = 100.0): ByteArray =
        fromSvg(BoardSvg.render(layout, page, quietMm, scaleBarMm))

    internal fun fromSvg(svg: String): ByteArray {
        val token = Regex("<[^>]+>|[^<]+")
        val attr = Regex("([a-zA-Z:-]+)=\"([^\"]*)\"")
        val ops = StringBuilder()
        var pageW = 0.0; var pageH = 0.0
        val inherited = ArrayList<Map<String, String>>().apply { add(emptyMap()) }
        var textAttrs: Map<String, String>? = null
        val textBuf = StringBuilder()

        fun hex(c: String): String {
            require(c.length == 7 && c[0] == '#') { "unsupported colour '$c'" }
            return (1..5 step 2).joinToString(" ") { pt(c.substring(it, it + 2).toInt(16) / 255.0) }
        }
        fun mm(a: Map<String, String>, k: String) = requireNotNull(a[k]) { "missing $k" }.toDouble()
        // PDF origin is bottom-left; the SVG's is top-left.
        fun y(v: Double) = pageH - v

        for (m in token.findAll(svg)) {
            val t = m.value
            if (!t.startsWith("<")) { if (textAttrs != null) textBuf.append(t); continue }
            if (t.startsWith("<?")) continue
            if (t.startsWith("</")) {
                val name = t.substring(2, t.length - 1).trim()
                if (name == "g") inherited.removeAt(inherited.size - 1)
                if (name == "text") {
                    val a = textAttrs!!; textAttrs = null
                    val size = mm(a, "font-size")
                    val s = unescape(textBuf.toString()); textBuf.clear()
                    val adv = s.sumOf { width(it) } * size
                    val x = mm(a, "x") - when (a["text-anchor"] ?: "start") { "start" -> 0.0; "end" -> adv; "middle" -> adv / 2; else -> error("anchor") }
                    ops.append(hex(requireNotNull(a["fill"]) { "text without fill" })).append(" rg BT /F ").append(pt(size * PT_PER_MM))
                        .append(" Tf ").append(pt(x * PT_PER_MM)).append(' ').append(pt(y(mm(a, "y")) * PT_PER_MM)).append(" Td (").append(pdfString(s)).append(") Tj ET\n")
                }
                continue
            }
            val selfClosing = t.endsWith("/>")
            val body = t.substring(1, t.length - if (selfClosing) 2 else 1).trim()
            val name = body.takeWhile { !it.isWhitespace() }
            val own = attr.findAll(body.substring(name.length)).associate { it.groupValues[1] to it.groupValues[2] }
            require("transform" !in own && "style" !in own) { "unsupported attribute on <$name>" }
            val a = inherited.last() + own.filterKeys { it in INHERITED || name != "g" }
            when (name) {
                "svg" -> {
                    require(own["width"]!!.endsWith("mm") && own["height"]!!.endsWith("mm")) { "page size must be in mm" }
                    pageW = own["width"]!!.removeSuffix("mm").toDouble(); pageH = own["height"]!!.removeSuffix("mm").toDouble()
                    require(own["viewBox"] == "0 0 ${BoardSvg.num(pageW)} ${BoardSvg.num(pageH)}") { "viewBox must be in mm" }
                }
                "title" -> {}
                "g" -> if (!selfClosing) inherited.add(inherited.last() + own.filterKeys { it in INHERITED })
                "rect" -> {
                    val x = mm(a, "x"); val w = mm(a, "width"); val h = mm(a, "height"); val yy = y(mm(a, "y") + h)
                    val geom = "${pt(x * PT_PER_MM)} ${pt(yy * PT_PER_MM)} ${pt(w * PT_PER_MM)} ${pt(h * PT_PER_MM)} re"
                    if (own["fill"] == "none") {
                        ops.append(hex(requireNotNull(own["stroke"]) { "unfilled rect without stroke" })).append(" RG ").append(pt(mm(own, "stroke-width") * PT_PER_MM)).append(" w ").append(geom).append(" S\n")
                    } else {
                        require("stroke" !in own) { "filled and stroked rect unsupported" }
                        ops.append(hex(requireNotNull(a["fill"]) { "rect without fill" })).append(" rg ").append(geom).append(" f\n")
                    }
                }
                "text" -> { require(!selfClosing); textAttrs = a }
                else -> error("unsupported SVG element <$name>")
            }
        }
        require(pageW > 0 && pageH > 0) { "no <svg> element" }

        val content = ops.toString()
        val objects = listOf(
            "<</Type/Catalog/Pages 2 0 R/ViewerPreferences<</PrintScaling/None>>>>",
            "<</Type/Pages/Kids[3 0 R]/Count 1>>",
            "<</Type/Page/Parent 2 0 R/MediaBox[0 0 ${pt(pageW * PT_PER_MM)} ${pt(pageH * PT_PER_MM)}]/Resources<</Font<</F 5 0 R>>>>/Contents 4 0 R>>",
            "<</Length ${content.length}>>\nstream\n${content}endstream",
            "<</Type/Font/Subtype/Type1/BaseFont/Helvetica>>",
        )
        val out = StringBuilder("%PDF-1.6\n")
        val offsets = ArrayList<Int>()
        for ((i, o) in objects.withIndex()) { offsets.add(out.length); out.append(i + 1).append(" 0 obj\n").append(o).append("\nendobj\n") }
        val xref = out.length
        out.append("xref\n0 ").append(objects.size + 1).append("\n0000000000 65535 f \n")
        for (o in offsets) out.append(o.toString().padStart(10, '0')).append(" 00000 n \n")
        out.append("trailer\n<</Size ").append(objects.size + 1).append("/Root 1 0 R>>\nstartxref\n").append(xref).append("\n%%EOF\n")
        return out.toString().encodeToByteArray() // ASCII only (see pdfString), so characters and bytes coincide
    }

    private val INHERITED = setOf("fill", "font-size", "font-family")

    /** Rough Helvetica advance in em, used only to place right-aligned labels; the board geometry does not depend on it. */
    private fun width(c: Char): Double = when (c) {
        ' ', '.', ',', ':', ';', '\'', 'i', 'l', 'I', 'j', '!', '|' -> 0.28
        'm', 'M', 'W', 'w' -> 0.83
        else -> 0.556
    }

    private fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&amp;", "&")

    /** Escapes a PDF string literal and replaces anything outside printable ASCII (the file must stay ASCII). */
    private fun pdfString(s: String) = buildString {
        for (c in s) when {
            c == '\\' || c == '(' || c == ')' -> append('\\').append(c)
            c.code in 32..126 -> append(c)
            else -> append('?')
        }
    }

    /** At most 4 decimals, no exponent, no java.*. */
    private fun pt(v: Double): String {
        val scaled = (v * 10_000).roundToLong()
        val a = abs(scaled)
        val frac = (a % 10_000).toString().padStart(4, '0').trimEnd('0')
        return (if (scaled < 0) "-" else "") + (a / 10_000) + (if (frac.isEmpty()) "" else ".$frac")
    }
}
