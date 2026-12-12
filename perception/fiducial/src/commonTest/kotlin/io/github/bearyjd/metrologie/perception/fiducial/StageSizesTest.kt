package io.github.bearyjd.metrologie.perception.fiducial

import io.github.bearyjd.metrologie.perception.shape.ShapeProposer
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Synthetic end to end: render a stage board with a flat dark part of known size, rectify, read rough sizes. Self-consistency only; no real print or camera. */
class StageSizesTest {
    private val stage = BoardLayout.STAGE
    private val w = 960; private val h = 720; private val f = 0.8 * 960

    private fun sizes(rot: DoubleArray, dist: Double, part: (Double, Double) -> Boolean): io.github.bearyjd.metrologie.perception.shape.RoughSizes? {
        val view = SyntheticBoard.render(stage, w, h, f, rot, dist, part = part)
        val det = BoardDetector(stage)
        val markers = det.detectMarkers(view.image)
        val r = assertNotNull(StageRectifier.rectify(stage, view.image, markers), "no rectified stage (markers=${markers.size})")
        return ShapeProposer.roughSizes(r.image.pixels, r.image.width, r.image.height, r.pxPerMm)
    }

    private fun box(cx: Double, cy: Double, lx: Double, ly: Double) = { x: Double, y: Double -> abs(x - cx) <= lx / 2 && abs(y - cy) <= ly / 2 }

    @Test fun flatViewRecoversAnEightyByFiftyPart() {
        val c = 93.0 // stage centre (30..156)
        val s = assertNotNull(sizes(SyntheticBoard.rot(0.0, 0.0, 0.0), 480.0, box(c, c, 80.0, 50.0)))
        assertTrue(abs(s.lengthMm - 80) < 4, "length ${s.lengthMm}")
        assertTrue(abs(s.widthMm - 50) < 4, "width ${s.widthMm}")
    }

    @Test fun tiltedViewStillRecoversTheSizes() {
        val c = 93.0
        val s = assertNotNull(sizes(SyntheticBoard.rot(8.0, 12.0, 20.0), 500.0, box(c, c, 80.0, 50.0)))
        assertTrue(abs(s.lengthMm - 80) < 5, "length ${s.lengthMm}")
        assertTrue(abs(s.widthMm - 50) < 5, "width ${s.widthMm}")
    }

    @Test fun roundHoleDiameterIsRecovered() {
        val c = 93.0
        val part = { x: Double, y: Double -> box(c, c, 90.0, 60.0)(x, y) && (x - c) * (x - c) + (y - c) * (y - c) > 10.0 * 10.0 }
        val s = assertNotNull(sizes(SyntheticBoard.rot(0.0, 0.0, 0.0), 480.0, part))
        assertTrue(s.holeDiametersMm.size == 1 && abs(s.holeDiametersMm[0] - 20) < 3, "holes ${s.holeDiametersMm}")
    }

    @Test fun partCutOffByTheStageEdgeGivesNoSizes() {
        assertNull(sizes(SyntheticBoard.rot(0.0, 0.0, 0.0), 480.0, box(93.0, 93.0, 200.0, 50.0)))
    }

    @Test fun gridBoardHasNoStage() {
        val view = SyntheticBoard.render(BoardLayout.PLACEHOLDER, w, h, f, SyntheticBoard.rot(0.0, 0.0, 0.0), 480.0)
        assertNull(StageRectifier.rectify(BoardLayout.PLACEHOLDER, view.image, BoardDetector().detectMarkers(view.image)))
    }

    private fun rotatedBox(deg: Double, lx: Double, ly: Double): (Double, Double) -> Boolean {
        val a = deg * kotlin.math.PI / 180; val c = 93.0
        return { x, y -> val dx = x - c; val dy = y - c; abs(dx * kotlin.math.cos(a) + dy * kotlin.math.sin(a)) <= lx / 2 && abs(-dx * kotlin.math.sin(a) + dy * kotlin.math.cos(a)) <= ly / 2 }
    }

    @Test fun rotatedPartsAreNotBiasedHigh() {
        for (deg in listOf(1.5, 7.0, 31.0)) {
            val s = assertNotNull(sizes(SyntheticBoard.rot(0.0, 0.0, 0.0), 480.0, rotatedBox(deg, 80.0, 50.0)), "deg $deg")
            assertTrue(abs(s.lengthMm - 80) < 2.5, "deg $deg length ${s.lengthMm}")
            assertTrue(abs(s.widthMm - 50) < 2.5, "deg $deg width ${s.widthMm}")
        }
    }

    @Test fun tooFewOrBunchedMarkersAreRefused() {
        val view = SyntheticBoard.render(stage, w, h, f, SyntheticBoard.rot(0.0, 0.0, 0.0), 480.0)
        val all = BoardDetector(stage).detectMarkers(view.image)
        assertNull(StageRectifier.rectify(stage, view.image, all.take(3)))
        val oneRow = all.filter { it.id in 0..3 }
        assertNull(StageRectifier.rectify(stage, view.image, oneRow), "four markers in one row must not give a stage")
        assertNotNull(StageRectifier.rectify(stage, view.image, all))
    }

    @Test fun duplicateAndUnprintedIdsAreIgnored() {
        val view = SyntheticBoard.render(stage, w, h, f, SyntheticBoard.rot(0.0, 0.0, 0.0), 480.0)
        val all = BoardDetector(stage).detectMarkers(view.image)
        val fake = DetectedMarker(5, all[0].cornersPx, 0) // id 5 is not printed on the ring
        val r = assertNotNull(StageRectifier.rectify(stage, view.image, all + fake))
        assertTrue(r.markersUsed == all.size, "used ${r.markersUsed} of ${all.size}")
    }
}
