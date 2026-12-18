package io.github.bearyjd.metrologie.perception.shape

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Synthetic pictures only. */
class PhoneFrameTest {
    private val w = 560
    private val h = 420

    /** Phone of [lenMm] x [widMm] at [scale] px/mm, rotated by [deg]; a darker 20x10 mm "camera" box at (+30, -10) mm from the centre in the phone frame. */
    private fun photo(lenMm: Double, widMm: Double, scale: Double, deg: Double, scaleY: Double = scale): ByteArray {
        val t = deg * PI / 180; val c = cos(t); val s = sin(t)
        return ByteArray(w * h) { i ->
            val dx = i % w - w / 2.0; val dy = i / w - h / 2.0
            val u = (dx * c + dy * s); val v = (-dx * s + dy * c)
            val inside = abs(u) <= lenMm * scale / 2 && abs(v) <= widMm * scaleY / 2
            val cam = abs(u - 30 * scale) <= 10 * scale && abs(v - (-10) * scaleY) <= 5 * scaleY
            (if (inside) (if (cam) 10 else 70) else 220).toByte()
        }
    }

    @Test fun uprightFrameGivesScaleAndMillimetrePositions() {
        for (deg in listOf(0.0, 25.0, 70.0)) {
            val g = photo(150.0, 70.0, 2.0, deg)
            val fit = assertNotNull(PhoneOutline.fit(g, w, h), "deg=$deg")
            val f = assertNotNull(PhoneFrame.build(g, w, h, fit, 150.0, 70.0), "deg=$deg")
            assertTrue(abs(f.pxPerMm - 2.0) < 0.05, "deg=$deg px/mm=${f.pxPerMm}")
            assertTrue(f.skewPercent < 1.0)
            // The dark camera box should sit near (+30, -10) mm or its 180-degree mirror, whichever way the long axis was taken.
            var sx = 0.0; var sy = 0.0; var n = 0
            for (y in 0 until f.height) for (x in 0 until f.width) if ((f.gray[y * f.width + x].toInt() and 0xFF) < 40) { sx += x; sy += y; n++ }
            assertTrue(n > 0, "deg=$deg: camera box not found")
            val mx = f.xMm(sx / n); val my = f.yMm(sy / n)
            val ok = (abs(mx - 30) < 2 && abs(my + 10) < 2) || (abs(mx + 30) < 2 && abs(my - 10) < 2)
            assertTrue(ok, "deg=$deg camera at ($mx, $my) mm")
        }
    }

    @Test fun squashedPhotoIsRefusedAndBadReadingsToo() {
        val g = photo(150.0, 70.0, 2.5, 10.0, scaleY = 2.5 * 0.9)
        val fit = assertNotNull(PhoneOutline.fit(g, w, h))
        assertNull(PhoneFrame.build(g, w, h, fit, 150.0, 70.0))
        val good = photo(150.0, 70.0, 2.5, 10.0)
        val fit2 = assertNotNull(PhoneOutline.fit(good, w, h))
        assertNull(PhoneFrame.build(good, w, h, fit2, 0.0, 70.0))
        assertNull(PhoneFrame.build(good, w, h, fit2, 150.0, Double.NaN))
        // Readings swapped (width typed as length) still work: the scale pairs long with long.
        assertNotNull(PhoneFrame.build(good, w, h, fit2, 70.0, 150.0))
    }

    @Test fun sloppyRectangleSnapsOntoTheEdges() {
        val gw = 200; val gh = 150
        val g = ByteArray(gw * gh) { i -> val x = i % gw; val y = i / gw; (if (x in 60..140 && y in 40..100) 30 else 200).toByte() }
        val r = EdgeSnap.snap(g, gw, gh, EdgeSnap.Rect(63.0, 37.0, 137.0, 103.0))
        assertTrue(abs(r.x0 - 60) <= 1 && abs(r.x1 - 140) <= 1 && abs(r.y0 - 40) <= 1 && abs(r.y1 - 100) <= 1, "$r")
    }

    @Test fun sideWithNoEdgeStaysPut() {
        val gw = 200; val gh = 150
        val g = ByteArray(gw * gh) { 128.toByte() }
        val r = EdgeSnap.snap(g, gw, gh, EdgeSnap.Rect(50.0, 40.0, 120.0, 90.0))
        assertTrue(r == EdgeSnap.Rect(50.0, 40.0, 120.0, 90.0), "$r")
    }

    private fun cornersOf(len: Double, wid: Double, scale: Double, deg: Double, jitter: Double = 0.0): List<Pair<Double, Double>> {
        val tt = deg * PI / 180; val c = cos(tt); val s = sin(tt)
        return listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1).mapIndexed { i, (a, b) ->
            val u = a * len * scale / 2; val v = b * wid * scale / 2
            (w / 2.0 + u * c - v * s + (if (i % 2 == 0) jitter else -jitter)) to (h / 2.0 + u * s + v * c)
        }
    }

    @Test fun cornerTapsStraightenInAnyStartAndDirection() {
        val g = photo(150.0, 70.0, 2.0, 25.0)
        val base = cornersOf(150.0, 70.0, 2.0, 25.0, jitter = 1.0)
        for (variant in listOf(base, base.reversed(), base.drop(2) + base.take(2), base.drop(1) + base.take(1))) {
            val f = assertNotNull(PhoneFrame.fromCorners(g, w, h, variant, 150.0, 70.0))
            var sx = 0.0; var sy = 0.0; var n = 0
            for (y in 0 until f.height) for (x in 0 until f.width) if ((f.gray[y * f.width + x].toInt() and 0xFF) < 40) { sx += x; sy += y; n++ }
            assertTrue(n > 0)
            val mx = f.xMm(sx / n); val my = f.yMm(sy / n)
            // The picture may come out turned 180 degrees (which long edge was tapped first); never mirrored.
            assertTrue((abs(mx - 30) < 2 && abs(my + 10) < 2) || (abs(mx + 30) < 2 && abs(my - 10) < 2), "camera at ($mx, $my) mm for $variant")
        }
    }

    /**
     * Pins the fact ADR-0018 decision 4 rests on: the four-corner path has no tilt check. Any convex quadrilateral maps onto a
     * rectangle of whatever length and width are passed in, so after straightening no reading is left to be compared with the taps.
     * A tilt check therefore has to look at the raw taps (F2); this test shows today's path does not have one.
     */
    @Test fun cornerTapsAcceptAnyConvexQuadAndAnyReadingsWithNoTiltCheck() {
        val g = photo(150.0, 70.0, 2.0, 0.0)
        // A strong keystone: the far edge is 60 % of the near edge. No photo from straight above gives this for a rectangle.
        val keystone = listOf(190.0 to 140.0, 370.0 to 140.0, 430.0 to 280.0, 130.0 to 280.0)
        for ((len, wid) in listOf(150.0 to 70.0, 150.0 to 140.0, 90.0 to 80.0, 300.0 to 20.0)) {
            val f = assertNotNull(PhoneFrame.fromCorners(g, w, h, keystone, len, wid), "$len x $wid")
            assertTrue(f.skewPercent == 0.0, "skew is a constant on this path, not a check: ${f.skewPercent}")
            assertTrue(f.lengthMm == len && f.widthMm == wid && f.pxPerMm == 4.0, "the frame's size and scale are the inputs, nothing is derived from the taps")
        }
    }

    @Test fun badCornerTapsAreRefused() {
        val g = photo(150.0, 70.0, 2.0, 0.0)
        val c = cornersOf(150.0, 70.0, 2.0, 0.0)
        assertNull(PhoneFrame.fromCorners(g, w, h, listOf(c[0], c[2], c[1], c[3]), 150.0, 70.0)) // bow-tie order
        assertNull(PhoneFrame.fromCorners(g, w, h, c.take(3), 150.0, 70.0))
        assertNull(PhoneFrame.fromCorners(g, w, h, c, 0.0, 70.0))
    }
}
