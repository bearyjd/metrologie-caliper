package io.github.bearyjd.metrologie.project

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal fun syntheticJpeg(): ByteArray {
    fun seg(marker: Int, body: ByteArray): ByteArray {
        val len = body.size + 2
        return byteArrayOf(0xFF.toByte(), marker.toByte(), (len shr 8).toByte(), len.toByte()) + body
    }
    val exif = seg(0xE1, "Exif\u0000\u0000GPS-LATLON-SECRET".encodeToByteArray())
    val xmp = seg(0xE1, "http://ns.adobe.com/xap/1.0/\u0000<x/>".encodeToByteArray())
    val icc = seg(0xE2, "ICC_PROFILE\u0000\u0001\u0001abc".encodeToByteArray())
    val com = seg(0xFE, "secret comment".encodeToByteArray())
    val jfif = seg(0xE0, "JFIF\u0000\u0001\u0001".encodeToByteArray())
    val dqt = seg(0xDB, ByteArray(65) { 3 })
    val sos = seg(0xDA, byteArrayOf(1, 1, 0, 0, 63, 0))
    val scan = byteArrayOf(0x12, 0xFF.toByte(), 0x00, 0x34, 0xFF.toByte(), 0xD0.toByte(), 0x56)
    val trailer = byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + seg(0xE1, "Exif\u0000\u0000second image".encodeToByteArray()) + byteArrayOf(0xFF.toByte(), 0xD9.toByte())
    return byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + jfif + exif + xmp + icc + com + dqt + sos + scan + byteArrayOf(0xFF.toByte(), 0xD9.toByte()) + trailer
}

class JpegStripperTest {
    @Test fun dropsExifXmpCommentsAndTrailingImagesButKeepsPixelsAndIcc() {
        val src = syntheticJpeg()
        val out = JpegStripper.strip(src)!!
        val text = out.decodeToString()
        assertTrue(!text.contains("GPS-LATLON-SECRET") && !text.contains("adobe") && !text.contains("secret comment") && !text.contains("second image"))
        assertTrue(text.contains("ICC_PROFILE") && text.contains("JFIF"))
        assertTrue(out.size < src.size)
        // scan data (with stuffing and RST) is copied byte for byte
        val scan = byteArrayOf(0x12, 0xFF.toByte(), 0x00, 0x34, 0xFF.toByte(), 0xD0.toByte(), 0x56)
        val idx = (0..out.size - scan.size).first { i -> scan.indices.all { out[i + it] == scan[it] } }
        assertContentEquals(scan, out.copyOfRange(idx, idx + scan.size))
        assertEquals(0xD9.toByte(), out.last())
        assertContentEquals(out, JpegStripper.strip(out))   // idempotent
    }

    @Test fun rejectsNonJpeg() {
        assertNull(JpegStripper.strip(byteArrayOf(1, 2, 3, 4, 5)))
        assertNull(JpegStripper.strip(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte(), 0x7F, 0x7F)))
    }
}
