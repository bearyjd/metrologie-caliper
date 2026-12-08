package io.github.bearyjd.metrologie.perception.fiducial

import kotlin.test.Test
import kotlin.test.assertEquals

/** Prints a markers-found table over synthetic conditions (not an assertion suite; results are synthetic evidence only). */
class SyntheticSweep {
    private val layout = BoardLayout.PLACEHOLDER
    private val w = 640; private val h = 480; private val f = 0.8 * w

    private fun found(yaw: Double, pitch: Double, dist: Double, noise: Double = 0.0, blur: Boolean = false, gain: Double = 1.0, offset: Double = 0.0, grad: Double = 0.0): Int {
        val v = SyntheticBoard.render(layout, w, h, f, SyntheticBoard.rot(yaw, pitch, 8.0), dist, noiseSigma = noise, seed = 3, blur = blur)
        val src = v.image.pixels
        val px = ByteArray(w * h) { i ->
            val x = (i % w) / w.toDouble()
            val s = (src[i].toInt() and 0xFF)
            ((s * gain + offset) * (1.0 + grad * (x - 0.5))).coerceIn(0.0, 255.0).toInt().toByte()
        }
        return BoardDetector().detectMarkers(GrayImage(w, h, px)).size
    }

    @Test fun sweep() {
        val sb = StringBuilder("SWEEP markers found of 12 (layout PLACEHOLDER 4x3, 30 mm on 40 mm, f=0.8w, 640x480)\n")
        fun row(label: String, vararg cases: Pair<String, Int>) { sb.append("SWEEP $label: " + cases.joinToString(", ") { "${it.first}=${it.second}" } + "\n") }
        row("tilt(yaw) @330mm", *listOf(0.0, 20.0, 40.0, 55.0, 65.0, 75.0).map { "${it.toInt()}deg" to found(it, 0.0, 330.0) }.toTypedArray())
        row("distance mm", *listOf(200.0, 330.0, 500.0, 700.0, 900.0, 1200.0).map { "${it.toInt()}" to found(10.0, 10.0, it) }.toTypedArray())
        row("noise sigma", *listOf(0.0, 5.0, 10.0, 20.0, 30.0).map { "${it.toInt()}" to found(10.0, 10.0, 400.0, noise = it) }.toTypedArray())
        row("blur+noise10", *listOf(false, true).map { "blur=$it" to found(10.0, 10.0, 600.0, noise = 10.0, blur = it) }.toTypedArray())
        row("contrast gain", *listOf(1.0, 0.6, 0.3, 0.15).map { "$it" to found(10.0, 10.0, 400.0, gain = it, offset = 20.0) }.toTypedArray())
        row("light gradient across frame", *listOf(0.0, 0.5, 1.0, 1.5).map { "$it" to found(10.0, 10.0, 400.0, grad = it) }.toTypedArray())
        row("dim (gain .25) + noise 6", *listOf(0.25).map { "$it" to found(10.0, 10.0, 400.0, gain = it, noise = 6.0) }.toTypedArray())
        println(sb)
        // Floors for the regime docs/DETECTOR_SYNTHETIC_SWEEP.md calls working; the failures above it are recorded there, not asserted.
        assertEquals(12, found(40.0, 0.0, 330.0), "40 deg tilt")
        assertEquals(12, found(10.0, 10.0, 500.0), "500 mm")
        assertEquals(12, found(10.0, 10.0, 400.0, noise = 20.0), "noise 20")
        assertEquals(12, found(10.0, 10.0, 400.0, grad = 1.5), "lighting gradient")
        assertEquals(12, found(10.0, 10.0, 400.0, gain = 0.3, offset = 20.0), "low contrast 0.3")
    }
}
