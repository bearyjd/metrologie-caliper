package io.github.bearyjd.metrologie.feature.viewfinder

import java.nio.ByteBuffer
import org.junit.Test
import kotlin.test.assertContentEquals

class LumaCopyTest {
    @Test fun tightPlaneIsCopiedVerbatim() {
        val src = ByteArray(12) { it.toByte() }
        val out = ByteArray(12)
        LumaCopy.copy(ByteBuffer.wrap(src), rowStride = 4, pixelStride = 1, width = 4, height = 3, out = out)
        assertContentEquals(src, out)
    }

    @Test fun rowPaddingIsSkipped() {
        // 3x2 image, rowStride 5 (2 padding bytes per row; the last row may be short)
        val src = byteArrayOf(1, 2, 3, 99, 99, 4, 5, 6)
        val out = ByteArray(6)
        LumaCopy.copy(ByteBuffer.wrap(src), rowStride = 5, pixelStride = 1, width = 3, height = 2, out = out)
        assertContentEquals(byteArrayOf(1, 2, 3, 4, 5, 6), out)
    }

    @Test fun pixelStrideIsHonoured() {
        val src = byteArrayOf(1, 0, 2, 0, 3, 0, 4, 0)
        val out = ByteArray(4)
        LumaCopy.copy(ByteBuffer.wrap(src), rowStride = 4, pixelStride = 2, width = 2, height = 2, out = out)
        assertContentEquals(byteArrayOf(1, 2, 3, 4), out)
    }
}
