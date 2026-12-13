package io.github.bearyjd.metrologie.perception.fiducial

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Synthetic only: shows the stage board prints and is detected by the same pipeline; no real print or camera has been tried. */
class StageBoardTest {
    private val stage = BoardLayout.STAGE

    @Test fun ringPrintsTheBorderCellsOnly() {
        assertEquals(listOf(0, 1, 2, 3, 4, 7, 8, 11, 12, 13, 14, 15), stage.printedIds())
        assertEquals(16 - 4, stage.printedIds().size)
        assertEquals(12, BoardLayout.PLACEHOLDER.printedIds().size) // the grid board still prints every cell
        assertNull(BoardLayout.PLACEHOLDER.stageMm())
        assertContentEquals(doubleArrayOf(30.0, 30.0, 156.0, 156.0), stage.stageMm()!!)
    }

    @Test fun stageSvgHasTwelveMarkersAndFitsBothPages() {
        for (page in listOf(PageSize.A4, PageSize.LETTER)) {
            val svg = BoardSvg.render(stage, page)
            assertEquals(12, Regex("<g id=\"marker-").findAll(svg).count())
            assertFalse(svg.contains("id=\"marker-5\""))
            assertTrue(BoardPdf.render(stage, page).isNotEmpty())
        }
    }

    @Test fun detectsTheStageBoardInASyntheticView() {
        val w = 640; val h = 480; val f = 0.8 * 640
        val view = SyntheticBoard.render(stage, w, h, f, SyntheticBoard.rot(0.0, 0.0, 0.0), 420.0)
        val d = assertNotNull(BoardDetector(stage).detect(view.image), "stage board not detected")
        assertTrue(d.markers.size >= 10, "markers=${d.markers.size}")
        assertTrue(d.markers.all { it.id in stage.printedIds() })
    }

    @Test fun detectsATiltedStageBoard() {
        val w = 640; val h = 480; val f = 0.8 * 640
        val view = SyntheticBoard.render(stage, w, h, f, SyntheticBoard.rot(10.0, 15.0, 20.0), 460.0)
        assertNotNull(BoardDetector(stage).detect(view.image), "tilted stage board not detected")
    }

    @Test fun gridDetectorRefusesTheStageBoardInsteadOfMisfitting() {
        val view = SyntheticBoard.render(stage, 640, 480, 0.8 * 640, SyntheticBoard.rot(0.0, 0.0, 0.0), 420.0)
        val grid = BoardDetector(BoardLayout.PLACEHOLDER)
        assertNull(grid.detect(view.image))
        assertTrue(grid.lastOtherBoard)
    }

    @Test fun stageDetectorFitsPoseAtTheRightScale() {
        val view = SyntheticBoard.render(stage, 640, 480, 0.8 * 640, SyntheticBoard.rot(0.0, 0.0, 0.0), 420.0)
        val d = assertNotNull(BoardDetector(stage).detect(view.image))
        val dz = kotlin.math.abs(d.pose.pose.tz * 1000 - view.tMm[2]) / view.tMm[2]
        assertTrue(dz < 0.04, "depth off by ${dz * 100}%")
    }

    @Test fun captionLinesStayShortEnoughForTheNarrowestPage() {
        for (line in Regex("<text x=\"10\" y=\"[0-9.]+\">([^<]*)</text>").findAll(BoardSvg.render(stage, PageSize.A4)).map { it.groupValues[1] })
            assertTrue(line.length <= 110, "caption line of ${line.length} chars: $line")
    }

    @Test fun stageVerificationLengthsAllFitA155mmCaliper() {
        val targets = BoardVerificationFlow.targetsFor(stage, 100.0)
        assertEquals(6, targets.size)
        assertTrue(targets.all { it.nominalMm <= 150.0 }, targets.map { it.nominalMm }.toString())
        assertEquals(listOf(100.0, 126.0, 126.0, 52.0, 52.0, 30.0), targets.map { it.nominalMm })
        assertTrue(targets.any { it.axis == BoardAxis.X } && targets.any { it.axis == BoardAxis.Y })
    }
}
