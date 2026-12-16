package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.Feature
import io.github.bearyjd.metrologie.core.model.FeatureDecision
import io.github.bearyjd.metrologie.core.model.FeatureGeometry
import io.github.bearyjd.metrologie.core.model.FeatureId
import io.github.bearyjd.metrologie.core.model.FeatureKind
import io.github.bearyjd.metrologie.core.model.FeatureOrigin
import io.github.bearyjd.metrologie.core.model.FrameRef
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.core.model.Vec3
import io.github.bearyjd.metrologie.export.CaseCutout
import io.github.bearyjd.metrologie.export.CaseSketch
import io.github.bearyjd.metrologie.export.CutoutRole

/**
 * How a photo sketch (ADR-0015) is stored in the `features` ledger: features the template does not own, all
 * origin USER_DRAWN, value class ESTIMATED (read from pixels, never measured), frame = the template instance.
 * Decision is PROPOSED: saving the sketch is not a confirmation of its values, and no geometry uncertainty is
 * recorded (none has been measured; the basis text says so). Removal is recorded as a REJECTED revision.
 *
 * - `sketch-corner`: kind FILLET, no geometry; the radius (mm) is in the role text.
 * - `sketch-cutout-N`: kind OTHER, role `cutout:ROLE`, geometry Outline2D = the four corners (mm from the phone centre).
 *
 * Saving again writes new revisions under the same ids; a cut-out that is no longer in the sketch gets a REJECTED
 * revision, kept as history and never deleted.
 */
internal object SketchFeatures {
    const val CORNER_ID = "sketch-corner"
    const val CUTOUT_PREFIX = "sketch-cutout-"
    private const val CORNER_ROLE_PREFIX = "corner-radius-mm:"
    private const val CUTOUT_ROLE_PREFIX = "cutout:"
    private const val BASIS = "photo sketch; ESTIMATED from pixels, not measured; no uncertainty estimated; not confirmed by the user"
    private val NORMAL = Vec3(0.0, 0.0, 1.0)

    /** The feature revisions that make [sketch] the current sketch, given the [existing] features. */
    fun revisions(sketch: CaseSketch, existing: List<Feature>, frame: FrameRef): List<Feature> {
        val latest = latestById(existing)
        fun next(id: String): Int = (latest[id]?.revision ?: 0) + 1
        val out = mutableListOf<Feature>()
        out += run {
            Feature(
                id = FeatureId(CORNER_ID), revision = next(CORNER_ID), kind = FeatureKind.FILLET,
                templateRole = CORNER_ROLE_PREFIX + sketch.cornerRadiusMm, origin = FeatureOrigin.USER_DRAWN,
                decision = FeatureDecision.PROPOSED, frame = frame, valueClass = ValueClass.ESTIMATED, basis = BASIS,
            )
        }
        sketch.cutouts.forEachIndexed { i, c ->
            val id = CUTOUT_PREFIX + (i + 1)
            out += cutoutFeature(id, next(id), c, frame)
        }
        latest.values.filter { it.id.v.startsWith(CUTOUT_PREFIX) && it.decision != FeatureDecision.REJECTED }
            .filter { it.id.v.removePrefix(CUTOUT_PREFIX).toIntOrNull().let { n -> n == null || n > sketch.cutouts.size } }
            .forEach { out += it.copy(revision = it.revision + 1, decision = FeatureDecision.REJECTED) }
        return out
    }

    private fun cutoutFeature(id: String, rev: Int, c: CaseCutout, frame: FrameRef) = Feature(
        id = FeatureId(id), revision = rev, kind = FeatureKind.OTHER, templateRole = CUTOUT_ROLE_PREFIX + c.role.name,
        origin = FeatureOrigin.USER_DRAWN, decision = FeatureDecision.PROPOSED, frame = frame,
        geometry = FeatureGeometry.Outline2D(
            listOf(Vec3(c.x0, c.y0, 0.0), Vec3(c.x1, c.y0, 0.0), Vec3(c.x1, c.y1, 0.0), Vec3(c.x0, c.y1, 0.0)), NORMAL,
        ),
        valueClass = ValueClass.ESTIMATED, basis = BASIS,
    )

    /** The current sketch, or null when none was saved. Unreadable records are skipped, not guessed. */
    fun current(features: List<Feature>): CaseSketch? {
        val latest = latestById(features)
        val radius = latest[CORNER_ID]?.takeIf { it.decision != FeatureDecision.REJECTED }
            ?.templateRole?.removePrefix(CORNER_ROLE_PREFIX)?.toDoubleOrNull() ?: return null
        val cuts = latest.values
            .filter { it.id.v.startsWith(CUTOUT_PREFIX) && it.decision != FeatureDecision.REJECTED }
            .sortedBy { it.id.v.removePrefix(CUTOUT_PREFIX).toIntOrNull() ?: Int.MAX_VALUE }
            .mapNotNull { f ->
                val role = f.templateRole?.removePrefix(CUTOUT_ROLE_PREFIX)?.let { n -> CutoutRole.entries.firstOrNull { it.name == n } } ?: return@mapNotNull null
                val pts = (f.geometry as? FeatureGeometry.Outline2D)?.pointsMm?.takeIf { it.size == 4 } ?: return@mapNotNull null
                CaseCutout(role, pts[0].x, pts[0].y, pts[2].x, pts[2].y)
            }
        return CaseSketch(radius, cuts)
    }

    private fun latestById(fs: List<Feature>): Map<String, Feature> =
        fs.groupBy { it.id.v }.mapValues { (_, v) -> v.maxBy { it.revision } }
}
