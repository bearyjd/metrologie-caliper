package io.github.bearyjd.metrologie.perception.fiducial

import kotlin.math.abs
import kotlin.math.roundToLong

/** Paper size in millimetres (portrait). */
public data class PageSize(val name: String, val widthMm: Double, val heightMm: Double) {
    init { require(widthMm > 0 && heightMm > 0) }

    public companion object {
        public val A4: PageSize = PageSize("A4", 210.0, 297.0)
        public val LETTER: PageSize = PageSize("Letter", 215.9, 279.4)
    }
}

/**
 * Renders the board [BoardLayout] the detector expects (same grid, ids row-major from 0, same 7x7-cell marker with a black
 * border and the [MarkerDictionary] payload) as an SVG at an exact physical size: the root element is `width="<w>mm"
 * height="<h>mm"` with a `viewBox` in millimetres, so one user unit is one millimetre. Black markers on white paper, a white
 * quiet zone around the board, a printed scale bar of known length and a caption. E8-1 (generator part).
 *
 * What this does NOT establish: the printed scale. Printers rescale, so the printed board is only as good as a ruler/caliper
 * check of the scale bar (the caption says so); the verification wizard and stored `BoardScaleCalibration` are separate work.
 */
public object BoardSvg {
    /** Identifier of the marker dictionary printed on the sheet (ADR-0011; changes if the dictionary or its generator changes). */
    public const val DICTIONARY_ID: String = "metrologie-own-5x5-16-v1"
    public const val VERIFY_NOTICE: String = "Verify printed size with a ruler/caliper before use; printer scaling invalidates it."

    private const val CAPTION_H = 3.2
    private const val CAPTION_LINES = 4
    private const val SCALE_BAR_BAND = 12.0 // tick labels + gap above the bar

    /** A layout from marker side and the white gap between markers (pitch = side + gap). */
    public fun layoutOf(cols: Int, rows: Int, markerMm: Double, gapMm: Double): BoardLayout {
        require(gapMm >= 0)
        return BoardLayout(cols, rows, markerMm, markerMm + gapMm)
    }

    public fun boardWidthMm(l: BoardLayout): Double = (l.cols - 1) * l.pitchMm + l.markerMm
    public fun boardHeightMm(l: BoardLayout): Double = (l.rows - 1) * l.pitchMm + l.markerMm

    /** Top-left of the board on the page: centred horizontally, [quietMm] below the top edge. */
    public fun boardOriginMm(l: BoardLayout, page: PageSize, quietMm: Double): DoubleArray = doubleArrayOf((page.widthMm - boardWidthMm(l)) / 2, quietMm)

    /**
     * @param quietMm white margin kept free of ink on every page edge (also the minimum distance between board and edge).
     * @param scaleBarMm length of the printed scale bar; it must fit the page width inside the margins.
     */
    public fun render(layout: BoardLayout, page: PageSize = PageSize.A4, quietMm: Double = 10.0, scaleBarMm: Double = 100.0): String {
        require(quietMm >= 5.0) { "quiet zone below 5 mm" }
        val bw = boardWidthMm(layout); val bh = boardHeightMm(layout)
        require(bw + 2 * quietMm <= page.widthMm) { "board ${num(bw)} mm wide does not fit ${page.name} with a ${num(quietMm)} mm quiet zone" }
        require(scaleBarMm > 0 && scaleBarMm + 2 * quietMm <= page.widthMm) { "scale bar does not fit the page width" }
        val barY = quietMm + bh + quietMm + SCALE_BAR_BAND
        val captionY = barY + 8.0
        require(captionY + CAPTION_LINES * CAPTION_H * 1.5 + quietMm <= page.heightMm) { "board, scale bar and caption do not fit ${page.name} height" }

        val (ox, oy) = boardOriginMm(layout, page, quietMm).let { it[0] to it[1] }
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"${num(page.widthMm)}mm\" height=\"${num(page.heightMm)}mm\" viewBox=\"0 0 ${num(page.widthMm)} ${num(page.heightMm)}\">\n")
        sb.append("<title>Metrologie fiducial board ${layout.cols}x${layout.rows}${if (layout.ring) " ring" else ""}, ${DICTIONARY_ID}</title>\n")
        sb.append("<rect x=\"0\" y=\"0\" width=\"${num(page.widthMm)}\" height=\"${num(page.heightMm)}\" fill=\"#ffffff\"/>\n")
        sb.append("<g id=\"markers\" shape-rendering=\"crispEdges\">\n")
        val cell = layout.markerMm / 7
        for (id in layout.printedIds()) {
            val mx = ox + (id % layout.cols) * layout.pitchMm; val my = oy + (id / layout.cols) * layout.pitchMm
            sb.append("<g id=\"marker-$id\">")
            sb.append("<rect x=\"${num(mx)}\" y=\"${num(my)}\" width=\"${num(layout.markerMm)}\" height=\"${num(layout.markerMm)}\" fill=\"#000000\"/>")
            val code = MarkerDictionary.codes[id]
            for (i in 0 until MarkerDictionary.N) for (j in 0 until MarkerDictionary.N) if (MarkerDictionary.bit(code, i, j) == 1) {
                sb.append("<rect x=\"${num(mx + (j + 1) * cell)}\" y=\"${num(my + (i + 1) * cell)}\" width=\"${num(cell)}\" height=\"${num(cell)}\" fill=\"#ffffff\"/>")
            }
            sb.append("</g>\n")
        }
        sb.append("</g>\n")

        // Scale bar: alternating 10 mm blocks (the last one shorter if the length is not a multiple of 10), exact total length.
        val bx = (page.widthMm - scaleBarMm) / 2
        sb.append("<g id=\"scale-bar\" shape-rendering=\"crispEdges\">\n")
        var k = 0; var x = 0.0
        while (x < scaleBarMm - 1e-9) {
            val seg = minOf(10.0, scaleBarMm - x)
            sb.append("<rect x=\"${num(bx + x)}\" y=\"${num(barY)}\" width=\"${num(seg)}\" height=\"3\" fill=\"${if (k % 2 == 0) "#000000" else "#ffffff"}\"/>\n")
            k++; x += seg
        }
        sb.append("<rect x=\"${num(bx + 0.1)}\" y=\"${num(barY + 0.1)}\" width=\"${num(scaleBarMm - 0.2)}\" height=\"2.8\" fill=\"none\" stroke=\"#000000\" stroke-width=\"0.2\"/>\n") // inset by half the stroke: the OUTER extent is exactly scaleBarMm
        sb.append("<text x=\"${num(bx)}\" y=\"${num(barY - 2)}\" font-size=\"3\" font-family=\"sans-serif\" fill=\"#000000\">0</text>\n")
        sb.append("<text x=\"${num(bx + scaleBarMm)}\" y=\"${num(barY - 2)}\" font-size=\"3\" font-family=\"sans-serif\" text-anchor=\"end\" fill=\"#000000\">${num(scaleBarMm)} mm</text>\n")
        sb.append("</g>\n")

        val lines = listOf(
            if (layout.ring) "Metrologie ring board ${layout.cols} x ${layout.rows}, blank stage inside, dictionary ${DICTIONARY_ID}, ids 0-${layout.cols * layout.rows - 1} border only."
            else "Metrologie fiducial board ${layout.cols} x ${layout.rows}, marker dictionary id ${DICTIONARY_ID} (ids 0-${layout.cols * layout.rows - 1}, row-major).",
            "Marker side ${num(layout.markerMm)} mm, gap ${num(layout.pitchMm - layout.markerMm)} mm, pitch ${num(layout.pitchMm)} mm (nominal design values). Page ${page.name} ${num(page.widthMm)} x ${num(page.heightMm)} mm.",
            "Scale bar above is ${num(scaleBarMm)} mm long when printed at 100% (actual size, no fit-to-page).",
            VERIFY_NOTICE,
        )
        check(lines.size == CAPTION_LINES)
        sb.append("<g id=\"caption\" font-family=\"sans-serif\" font-size=\"$CAPTION_H\" fill=\"#000000\">\n")
        for ((n, line) in lines.withIndex()) sb.append("<text x=\"${num(quietMm)}\" y=\"${num(captionY + n * CAPTION_H * 1.5)}\">${esc(line)}</text>\n")
        sb.append("</g>\n</svg>\n")
        return sb.toString()
    }

    /** Millimetre number with at most 4 decimals and no exponent (locale-independent, no java.*). */
    public fun num(v: Double): String {
        val scaled = (v * 10_000).roundToLong()
        val neg = scaled < 0
        val a = abs(scaled)
        val whole = a / 10_000; val frac = (a % 10_000).toString().padStart(4, '0').trimEnd('0')
        return (if (neg) "-" else "") + whole + (if (frac.isEmpty()) "" else ".$frac")
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

}
