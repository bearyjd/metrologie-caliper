package io.github.bearyjd.metrologie.perception.fiducial

import io.github.bearyjd.metrologie.perception.PerceptionConfig
import io.github.bearyjd.metrologie.perception.Pose3
import io.github.bearyjd.metrologie.perception.PoseEstimate
import io.github.bearyjd.metrologie.perception.PoseSource
import io.github.bearyjd.metrologie.perception.RegistrationState
import io.github.bearyjd.metrologie.perception.TimeNs
import io.github.bearyjd.metrologie.perception.markeronly.BoardObservation
import io.github.bearyjd.metrologie.perception.markeronly.MarkerOnlyPerception
import kotlinx.coroutines.test.runTest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * All images here are synthetic and generated in code. Tolerances check that the detector is self-consistent with the
 * renderer's camera (which the detector is told about only through the assumed focal length); they are NOT accuracy
 * claims about a real camera or a real print (no experiment has run, ADR-0001). In particular every pose check below is
 * SELF-CONSISTENT: the detector's assumed focal length equals the focal length the renderer used (f = 0.8 * width), so
 * agreement shows the pipeline is internally coherent, not that an unknown real camera is handled. The false-positive
 * tests use synthetic clutter-like patterns only; they are not a measured false-positive rate on real scenes.
 */
class BoardDetectorTest {
    private val layout = BoardLayout.PLACEHOLDER
    private val w = 640
    private val h = 480
    private val f = 0.8 * 640 // equals the detector's assumed focal length so the geometry test is self-consistent

    private fun rotAngleDeg(a: DoubleArray, qx: Double, qy: Double, qz: Double, qw: Double): Double {
        // quaternion -> matrix, compare with a (row-major): angle of a^T * b
        val b = doubleArrayOf(
            1 - 2 * (qy * qy + qz * qz), 2 * (qx * qy - qz * qw), 2 * (qx * qz + qy * qw),
            2 * (qx * qy + qz * qw), 1 - 2 * (qx * qx + qz * qz), 2 * (qy * qz - qx * qw),
            2 * (qx * qz - qy * qw), 2 * (qy * qz + qx * qw), 1 - 2 * (qx * qx + qy * qy),
        )
        var tr = 0.0
        for (i in 0 until 3) for (k in 0 until 3) tr += a[k * 3 + i] * b[k * 3 + i]
        return acos(((tr - 1) / 2).coerceIn(-1.0, 1.0)) * 180 / PI
    }

    private fun check(view: SyntheticView, minMarkers: Int, maxAngleDeg: Double = 4.0): BoardDetection {
        val det = BoardDetector(layout)
        val d = assertNotNull(det.detect(view.image), "board not detected")
        assertTrue(d.markers.size >= minMarkers, "markers=${d.markers.size}")
        assertTrue(d.markers.all { it.hammingErrors <= MarkerDictionary.MAX_CORRECTION })
        val p = d.pose.pose
        val ang = rotAngleDeg(view.r, p.qx, p.qy, p.qz, p.qw)
        assertTrue(ang < maxAngleDeg, "rotation off by $ang deg")
        val dz = abs(p.tz * 1000 - view.tMm[2]) / view.tMm[2]
        assertTrue(dz < 0.04, "depth off by ${dz * 100}%")
        assertEquals(PoseSource.MARKER_PNP, d.pose.source)
        assertEquals(false, d.camera.calibrated)
        assertNull(d.pose.sigma, "no uncertainty is claimed")
        return d
    }

    @Test fun dictionaryIsSeparated() {
        assertEquals(MarkerDictionary.SIZE, MarkerDictionary.codes.toSet().size)
        for (a in MarkerDictionary.codes.indices) for (b in MarkerDictionary.codes.indices) {
            val ra = MarkerDictionary.rotations(MarkerDictionary.codes[a])
            for (k in 0..3) {
                if (a == b && k == 0) continue
                assertTrue((ra[k] xor MarkerDictionary.codes[b]).countOneBits() >= MarkerDictionary.MIN_DISTANCE)
            }
        }
    }

    @Test fun dictionaryConstraintsHold() {
        val codes = MarkerDictionary.codes
        assertTrue(codes.all { MarkerDictionary.whiteWeight(it) in MarkerDictionary.MIN_WHITE..MarkerDictionary.MAX_WHITE }, "white-cell weight")
        // Independent brute-force recomputation of the stated minimum distance over all 4 rotations (not via the helper under test).
        var minD = Int.MAX_VALUE
        for (a in codes.indices) for (b in codes.indices) {
            var r = codes[a]
            for (k in 0..3) {
                if (!(a == b && k == 0)) minD = minOf(minD, (r xor codes[b]).countOneBits())
                r = MarkerDictionary.rotateCw(r)
            }
        }
        assertTrue(minD >= MarkerDictionary.MIN_DISTANCE, "stated MIN_DISTANCE ${MarkerDictionary.MIN_DISTANCE}, recomputed $minD")
        assertEquals(minD, MarkerDictionary.minDistance(codes))
        // Reflection safety: a mirrored print must not read as another entry (distance >= MIN_MIRROR_DISTANCE under any rotation).
        for (a in codes.indices) {
            var m = MarkerDictionary.mirror(codes[a])
            for (k in 0..3) {
                for (b in codes.indices) if (b != a) assertTrue((m xor codes[b]).countOneBits() >= MarkerDictionary.MIN_MIRROR_DISTANCE, "mirror of $a close to $b")
                m = MarkerDictionary.rotateCw(m)
            }
        }
        // Single-bit correction is unambiguous: every 1-bit flip of every rotation of every code decodes to that code.
        for (a in codes.indices) for (k in 0..3) for (bit in 0 until 25) {
            val obs = MarkerDictionary.rotations(codes[a])[k] xor (1 shl bit)
            assertEquals(a to k, MarkerDictionary.match(obs))
        }
    }

    @Test fun frontalBoardDetectsAllMarkersAndPoseIsSelfConsistent() {
        val d = check(SyntheticBoard.render(layout, w, h, f, SyntheticBoard.rot(0.0, 0.0, 0.0), 330.0), 12)
        assertTrue(d.residualPx < 1.5, "residual ${d.residualPx}")
    }

    @Test fun inPlaneRotationsKeepCornerOrderAndIds() {
        for (roll in listOf(37.0, 90.0, 180.0, 271.0)) {
            val d = check(SyntheticBoard.render(layout, w, h, f, SyntheticBoard.rot(0.0, 0.0, roll), 330.0), 12)
            assertTrue(d.residualPx < 1.5, "roll=$roll residual ${d.residualPx}")
        }
    }

    @Test fun perspectiveViewsAreSelfConsistentWithRenderFocal() {
        for ((yaw, pitch, roll) in listOf(Triple(35.0, 0.0, 10.0), Triple(0.0, 40.0, -20.0), Triple(-30.0, 25.0, 140.0))) {
            val d = check(SyntheticBoard.render(layout, w, h, f, SyntheticBoard.rot(yaw, pitch, roll), 360.0), 10, maxAngleDeg = 6.0)
            assertTrue(d.residualPx < 2.5, "yaw=$yaw pitch=$pitch residual ${d.residualPx}")
        }
    }

    @Test fun noisyBlurredViewIsSelfConsistentWithRenderFocal() {
        check(SyntheticBoard.render(layout, w, h, f, SyntheticBoard.rot(15.0, 10.0, 25.0), 340.0, noiseSigma = 10.0, seed = 7, blur = true), 8, maxAngleDeg = 8.0)
    }

    @Test fun partialViewGivesFewerMarkersAndSingleMarkerGivesNoPose() {
        val v = SyntheticBoard.render(layout, w, h, f, SyntheticBoard.rot(0.0, 0.0, 0.0), 330.0)
        // blank all but the left two columns of the image content: keep markers 0,1 area only
        val px = v.image.pixels.copyOf()
        for (y in 0 until h) for (x in 0 until w) if (x > 330) px[y * w + x] = 110.toByte()
        val two = BoardDetector(layout).detect(GrayImage(w, h, px))
        assertNotNull(two); assertTrue(two.markers.size in 2..8)
        for (y in 0 until h) for (x in 0 until w) if (x > 190 || y > 200) px[y * w + x] = 110.toByte()
        val det = BoardDetector(layout)
        val one = det.detectMarkers(GrayImage(w, h, px))
        assertTrue(one.size <= 1)
        assertNull(det.detect(GrayImage(w, h, px)), "a single marker must not yield a pose")
    }

    @Test fun noiseAndBlockNoiseGiveNoDetections() {
        val det = BoardDetector(layout)
        for (seed in 1L..8L) {
            val rng = Lcg(seed)
            val uniform = GrayImage(w, h, ByteArray(w * h) { rng.nextInt(256).toByte() })
            assertEquals(0, det.detectMarkers(uniform).size, "uniform noise seed $seed")
            for (cell in listOf(6, 9, 14)) {
                val bw = (w + cell - 1) / cell; val bh = (h + cell - 1) / cell
                val blocks = BooleanArray(bw * bh) { rng.nextInt(2) == 1 }
                val img = GrayImage(w, h, ByteArray(w * h) { val x = it % w; val y = it / w; (if (blocks[(y / cell) * bw + x / cell]) 235 else 20).toByte() })
                assertEquals(0, det.detectMarkers(img).size, "block noise cell=$cell seed $seed")
                assertNull(det.detect(img))
            }
        }
    }

    @Test fun largeBusyRandomTextureGivesNoAcceptedMarkersAtAnyScale() {
        // Binary random block textures whose cell sizes span the whole scale range (a marker's 7x7 grid spans 7 cells, so
        // 12..80 px cells look like markers of ~84..560 px) at two resolutions, all scales active. Deterministic seeds: this
        // is a SYNTHETIC check that these particular images yield 0 accepted markers (and that candidates do get generated),
        // not a measured false-positive rate; chance dictionary hits grow with candidates x scales (see detectMarkers).
        var candidates = 0
        var accepted = 0
        for ((fw, fh) in listOf(640 to 480, 1280 to 720)) {
            val det = BoardDetector(anyIdLayout)
            for (seed in 1L..4L) for (cell in listOf(8, 12, 20, 32, 48, 80)) {
                val rng = Lcg(seed * 100 + cell)
                val bw = (fw + cell - 1) / cell; val bh = (fh + cell - 1) / cell
                val blocks = BooleanArray(bw * bh) { rng.nextInt(2) == 1 }
                val img = GrayImage(fw, fh, ByteArray(fw * fh) { val x = it % fw; val y = it / fw; (if (blocks[(y / cell) * bw + x / cell]) 235 else 20).toByte() })
                accepted += det.detectMarkers(img).size
                candidates += det.lastCandidateCount
            }
        }
        assertTrue(candidates > 0, "the textures must actually produce quad candidates, otherwise this test proves nothing")
        assertEquals(0, accepted, "accepted markers in random texture ($candidates candidates)")
    }

    @Test fun plainAndEmptyImagesGiveNothing() {
        val det = BoardDetector(layout)
        assertNull(det.detect(GrayImage(w, h, ByteArray(w * h) { 128.toByte() })))
        assertNull(det.detect(GrayImage(w, h, ByteArray(w * h))))
    }

    @Test fun detectionDrivesRegistrationTransitions() = runTest {
        val p = MarkerOnlyPerception()
        p.start(PerceptionConfig())
        assertEquals(RegistrationState.UNREGISTERED, p.registration.value.state)
        val det = BoardDetector(layout)
        val goodView = SyntheticBoard.render(layout, w, h, f, SyntheticBoard.rot(10.0, 5.0, 20.0), 340.0)
        val good = goodView.image
        val t0 = 1_000_000_000L
        p.onObservation(assertNotNull(det.observe(good, TimeNs(t0))))
        val reg = p.registration.value
        assertEquals(RegistrationState.REGISTERED, reg.state, "residual ${reg.residualPx} markers ${reg.markerCount}")
        assertEquals(PoseSource.MARKER_PNP, reg.source)
        assertTrue(reg.canPlaceOverlay)
        // detector goes silent: degrades to REACQUIRE by the timer, never stays REGISTERED
        p.tick(t0 + 600_000_000L)
        assertEquals(RegistrationState.REACQUIRE, p.registration.value.state)
        // two markers only: seen but below the marker policy -> ACQUIRING, no overlay placement
        val px = keepOnly(goodView, setOf(0, 1, 5)).pixels
        val partial = det.observe(GrayImage(w, h, px), TimeNs(t0 + 700_000_000L))
        assertNotNull(partial)
        p.onObservation(partial)
        assertTrue(partial.markerCount < 4, "fixture must give <4 markers, got ${partial.markerCount}; see markerCountGatesRegistration")
        assertEquals(RegistrationState.ACQUIRING, p.registration.value.state)
        assertTrue(!p.registration.value.canPlaceOverlay)
        // an observation arriving after close() is ignored
        p.close()
        p.onObservation(BoardObservation(TimeNs(t0), good.let { det.detect(it)!!.camera }, PoseEstimate(Pose3(0.0, 0.0, 0.3, 0.0, 0.0, 0.0, 1.0), PoseSource.MARKER_PNP), 12, 0.3))
        assertEquals(RegistrationState.UNREGISTERED, p.registration.value.state)
    }

    @Test fun lowResidualImpliesNothingAboutAccuracy() {
        // Documented behaviour: with a wrong assumed focal length the residual rises, so it is a consistency indicator only.
        val v = SyntheticBoard.render(layout, w, h, f, SyntheticBoard.rot(30.0, 20.0, 0.0), 330.0)
        val right = BoardDetector(layout, 0.8).detect(v.image)!!
        val wrong = BoardDetector(layout, 1.6).detect(v.image)!!
        assertTrue(wrong.residualPx > right.residualPx)
    }

    @Test fun markersCutByTheFrameEdgeNeverDecode() {
        val v = SyntheticBoard.render(layout, w, h, f, SyntheticBoard.rot(0.0, 0.0, 0.0), 330.0)
        val det = BoardDetector(layout)
        val ref = det.detectMarkers(v.image)
        assertTrue(ref.isNotEmpty())
        // Slide the board across the left edge (then the top edge) one pixel at a time: clipped markers must not decode.
        val left = ref.minOf { m -> m.cornersPx.minOf { it[0] } }.toInt()
        for (shift in (left - 6)..(left + 48)) {
            val px = ByteArray(w * h) { 110.toByte() }
            for (y in 0 until h) for (x in 0 until w - shift) if (x + shift in 0 until w) px[y * w + x] = v.image.pixels[y * w + x + shift]
            for (m in det.detectMarkers(GrayImage(w, h, px))) for (c in m.cornersPx) {
                assertTrue(c[0] >= 1 && c[0] <= w - 2 && c[1] >= 1 && c[1] <= h - 2, "shift=$shift id=${m.id} corner at edge ${c[0]},${c[1]}")
            }
        }
        val top = ref.minOf { m -> m.cornersPx.minOf { it[1] } }.toInt()
        for (shift in (top - 6)..(top + 48)) {
            val px = ByteArray(w * h) { 110.toByte() }
            for (y in 0 until h - shift) for (x in 0 until w) if (y + shift in 0 until h) px[y * w + x] = v.image.pixels[(y + shift) * w + x]
            for (m in det.detectMarkers(GrayImage(w, h, px))) for (c in m.cornersPx) {
                assertTrue(c[1] >= 1 && c[1] <= h - 2 && c[0] >= 1 && c[0] <= w - 2, "row shift=$shift id=${m.id}")
            }
        }
    }

    private fun marker(id: Int, pts: List<DoubleArray>) = DetectedMarker(id, pts, 0)

    @Test fun degenerateMarkerGeometryYieldsNoPoseRatherThanNaN() {
        val det = BoardDetector(layout)
        fun p(x: Double, y: Double) = doubleArrayOf(x, y)
        val cases = mapOf(
            "all corners identical" to listOf(marker(0, List(4) { p(100.0, 100.0) }), marker(1, List(4) { p(100.0, 100.0) })),
            "collinear corners" to listOf(
                marker(0, listOf(p(10.0, 50.0), p(20.0, 50.0), p(30.0, 50.0), p(40.0, 50.0))),
                marker(1, listOf(p(50.0, 50.0), p(60.0, 50.0), p(70.0, 50.0), p(80.0, 50.0))),
            ),
            "NaN corner" to listOf(marker(0, listOf(p(Double.NaN, 1.0), p(2.0, 3.0), p(4.0, 5.0), p(6.0, 7.0))), marker(1, List(4) { p(9.0, 9.0) })),
            "infinite corner" to listOf(marker(0, listOf(p(Double.POSITIVE_INFINITY, 1.0), p(2.0, 3.0), p(4.0, 5.0), p(6.0, 7.0))), marker(1, List(4) { p(9.0, 9.0) })),
        )
        for ((name, ms) in cases) {
            val d = det.estimatePose(w, h, ms)
            if (d != null) {
                val q = d.pose.pose
                assertTrue(listOf(d.residualPx, q.tx, q.ty, q.tz, q.qx, q.qy, q.qz, q.qw).all { it.isFinite() } && q.tz > 0, "$name produced a non-finite or behind-camera pose")
            }
        }
        // The explicit pathological ones must be rejected outright.
        assertNull(det.estimatePose(w, h, cases.getValue("NaN corner")))
        assertNull(det.estimatePose(w, h, cases.getValue("infinite corner")))
        assertNull(det.estimatePose(w, h, cases.getValue("all corners identical")))
    }

    @Test fun ordinaryDetectionsAreAlwaysFinite() {
        val d = BoardDetector(layout).detect(SyntheticBoard.render(layout, w, h, f, SyntheticBoard.rot(20.0, 10.0, 5.0), 340.0).image)!!
        val q = d.pose.pose
        assertTrue(listOf(d.residualPx, q.tx, q.ty, q.tz, q.qx, q.qy, q.qz, q.qw).all { it.isFinite() })
    }

    /** Blanks the image outside the bounding boxes of the chosen markers' detected quads, so exactly those markers remain. */
    private fun keepOnly(view: SyntheticView, ids: Set<Int>): GrayImage {
        val all = BoardDetector(layout).detectMarkers(view.image)
        val px = ByteArray(w * h) { 110.toByte() }
        for (m in all.filter { it.id in ids }) {
            val x0 = m.cornersPx.minOf { it[0] }.toInt() - 3; val x1 = m.cornersPx.maxOf { it[0] }.toInt() + 3
            val y0 = m.cornersPx.minOf { it[1] }.toInt() - 3; val y1 = m.cornersPx.maxOf { it[1] }.toInt() + 3
            for (y in y0.coerceAtLeast(0)..y1.coerceAtMost(h - 1)) for (x in x0.coerceAtLeast(0)..x1.coerceAtMost(w - 1)) px[y * w + x] = view.image.pixels[y * w + x]
        }
        return GrayImage(w, h, px)
    }

    @Test fun markerCountGatesRegistration() = runTest {
        val view = SyntheticBoard.render(layout, w, h, f, SyntheticBoard.rot(0.0, 0.0, 0.0), 330.0)
        val subsets = listOf(setOf(0), setOf(0, 1), setOf(0, 1, 5), setOf(0, 1, 5, 6), setOf(0, 1, 2, 5, 6, 7))
        for (ids in subsets) {
            val img = keepOnly(view, ids)
            val det = BoardDetector(layout)
            assertEquals(ids.size, det.detectMarkers(img).size, "fixture should keep exactly $ids")
            val obs = det.observe(img, TimeNs(1_000_000_000L))
            if (ids.size < 2) { assertNull(obs); continue }
            assertNotNull(obs)
            val p = MarkerOnlyPerception(); p.start(PerceptionConfig())
            p.onObservation(obs)
            val reg = p.registration.value
            if (ids.size < 4) {
                assertEquals(RegistrationState.ACQUIRING, reg.state, "${ids.size} markers must stay ACQUIRING")
                assertTrue(!reg.canPlaceOverlay)
            } else {
                assertTrue(obs.reprojectionRmsPx!! <= 1.5, "self-consistent frontal fixture residual ${obs.reprojectionRmsPx}")
                assertEquals(RegistrationState.REGISTERED, reg.state)
            }
        }
    }

    @Test fun enoughMarkersButHighResidualStaysAcquiring() = runTest {
        // A deliberately wrong assumed focal length (self-consistency broken on purpose) pushes the residual over the 1.5 px gate.
        val view = SyntheticBoard.render(layout, w, h, f, SyntheticBoard.rot(35.0, 25.0, 10.0), 330.0)
        val obs = BoardDetector(layout, assumedFocalOverWidth = 2.5).observe(view.image, TimeNs(1_000_000_000L))
        assertNotNull(obs)
        assertTrue(obs.markerCount >= 4)
        assertTrue(obs.reprojectionRmsPx!! > 1.5, "precondition: residual ${obs.reprojectionRmsPx}")
        val p = MarkerOnlyPerception(); p.start(PerceptionConfig())
        p.onObservation(obs)
        assertEquals(RegistrationState.ACQUIRING, p.registration.value.state)
        assertTrue(!p.registration.value.canPlaceOverlay)
    }

    // ---- false-positive resistance (synthetic clutter-like patterns; no real-scene rate is claimed) --------------------

    /** 16 markers, so no dictionary id is filtered out by the layout: negatives must be rejected by the decoder itself. */
    private val wideLayout = BoardLayout(4, 4, 30.0, 40.0)
    private val paper = 232
    private val ink = 25

    /** Renders a 7x7-cell marker (black border) carrying an arbitrary 5x5 [code] on a paper-coloured canvas. */
    private fun drawCode(code: Int, cellPx: Int = 6): GrayImage {
        // Same canvas as the board tests (the detector's adaptive window scales with the image, not the marker).
        val px = ByteArray(w * h) { paper.toByte() }
        val offX = (w - 7 * cellPx) / 2; val offY = (h - 7 * cellPx) / 2
        for (i in 0 until 7) for (j in 0 until 7) {
            val black = i == 0 || j == 0 || i == 6 || j == 6 || MarkerDictionary.bit(code, i - 1, j - 1) == 0
            if (!black) continue
            for (y in 0 until cellPx) for (x in 0 until cellPx) px[(offY + i * cellPx + y) * w + offX + j * cellPx + x] = ink.toByte()
        }
        return GrayImage(w, h, px)
    }

    private fun dictDistance(code: Int): Int = MarkerDictionary.codes.minOf { c -> MarkerDictionary.rotations(c).minOf { (it xor code).countOneBits() } }

    @Test fun dictionaryCodeIsDecodedByTheSameDrawingPath() {
        // Control for the negative tests below: the drawing helper must be able to produce a decodable marker.
        for ((id, c) in MarkerDictionary.codes.withIndex()) {
            val found = BoardDetector(wideLayout).detectMarkers(drawCode(c))
            assertEquals(listOf(id), found.map { it.id }, "id $id")
        }
    }

    @Test fun twoBitFlippedDictionaryCodesAreRejected() {
        val det = BoardDetector(wideLayout)
        var tried = 0
        for (c in MarkerDictionary.codes) for (a in 0 until 25) for (b in a + 1 until 25 step 3) {
            val flipped = c xor (1 shl a) xor (1 shl b)
            if (dictDistance(flipped) <= MarkerDictionary.MAX_CORRECTION) continue
            assertEquals(0, det.detectMarkers(drawCode(flipped)).size, "flip $a,$b of ${c.toString(2)}")
            tried++
        }
        assertTrue(tried > 500, "tried $tried")
    }

    @Test fun oneBitFlippedDictionaryCodeIsStillCorrected() {
        val c = MarkerDictionary.codes[3]
        val d = BoardDetector(wideLayout).detectMarkers(drawCode(c xor (1 shl 12)))
        assertEquals(1, d.size); assertEquals(3, d[0].id); assertEquals(1, d[0].hammingErrors)
    }

    @Test fun nearMissNonDictionaryPatternsAreRejected() {
        val det = BoardDetector(wideLayout)
        val rng = Lcg(99)
        var tried = 0
        while (tried < 300) {
            val code = rng.nextInt(1 shl 25)
            if (dictDistance(code) <= MarkerDictionary.MAX_CORRECTION) continue // would legitimately decode
            assertEquals(0, det.detectMarkers(drawCode(code, cellPx = 5 + rng.nextInt(2))).size, "code ${code.toString(2)}")
            tried++
        }
    }

    @Test fun stripesAndCheckerboardsGiveNothing() {
        val det = BoardDetector(wideLayout)
        for (period in listOf(4, 6, 8, 12, 20, 40)) {
            val vertical = GrayImage(w, h, ByteArray(w * h) { (if ((it % w / period) % 2 == 0) ink else paper).toByte() })
            val horizontal = GrayImage(w, h, ByteArray(w * h) { (if ((it / w / period) % 2 == 0) ink else paper).toByte() })
            val checker = GrayImage(w, h, ByteArray(w * h) { (if ((it % w / period + it / w / period) % 2 == 0) ink else paper).toByte() })
            val diagonal = GrayImage(w, h, ByteArray(w * h) { (if (((it % w) + (it / w)) / period % 2 == 0) ink else paper).toByte() })
            for ((name, img) in listOf("vertical" to vertical, "horizontal" to horizontal, "checker" to checker, "diagonal" to diagonal)) {
                assertEquals(0, det.detectMarkers(img).size, "$name period=$period")
                assertNull(det.detect(img), "$name period=$period")
            }
        }
    }

    @Test fun textLikeLinesGiveNothing() {
        // Rows of short dark dashes of random length, like lines of small print.
        val det = BoardDetector(wideLayout)
        for (seed in 1L..6L) {
            val rng = Lcg(seed)
            val px = ByteArray(w * h) { paper.toByte() }
            var y = 10
            while (y + 8 < h) {
                var x = 10
                while (x < w - 20) {
                    val len = 3 + rng.nextInt(14)
                    for (yy in y until y + 7) for (xx in x until minOf(x + len, w - 1)) px[yy * w + xx] = ink.toByte()
                    x += len + 3 + rng.nextInt(6)
                }
                y += 14
            }
            assertEquals(0, det.detectMarkers(GrayImage(w, h, px)).size, "seed $seed")
        }
    }

    // ---- scale robustness (synthetic only; HYPOTHESIS for real cameras, no device result) ------------------------------

    private val darkestId = MarkerDictionary.codes.indices.minByOrNull { MarkerDictionary.whiteWeight(MarkerDictionary.codes[it]) }!!
    private val CORNER_TOL_PX = 2.5 // pixel-level corners of a rendered quad; generous vs. ~1 px expected
    private val anyIdLayout = BoardLayout(4, 4, 30.0, 40.0) // only lets the detector accept ids 0..15

    /** One marker of dictionary id [id] whose side is about [sidePx] pixels (frontal), centred in a [fw] x [fh] frame. */
    private fun single(sidePx: Double, id: Int, fw: Int, fh: Int, yaw: Double = 0.0, pitch: Double = 0.0, roll: Double = 0.0, noise: Double = 0.0): GrayImage =
        singleView(sidePx, id, fw, fh, yaw, pitch, roll, noise).image

    private fun singleView(sidePx: Double, id: Int, fw: Int, fh: Int, yaw: Double = 0.0, pitch: Double = 0.0, roll: Double = 0.0, noise: Double = 0.0): SyntheticView {
        val one = BoardLayout(1, 1, 30.0, 30.0)
        val fl = 0.8 * fw
        return SyntheticBoard.render(one, fw, fh, fl, SyntheticBoard.rot(yaw, pitch, roll), fl * 30.0 / sidePx, noiseSigma = noise, seed = 5, ids = intArrayOf(id))
    }

    /** Max distance (px) between the detected canonical corners of the single marker and the ground-truth projection of the 30 mm square. */
    private fun maxCornerErrorPx(view: SyntheticView, m: DetectedMarker): Double {
        val truth = listOf(0.0 to 0.0, 30.0 to 0.0, 30.0 to 30.0, 0.0 to 30.0).map { view.project(it.first, it.second) }
        return (0 until 4).maxOf { k -> val dx = m.cornersPx[k][0] + 0.5 - truth[k][0]; val dy = m.cornersPx[k][1] + 0.5 - truth[k][1]; kotlin.math.sqrt(dx * dx + dy * dy) }
    }

    @Test fun darkPayloadMarkerIsReallyMostlyDark() {
        assertTrue(MarkerDictionary.whiteWeight(MarkerDictionary.codes[darkestId]) <= 8)
    }

    @Test fun markersFromTinyToHugeDecodeAtAnyScale() {
        val det = BoardDetector(anyIdLayout)
        for ((fw, fh) in listOf(640 to 480, 1280 to 720)) {
            // 0.6 * fw only fits a 4:3 frame (384 px in 480); at 1280x720 it would be 768 px > the 720 px height, so the largest
            // square that fits (85% of the height) is tested instead and nothing is silently filtered out.
            val sizes = listOf(24.0, 32.0, 48.0, 64.0, 100.0, 160.0, 240.0, 0.4 * fw, minOf(0.6 * fw, 0.85 * fh))
            assertTrue(sizes.all { it < fh }, "every tested marker must fit the frame")
            for (id in listOf(darkestId, 0, 7)) for (side in sizes) {
                val view = singleView(side, id, fw, fh)
                val found = det.detectMarkers(view.image)
                assertEquals(listOf(id), found.map { it.id }, "id=$id side=$side frame=${fw}x$fh")
                assertTrue(maxCornerErrorPx(view, found[0]) < CORNER_TOL_PX, "corners id=$id side=$side frame=${fw}x$fh err=${maxCornerErrorPx(view, found[0])}")
            }
        }
    }

    @Test fun largeDarkMarkersDecodeUnderPerspectiveRollAndNoise() {
        val det = BoardDetector(anyIdLayout)
        for (side in listOf(40.0, 90.0, 180.0, 280.0)) for ((yaw, pitch, roll) in listOf(Triple(25.0, 0.0, 33.0), Triple(0.0, 30.0, 200.0), Triple(-20.0, 20.0, 90.0))) {
            val view = singleView(side, darkestId, 640, 480, yaw, pitch, roll, noise = 6.0)
            val found = det.detectMarkers(view.image)
            assertEquals(listOf(darkestId), found.map { it.id }, "side=$side yaw=$yaw pitch=$pitch roll=$roll")
            assertTrue(maxCornerErrorPx(view, found[0]) < CORNER_TOL_PX, "corners side=$side yaw=$yaw pitch=$pitch roll=$roll err=${maxCornerErrorPx(view, found[0])}")
        }
    }

    @Test fun duplicateDecodeKeepsFewerErrorsThenLargerQuad() {
        val det = BoardDetector(anyIdLayout)
        fun sq(x0: Double, side: Double, errs: Int, id: Int = 3) = DetectedMarker(id, listOf(
            doubleArrayOf(x0, x0), doubleArrayOf(x0 + side, x0), doubleArrayOf(x0 + side, x0 + side), doubleArrayOf(x0, x0 + side)), errs)
        // smaller-scale decode first (inward corners, 1 corrected bit), larger-scale decode later (outline, exact)
        val inner = sq(10.0, 100.0, 1); val outer = sq(8.0, 104.0, 0)
        for (order in listOf(listOf(inner, outer), listOf(outer, inner))) {
            val l = ArrayList<DetectedMarker>(); order.forEach { det.mergeInto(l, it) }
            assertEquals(1, l.size); assertTrue(l[0] === outer, "fewer hamming errors wins regardless of order")
        }
        // equal errors: the larger quad wins
        val a = sq(10.0, 100.0, 0); val b = sq(8.0, 104.0, 0)
        for (order in listOf(listOf(a, b), listOf(b, a))) {
            val l = ArrayList<DetectedMarker>(); order.forEach { det.mergeInto(l, it) }
            assertTrue(l.single() === b, "larger quad wins at equal errors")
        }
        // a different marker (same id far away, or other id) is kept separately
        val l = ArrayList<DetectedMarker>(); det.mergeInto(l, a); det.mergeInto(l, sq(300.0, 100.0, 0)); det.mergeInto(l, sq(10.0, 100.0, 0, id = 4))
        assertEquals(3, l.size)
    }

    @Test fun fullBoardStillGivesEachIdExactlyOnceAtSeveralScales() {
        // Multi-scale candidates must not report one marker twice (a repeated id is dropped as ambiguous).
        for (dist in listOf(180.0, 330.0, 600.0)) {
            val view = SyntheticBoard.render(layout, w, h, f, SyntheticBoard.rot(10.0, 5.0, 20.0), dist)
            val d = BoardDetector(layout).detectMarkers(view.image)
            val ids = d.map { it.id }
            assertEquals(ids.distinct().size, ids.size, "no id twice, dist=$dist: $ids")
            assertTrue(ids.all { it in 0 until 12 }, "dist=$dist: $ids")
            // at 180 mm the board overflows the frame, so only those that are fully visible and decodable are expected
            if (dist >= 330.0) assertEquals((0 until 12).toList(), ids.sorted(), "dist=$dist") else assertTrue(ids.isNotEmpty(), "dist=$dist")
            for (m in d) for (k in 0 until 4) {
                val c = layout.corner(m.id, k)!!
                val t = view.project(c[0], c[1])
                val err = kotlin.math.hypot(m.cornersPx[k][0] + 0.5 - t[0], m.cornersPx[k][1] + 0.5 - t[1])
                assertTrue(err < CORNER_TOL_PX, "dist=$dist marker ${m.id} corner $k off by $err px")
            }
        }
    }

    @Test fun perFrameCostSanityOnHostJvmCatchesOnlyGrossRegressions() {
        // HOST-JVM SANITY CHECK ONLY: the 1500 ms bound is ~25x the measured cost on purpose (shared CI hosts are noisy), so this
        // fails only on a gross regression (e.g. quadratic behaviour). It is not a performance requirement and not a device number.
        // Measured once on the dev host (5 scales, warm JIT): ~22 ms at 640x480, ~58 ms at 1280x720 (single-scale was ~7 / ~15 ms).
        for ((fw, fh) in listOf(640 to 480, 1280 to 720)) {
            val img = SyntheticBoard.render(layout, fw, fh, 0.8 * fw, SyntheticBoard.rot(10.0, 5.0, 20.0), 330.0).image
            val det = BoardDetector(layout)
            repeat(3) { det.detect(img) } // warm-up
            val t0 = kotlin.time.TimeSource.Monotonic.markNow()
            val n = 5
            repeat(n) { det.detect(img) }
            val ms = t0.elapsedNow().inWholeMilliseconds / n
            println("fiducial detect ${fw}x$fh host-JVM: $ms ms/frame")
            assertTrue(ms < 1500, "$ms ms/frame at ${fw}x$fh")
        }
    }
}
