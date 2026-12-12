package io.github.bearyjd.metrologie.perception.fiducial

import kotlin.math.sqrt

/** A top-down view of the blank stage: [image] pixel (u, v) is board point (x0 + u / pxPerMm, y0 + v / pxPerMm) mm. */
public class RectifiedStage(
    public val image: GrayImage,
    public val pxPerMm: Double,
    /** Marker corner RMS under the plane fit, px of the SOURCE image: a consistency indicator, not an accuracy. */
    public val residualPx: Double,
    public val markersUsed: Int,
)

/**
 * Warps the stage of a ring board into a fixed-scale top-down image using only the plane homography fitted to the detected
 * marker corners (no camera model). The scale is the NOMINAL layout scale: it is only as good as the print (PLACEHOLDER until the
 * printed size is verified) and anything with height above the paper appears larger (parallax), so sizes read from this image
 * are ESTIMATED priors, never MEASURED (ADR-0013, DATA_MODEL I-4).
 */
public object StageRectifier {
    public fun rectify(layout: BoardLayout, image: GrayImage, markers: List<DetectedMarker>, pxPerMm: Double = 3.0): RectifiedStage? {
        val stage = layout.stageMm() ?: return null
        if (markers.size < 4 || pxPerMm <= 0) return null
        val sx = ArrayList<Double>(); val sy = ArrayList<Double>(); val dx = ArrayList<Double>(); val dy = ArrayList<Double>()
        for (m in markers) for (k in 0 until 4) {
            val c = layout.corner(m.id, k) ?: return null
            sx.add(c[0]); sy.add(c[1]); dx.add(m.cornersPx[k][0] + 0.5); dy.add(m.cornersPx[k][1] + 0.5)
        }
        val h = Homography.fit(sx.toDoubleArray(), sy.toDoubleArray(), dx.toDoubleArray(), dy.toDoubleArray()) ?: return null
        var sse = 0.0
        for (i in sx.indices) { val p = Homography.apply(h, sx[i], sy[i]); sse += (p[0] - dx[i]) * (p[0] - dx[i]) + (p[1] - dy[i]) * (p[1] - dy[i]) }
        val residual = sqrt(sse / sx.size)
        val w = ((stage[2] - stage[0]) * pxPerMm).toInt(); val hh = ((stage[3] - stage[1]) * pxPerMm).toInt()
        if (w < 8 || hh < 8) return null
        val out = ByteArray(w * hh)
        for (v in 0 until hh) for (u in 0 until w) {
            val p = Homography.apply(h, stage[0] + (u + 0.5) / pxPerMm, stage[1] + (v + 0.5) / pxPerMm)
            out[v * w + u] = (if (p[0].isFinite() && p[1].isFinite()) image.sample(p[0], p[1]) else 128.0).toInt().coerceIn(0, 255).toByte()
        }
        return RectifiedStage(GrayImage(w, hh, out), pxPerMm, residual, markers.size)
    }
}
