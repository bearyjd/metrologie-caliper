package io.github.bearyjd.metrologie.perception.fiducial

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class BoardPdfTest {
    private fun pdf(page: PageSize) = BoardPdf.render(BoardLayout.PLACEHOLDER, page).decodeToString()

    @Test fun pageIsExactlyThePaperSize() {
        assertTrue("/MediaBox[0 0 612 792]" in pdf(PageSize.LETTER), "US Letter is 8.5 x 11 in = 612 x 792 pt")
        assertTrue("/MediaBox[0 0 595.2756 841.8898]" in pdf(PageSize.A4))
        assertTrue("/PrintScaling/None" in pdf(PageSize.LETTER), "viewers should default to actual size")
    }

    @Test fun crossReferenceTableIsConsistent() {
        val s = pdf(PageSize.A4)
        assertTrue(s.startsWith("%PDF-1.4\n") && s.endsWith("%%EOF\n"))
        val xref = s.substringAfterLast("startxref\n").substringBefore('\n').toInt()
        assertTrue(s.startsWith("xref\n", xref))
        val entries = s.substring(xref).lines().drop(2).take(6)
        assertEquals("0000000000 65535 f ", entries[0])
        for ((i, e) in entries.drop(1).withIndex()) assertTrue(s.startsWith("${i + 1} 0 obj", e.substringBefore(' ').toInt()), "object ${i + 1}")
        val declared = Regex("/Length (\\d+)>>\nstream\n").find(s)!!.groupValues[1].toInt()
        assertEquals(declared, s.substringAfter("stream\n").substringBefore("endstream").length)
    }

    @Test fun everyDrawnRectOfTheSvgIsInThePdf() {
        for (page in listOf(PageSize.A4, PageSize.LETTER)) {
            val svg = BoardSvg.render(BoardLayout.PLACEHOLDER, page)
            val filled = Regex("<rect [^>]*fill=\"#[0-9a-f]{6}\"[^>]*/>").findAll(svg).count()
            val stroked = Regex("<rect [^>]*fill=\"none\"").findAll(svg).count()
            val s = pdf(page)
            assertEquals(filled, Regex(" re f\n").findAll(s).count())
            assertEquals(stroked, Regex(" re S\n").findAll(s).count())
        }
    }

    @Test fun scaleBarBlocksAddUpToTheDesignedLength() {
        val s = pdf(PageSize.LETTER)
        val barH = "8.5039" // 3 mm in points
        val widths = Regex("([0-9.]+) ([0-9.]+) ([0-9.]+) $barH re f").findAll(s).map { it.groupValues[3].toDouble() }.toList()
        assertEquals(10, widths.size)
        assertTrue(abs(widths.sum() - 100.0 * 72.0 / 25.4) < 0.001, "100 mm = 283.4646 pt, got ${widths.sum()}")
    }

    @Test fun markerSideIsDrawnAtItsMillimetreSize() {
        val s = pdf(PageSize.A4)
        val side = (30.0 * 72.0 / 25.4)
        val black = Regex("([0-9.]+) ([0-9.]+) ([0-9.]+) ([0-9.]+) re f").findAll(s).map { it.groupValues[3].toDouble() to it.groupValues[4].toDouble() }.filter { abs(it.first - side) < 0.001 && abs(it.second - side) < 0.001 }.count()
        assertEquals(12, black, "12 marker squares of 30 mm")
    }

    @Test fun unknownSvgFeaturesAreRefusedNotPrintedWrong() {
        assertFailsWith<IllegalStateException> { BoardPdf.fromSvg("<svg width=\"10mm\" height=\"10mm\" viewBox=\"0 0 10 10\"><circle r=\"1\"/></svg>") }
        assertFailsWith<IllegalArgumentException> { BoardPdf.fromSvg("<svg width=\"10mm\" height=\"10mm\" viewBox=\"0 0 10 10\"><rect x=\"0\" y=\"0\" width=\"1\" height=\"1\" fill=\"#000000\" transform=\"scale(2)\"/></svg>") }
        assertFailsWith<IllegalArgumentException> { BoardPdf.fromSvg("<svg width=\"10\" height=\"10\" viewBox=\"0 0 10 10\"></svg>") }
    }
}
