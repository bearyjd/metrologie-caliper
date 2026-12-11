package io.github.bearyjd.metrologie.perception.fiducial

import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Generator tests (JVM source set: they use javax.xml, which common code must not). The round trip rasterises the SVG
 * with a minimal test-only rasteriser (axis-aligned filled rects, painter's order) and runs the detector on it: SYNTHETIC
 * evidence that the printed layout and the detector agree, not a statement about any real print or camera.
 */
class BoardSvgTest {
    private fun parse(svg: String): Element =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(ByteArrayInputStream(svg.toByteArray())).documentElement

    private fun rects(root: Element): List<Element> {
        val out = ArrayList<Element>()
        val nl = root.getElementsByTagName("rect")
        for (i in 0 until nl.length) out.add(nl.item(i) as Element)
        return out
    }

    /** Rasterise filled rects (fill #000 or #fff, no stroke-only) at [pxPerMm] into a luma image of the whole page. */
    private fun rasterise(root: Element, pxPerMm: Double): GrayImage {
        val vb = root.getAttribute("viewBox").split(" ").map { it.toDouble() }
        val w = (vb[2] * pxPerMm).roundToInt(); val h = (vb[3] * pxPerMm).roundToInt()
        val px = ByteArray(w * h) { 255.toByte() }
        for (r in rects(root)) {
            val fill = r.getAttribute("fill")
            if (fill != "#000000" && fill != "#ffffff") continue
            val x0 = (r.getAttribute("x").toDouble() * pxPerMm).roundToInt(); val y0 = (r.getAttribute("y").toDouble() * pxPerMm).roundToInt()
            val x1 = ((r.getAttribute("x").toDouble() + r.getAttribute("width").toDouble()) * pxPerMm).roundToInt()
            val y1 = ((r.getAttribute("y").toDouble() + r.getAttribute("height").toDouble()) * pxPerMm).roundToInt()
            val v = if (fill == "#000000") 0 else 255
            for (y in y0.coerceAtLeast(0) until y1.coerceAtMost(h)) for (x in x0.coerceAtLeast(0) until x1.coerceAtMost(w)) px[y * w + x] = v.toByte()
        }
        return GrayImage(w, h, px)
    }

    @Test fun svgIsWellFormedWithExactMillimetreDimensions() {
        for (page in listOf(PageSize.A4, PageSize.LETTER)) {
            val root = parse(BoardSvg.render(BoardLayout.PLACEHOLDER, page))
            assertEquals("svg", root.tagName)
            assertEquals("${BoardSvg.num(page.widthMm)}mm", root.getAttribute("width"))
            assertEquals("${BoardSvg.num(page.heightMm)}mm", root.getAttribute("height"))
            assertEquals("0 0 ${BoardSvg.num(page.widthMm)} ${BoardSvg.num(page.heightMm)}", root.getAttribute("viewBox"))
        }
        assertEquals("210mm", parse(BoardSvg.render(BoardLayout.PLACEHOLDER)).getAttribute("width"))
        assertEquals("297mm", parse(BoardSvg.render(BoardLayout.PLACEHOLDER)).getAttribute("height"))
        assertEquals("215.9mm", parse(BoardSvg.render(BoardLayout.PLACEHOLDER, PageSize.LETTER)).getAttribute("width"))
    }

    @Test fun markerGeometryAndScaleBarMatchTheParameters() {
        val layout = BoardSvg.layoutOf(4, 3, 28.0, 12.0)
        assertEquals(40.0, layout.pitchMm)
        val root = parse(BoardSvg.render(layout, PageSize.A4, quietMm = 12.0, scaleBarMm = 120.0))
        val bw = BoardSvg.boardWidthMm(layout)
        val o = BoardSvg.boardOriginMm(layout, PageSize.A4, 12.0)
        val markers = (0 until 12).map { id ->
            val g = root.getElementsByTagName("g").let { nl -> (0 until nl.length).map { nl.item(it) as Element }.first { it.getAttribute("id") == "marker-$id" } }
            g.getElementsByTagName("rect").item(0) as Element // the black square is the first rect of each marker group
        }
        for ((id, m) in markers.withIndex()) {
            assertEquals(28.0, m.getAttribute("width").toDouble(), 1e-9)
            assertEquals(o[0] + (id % 4) * 40.0, m.getAttribute("x").toDouble(), 1e-9)
            assertEquals(o[1] + (id / 4) * 40.0, m.getAttribute("y").toDouble(), 1e-9)
        }
        // quiet zone: nothing but the page background within quietMm of any edge, including the board itself
        assertTrue(o[0] >= 12.0 && o[0] + bw <= 210.0 - 12.0 && o[1] >= 12.0)
        // The drawn extent of the scale bar, computed from the SVG alone (fill and stroke of every rect in the group), is exactly the length.
        val bar = (0 until root.getElementsByTagName("g").length).map { root.getElementsByTagName("g").item(it) as Element }.first { it.getAttribute("id") == "scale-bar" }
        var minX = Double.MAX_VALUE; var maxX = -Double.MAX_VALUE
        val bars = bar.getElementsByTagName("rect")
        for (i in 0 until bars.length) {
            val r = bars.item(i) as Element
            val half = if (r.getAttribute("stroke").let { it.isNotEmpty() && it != "none" }) r.getAttribute("stroke-width").toDouble() / 2 else 0.0
            val x = r.getAttribute("x").toDouble()
            minX = minOf(minX, x - half); maxX = maxOf(maxX, x + r.getAttribute("width").toDouble() + half)
        }
        assertEquals(120.0, maxX - minX, 1e-6)
        assertEquals((210.0 - 120.0) / 2, minX, 1e-6, "centred on the page")
        val texts = root.textContent
        assertTrue("120 mm" in texts)
    }

    @Test fun captionStatesDictionarySizeAndTheVerifyWarning() {
        val text = parse(BoardSvg.render(BoardLayout.PLACEHOLDER)).textContent
        assertTrue(BoardSvg.DICTIONARY_ID in text)
        assertTrue("Marker side 30 mm" in text, text)
        assertTrue(BoardSvg.VERIFY_NOTICE in text)
        assertTrue("printer scaling invalidates it" in text)
    }

    @Test fun layoutsThatDoNotFitArePrintedNeverSilentlyClipped() {
        assertTrue(runCatching { BoardSvg.render(BoardLayout(6, 3, 30.0, 40.0)) }.isFailure, "6 x 40 mm does not fit A4 width")
        assertTrue(runCatching { BoardSvg.render(BoardLayout.PLACEHOLDER, quietMm = 2.0) }.isFailure)
        assertTrue(runCatching { BoardSvg.render(BoardSvg.layoutOf(2, 6, 30.0, 10.0)) }.isFailure, "no room left for scale bar and caption")
    }

    @Test fun rasterisedSvgIsDecodedByTheDetectorWithAllMarkersInPlace() {
        for ((layout, page) in listOf(BoardLayout.PLACEHOLDER to PageSize.A4, BoardSvg.layoutOf(3, 3, 24.0, 8.0) to PageSize.LETTER)) {
            val root = parse(BoardSvg.render(layout, page))
            val pxPerMm = 4.0
            val img = rasterise(root, pxPerMm)
            val found = BoardDetector(layout).detectMarkers(img)
            assertEquals((0 until layout.cols * layout.rows).toList(), found.map { it.id }.sorted(), "all markers decode")
            val o = BoardSvg.boardOriginMm(layout, page, 10.0)
            for (m in found) for (k in 0 until 4) {
                val c = assertNotNull(layout.corner(m.id, k))
                val ex = (o[0] + c[0]) * pxPerMm; val ey = (o[1] + c[1]) * pxPerMm
                assertTrue(abs(m.cornersPx[k][0] - ex) < 3 && abs(m.cornersPx[k][1] - ey) < 3, "marker ${m.id} corner $k at ${m.cornersPx[k].toList()} expected ~($ex,$ey)")
            }
            assertNotNull(BoardDetector(layout).detect(img), "pose from the printed layout")
        }
    }

    @Test fun writeBoardSvgsToolWritesBothPages() {
        // The entry point behind ./gradlew :perception:fiducial:writeBoardSvgs, run against a temp directory.
        val dir = kotlin.io.path.createTempDirectory("boards").toFile()
        try {
            WriteBoardSvgs.main(arrayOf(dir.absolutePath))
            for (name in listOf("a4", "letter")) {
                val f = File(dir, "metrologie-board-$name.svg")
                assertTrue(f.length() > 1000, name)
                parse(f.readText())
                assertTrue(File(dir, "metrologie-board-$name.pdf").readBytes().decodeToString().startsWith("%PDF-1.4"), name)
            }
        } finally { dir.deleteRecursively() }
    }
}
