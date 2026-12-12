package io.github.bearyjd.metrologie.feature.projects

import io.github.bearyjd.metrologie.perception.shape.RoughSizes
import io.github.bearyjd.metrologie.session.VisualPrior
import kotlin.math.abs
import kotlin.math.max

/**
 * Maps rough photo sizes (top view of the part on the stage board) to template parameters. Only dimensions the top view can
 * show are proposed; thickness, depth and anything ambiguous stay at the template default. The uncertainty is deliberately wide
 * (HYPOTHESIS policy): the part's height is unknown, so its top face looks larger than its footprint (parallax), and the print
 * scale is nominal. These are ESTIMATED priors, never measurements.
 */
internal object PhotoPriors {
    /**
     * From above, anything with height looks larger than its footprint, never smaller (scale about d / (d - h) at camera distance d), and the
     * height is unknown. So the mean is pulled down a little and the sigma is wide: a part up to a few tens of mm tall still reads as plausible,
     * while a gross error (twice the size) is still caught. HYPOTHESIS policy, to be tuned by the photo experiment.
     */
    private fun prior(mm: Double): VisualPrior { val m = mm * 0.95; return VisualPrior(m, max(3.0, 0.20 * m)) }

    /** [templateId] is the family id the picker uses (`plate_rect_holes`, `block`, ...); [nx] x [ny] is the chosen plate grid. */
    fun forTemplate(templateId: String, s: RoughSizes, nx: Int = 2, ny: Int = 2): Map<String, VisualPrior> {
        val holes = s.holeDiametersMm
        // Equal-diameter holes only: a mixed set would make one prior wrong for some holes.
        val hole = holes.takeIf { it.isNotEmpty() }?.sorted()?.let { it[it.size / 2] }?.takeIf { m -> holes.all { abs(it - m) <= 0.25 * m } }
        return when (templateId) {
            "plate_rect_holes" -> buildMap {
                put("L", prior(s.lengthMm)); put("W", prior(s.widthMm))
                if (hole != null) {
                    val hp = VisualPrior(hole, max(1.0, 0.2 * hole))
                    // Plan items target the per-hole names; the shared "d" is what the equal-diameter assumption ties them to. Give all of them the prior.
                    if (nx * ny > 1) put("d", hp)
                    for (i in 0 until nx) for (j in 0 until ny) put("d_${i}_$j", hp)
                }
            }
            "block" -> mapOf("L" to prior(s.lengthMm), "W" to prior(s.widthMm))
            "slot_plate" -> mapOf("L" to prior(s.lengthMm), "W" to prior(s.widthMm))
            "cylinder", "cylinder_hollow", "cylinder_hollow_blind" -> {
                // Only an end-on (round) view gives a diameter; a long shape is a side view whose width is a diameter but whose length is not known to be H.
                if (s.lengthMm > 1.2 * s.widthMm) emptyMap()
                else if (templateId != "cylinder" && hole == null) emptyMap() // a hollow part whose bore was not seen: a diameter alone would contradict the default bore
                else buildMap {
                    put("D", prior((s.lengthMm + s.widthMm) / 2))
                    if (templateId != "cylinder" && hole != null) put("Di", VisualPrior(hole, max(1.0, 0.2 * hole)))
                }
            }
            else -> emptyMap()
        }
    }
}
