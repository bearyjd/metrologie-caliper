package io.github.bearyjd.metrologie.perception.fiducial

/** 8-bit luma image, row-major, no padding. Held in memory only for the duration of one detection; never stored. */
public class GrayImage(public val width: Int, public val height: Int, public val pixels: ByteArray) {
    init { require(width > 0 && height > 0 && pixels.size >= width * height) { "pixel buffer too small" } }

    public operator fun get(x: Int, y: Int): Int = pixels[y * width + x].toInt() and 0xFF

    /** Bilinear sample at continuous pixel-centre coordinates; clamps at the border. */
    public fun sample(x: Double, y: Double): Double {
        val fx = (x - 0.5).coerceIn(0.0, (width - 1).toDouble())
        val fy = (y - 0.5).coerceIn(0.0, (height - 1).toDouble())
        val x0 = fx.toInt(); val y0 = fy.toInt()
        val x1 = minOf(x0 + 1, width - 1); val y1 = minOf(y0 + 1, height - 1)
        val ax = fx - x0; val ay = fy - y0
        return (this[x0, y0] * (1 - ax) + this[x1, y0] * ax) * (1 - ay) + (this[x0, y1] * (1 - ax) + this[x1, y1] * ax) * ay
    }
}
