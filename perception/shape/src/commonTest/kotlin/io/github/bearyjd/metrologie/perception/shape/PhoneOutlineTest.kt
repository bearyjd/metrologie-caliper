package io.github.bearyjd.metrologie.perception.shape

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Synthetic pictures only: they show the fit is self-consistent, not that real phone photos work (unmeasured). */
class PhoneOutlineTest {
    private val w = 480
    private val h = 360

    /** A rounded rectangle of [len] x [wid] pixels and corner radius [r], centred at (cx, cy), rotated by [deg]. */
    private fun rounded(len: Double, wid: Double, r: Double, cx: Double, cy: Double, deg: Double, phone: Int = 40, bg: Int = 210, noise: Int = 0): ByteArray {
        val t = deg * PI / 180; val c = cos(t); val s = sin(t)
        var seed = 12345L
        return ByteArray(w * h) { i ->
            val dx = i % w - cx; val dy = i / w - cy
            val u = abs(dx * c + dy * s); val v = abs(-dx * s + dy * c)
            val hu = len / 2; val hv = wid / 2
            val inside = if (u > hu || v > hv) false else if (u <= hu - r || v <= hv - r) true else { val qx = u - (hu - r); val qy = v - (hv - r); qx * qx + qy * qy <= r * r }
            seed = (seed * 6364136223846793005L + 1442695040888963407L)
            val n = if (noise == 0) 0 else (((seed ushr 33) % (2 * noise + 1)).toInt() - noise)
            ((if (inside) phone else bg) + n).coerceIn(0, 255).toByte()
        }
    }

    @Test fun recoversSizeAndRadiusOfAnAxisAlignedPhone() {
        val f = assertNotNull(PhoneOutline.fit(rounded(300.0, 150.0, 30.0, 240.0, 180.0, 0.0), w, h))
        assertTrue(abs(f.longPx - 300) <= 2 && abs(f.shortPx - 150) <= 2, "$f")
        assertTrue(abs(f.cornerRadiusPx - 30) <= 3, "r=${f.cornerRadiusPx}")
        assertTrue(f.radiusEstimatesAgree)
    }

    @Test fun rotatedPhoneKeepsLongSideAndRadius() {
        for (deg in listOf(12.0, 35.0, 80.0, 123.0)) {
            val f = assertNotNull(PhoneOutline.fit(rounded(300.0, 150.0, 24.0, 230.0, 175.0, deg, noise = 6), w, h), "deg=$deg")
            assertTrue(abs(f.longPx - 300) <= 4 && abs(f.shortPx - 150) <= 4, "deg=$deg $f")
            assertTrue(abs(f.cornerRadiusPx - 24) <= 4, "deg=$deg r=${f.cornerRadiusPx} area=${f.radiusFromAreaPx} gap=${f.radiusFromGapPx}")
        }
    }

    @Test fun squareCornersGiveNearZeroRadius() {
        val f = assertNotNull(PhoneOutline.fit(rounded(280.0, 140.0, 0.5, 240.0, 180.0, 0.0), w, h))
        assertTrue(f.cornerRadiusPx <= 3, "r=${f.cornerRadiusPx}")
    }

    @Test fun lightPhoneOnDarkBackgroundWorksToo() {
        assertNotNull(PhoneOutline.fit(rounded(300.0, 150.0, 30.0, 240.0, 180.0, 0.0, phone = 200, bg = 30), w, h))
    }

    @Test fun flatOrFillingPicturesGiveNull() {
        assertNull(PhoneOutline.fit(ByteArray(w * h) { 128.toByte() }, w, h))
        assertNull(PhoneOutline.fit(rounded(2000.0, 1500.0, 30.0, 240.0, 180.0, 0.0), w, h))
    }

    @Test fun phoneCutOffByTheBorderIsFlagged() {
        val f = PhoneOutline.fit(rounded(300.0, 150.0, 30.0, 60.0, 180.0, 0.0), w, h)
        if (f != null) assertTrue(f.touchesBorder)
    }
}
