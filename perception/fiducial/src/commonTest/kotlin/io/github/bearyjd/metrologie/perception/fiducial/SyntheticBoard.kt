package io.github.bearyjd.metrologie.perception.fiducial

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/** Deterministic test RNG (no java.util.Random in common code). */
class Lcg(seed: Long) {
    private var s = seed
    fun nextInt(bound: Int): Int { s = s * 6364136223846793005L + 1442695040888963407L; return ((s ushr 33) % bound).toInt() }
    fun nextDouble(): Double = nextInt(1_000_000) / 1_000_000.0
    fun gauss(): Double { // Box-Muller
        val u = maxOf(nextDouble(), 1e-9); val v = nextDouble()
        return sqrt(-2 * kotlin.math.ln(u)) * cos(2 * PI * v)
    }
}

/** Ground truth for a synthetic view: camera-from-board rotation (row-major) and translation in mm. */
class SyntheticView(val image: GrayImage, val r: DoubleArray, val tMm: DoubleArray, val f: Double) {
    /** Ground-truth continuous pixel position (pixel centre of index p is p + 0.5) of a board point (x, y) in mm. */
    fun project(xMm: Double, yMm: Double): DoubleArray {
        val x = r[0] * xMm + r[1] * yMm + tMm[0]; val y = r[3] * xMm + r[4] * yMm + tMm[1]; val z = r[6] * xMm + r[7] * yMm + tMm[2]
        return doubleArrayOf(f * x / z + image.width / 2.0, f * y / z + image.height / 2.0)
    }
}

/**
 * Renders a printed board with a pinhole camera of focal length [f] px (principal point at the image centre) by inverse
 * mapping with 3x3 supersampling. Test-only; the images are generated in code and never stored.
 */
object SyntheticBoard {
    fun rot(yawDeg: Double, pitchDeg: Double, rollDeg: Double): DoubleArray {
        val y = yawDeg * PI / 180; val p = pitchDeg * PI / 180; val r = rollDeg * PI / 180
        val rz = doubleArrayOf(cos(r), -sin(r), 0.0, sin(r), cos(r), 0.0, 0.0, 0.0, 1.0)  // in-plane roll about the viewing axis
        val ry = doubleArrayOf(cos(y), 0.0, sin(y), 0.0, 1.0, 0.0, -sin(y), 0.0, cos(y))
        val rx = doubleArrayOf(1.0, 0.0, 0.0, 0.0, cos(p), -sin(p), 0.0, sin(p), cos(p))
        return Homography.mul(rz, Homography.mul(ry, rx))
    }

    fun render(
        layout: BoardLayout, w: Int, h: Int, f: Double, rot: DoubleArray, distMm: Double,
        noiseSigma: Double = 0.0, seed: Long = 1, blur: Boolean = false, ids: IntArray? = null,
        part: ((Double, Double) -> Boolean)? = null,
    ): SyntheticView {
        val cxB = ((layout.cols - 1) * layout.pitchMm + layout.markerMm) / 2
        val cyB = ((layout.rows - 1) * layout.pitchMm + layout.markerMm) / 2
        // camera-frame position of the board centre is (0, 0, dist)
        val t = doubleArrayOf(
            -(rot[0] * cxB + rot[1] * cyB), -(rot[3] * cxB + rot[4] * cyB), distMm - (rot[6] * cxB + rot[7] * cyB),
        )
        // board (X,Y,1) -> pixel: K [r1 r2 t] with r1, r2 the first two columns of the row-major rot
        val c1 = doubleArrayOf(rot[0], rot[3], rot[6]); val c2 = doubleArrayOf(rot[1], rot[4], rot[7])
        val hh = doubleArrayOf(
            f * c1[0] + w / 2.0 * c1[2], f * c2[0] + w / 2.0 * c2[2], f * t[0] + w / 2.0 * t[2],
            f * c1[1] + h / 2.0 * c1[2], f * c2[1] + h / 2.0 * c2[2], f * t[1] + h / 2.0 * t[2],
            c1[2], c2[2], t[2],
        )
        val inv = invert(hh)
        val rng = Lcg(seed)
        val px = DoubleArray(w * h)
        val ss = 3
        for (y in 0 until h) for (x in 0 until w) {
            var acc = 0.0
            for (sy in 0 until ss) for (sx in 0 until ss) {
                val u = x + (sx + 0.5) / ss; val v = y + (sy + 0.5) / ss
                val wz = inv[6] * u + inv[7] * v + inv[8]
                val bx = (inv[0] * u + inv[1] * v + inv[2]) / wz; val by = (inv[3] * u + inv[4] * v + inv[5]) / wz
                acc += if (part != null && part(bx, by)) 55.0 else shade(layout, ids, bx, by)
            }
            px[y * w + x] = acc / (ss * ss)
        }
        var src = px
        if (blur) {
            src = DoubleArray(w * h)
            for (y in 0 until h) for (x in 0 until w) {
                var a = 0.0; var n = 0
                for (dy in -1..1) for (dx in -1..1) { val xx = x + dx; val yy = y + dy; if (xx in 0 until w && yy in 0 until h) { a += px[yy * w + xx]; n++ } }
                src[y * w + x] = a / n
            }
        }
        val bytes = ByteArray(w * h) { (src[it] + (if (noiseSigma > 0) rng.gauss() * noiseSigma else 0.0)).coerceIn(0.0, 255.0).toInt().toByte() }
        return SyntheticView(GrayImage(w, h, bytes), rot, t, f)
    }

    private fun shade(layout: BoardLayout, ids: IntArray?, bx: Double, by: Double): Double {
        val margin = 12.0
        val bw = (layout.cols - 1) * layout.pitchMm + layout.markerMm
        val bh = (layout.rows - 1) * layout.pitchMm + layout.markerMm
        if (bx < -margin || by < -margin || bx > bw + margin || by > bh + margin) return 110.0 // table
        val col = floor(bx / layout.pitchMm).toInt().coerceIn(0, layout.cols - 1)
        val row = floor(by / layout.pitchMm).toInt().coerceIn(0, layout.rows - 1)
        val lx = bx - col * layout.pitchMm; val ly = by - row * layout.pitchMm
        if (lx < 0 || ly < 0 || lx >= layout.markerMm || ly >= layout.markerMm) return 232.0 // paper
        if ((row * layout.cols + col) !in layout.printedIds()) return 232.0
        val cell = layout.markerMm / 7
        val j = (lx / cell).toInt().coerceIn(0, 6); val i = (ly / cell).toInt().coerceIn(0, 6)
        if (i == 0 || j == 0 || i == 6 || j == 6) return 25.0
        val code = MarkerDictionary.codes[ids?.get(row * layout.cols + col) ?: (row * layout.cols + col)]
        return if (MarkerDictionary.bit(code, i - 1, j - 1) == 1) 232.0 else 25.0
    }

    private fun invert(m: DoubleArray): DoubleArray {
        val a = m[0]; val b = m[1]; val c = m[2]; val d = m[3]; val e = m[4]; val f = m[5]; val g = m[6]; val h = m[7]; val i = m[8]
        val det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g)
        return doubleArrayOf(
            (e * i - f * h) / det, (c * h - b * i) / det, (b * f - c * e) / det,
            (f * g - d * i) / det, (a * i - c * g) / det, (c * d - a * f) / det,
            (d * h - e * g) / det, (b * g - a * h) / det, (a * e - b * d) / det,
        )
    }
}
