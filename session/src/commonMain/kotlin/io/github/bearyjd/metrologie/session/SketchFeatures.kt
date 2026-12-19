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
import io.github.bearyjd.metrologie.export.BumpoutKind
import io.github.bearyjd.metrologie.export.CaseBumpout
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
 * - `sketch-bumpout-N` (ADR-0017): kind OTHER, role `bumpout:KIND:protrusion-mm:VALUE`, geometry Outline2D = the footprint corners. The
 *   protrusion is a number the user TYPED from a caliper reading: it is ESTIMATED with a PLACEHOLDER uncertainty and is not a Measurement.
 *   `:mm-checked` is added at the end when the user confirmed that a number above 20 mm is in millimetres (`CaseBumpout.unitChecked`,
 *   step F6); nothing is added otherwise, so other records are the same text as before. An app from before F6 reads the number,
 *   ignores the addition and refuses the number at export (its limit was 20 mm).
 *   A project that holds one needs a reader that knows bump-outs ([BUMPOUT_MIN_READER]); see PROJECT_FORMAT 5.
 *
 * Saving again writes new revisions under the same ids; a cut-out that is no longer in the sketch gets a REJECTED
 * revision, kept as history and never deleted.
 */
internal object SketchFeatures {
    const val CORNER_ID = "sketch-corner"
    const val CUTOUT_PREFIX = "sketch-cutout-"
    const val BUMPOUT_PREFIX = "sketch-bumpout-"
    /** The format version that first stores bump-outs (PROJECT_FORMAT 5.1: additive field, MINOR bump); older readers must not open such a project. */
    const val BUMPOUT_MIN_READER = "1.1"
    private const val BUMPOUT_ROLE_PREFIX = "bumpout:"
    private const val BUMPOUT_CHECKED = "mm-checked"
    private const val BUMPOUT_BASIS = "photo sketch; footprint ESTIMATED from pixels, not measured; protrusion typed by the user from a caliper reading, not captured as a reading, PLACEHOLDER uncertainty; not confirmed by the user"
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
        sketch.bumpouts.forEachIndexed { i, b ->
            val id = BUMPOUT_PREFIX + (i + 1)
            out += bumpoutFeature(id, next(id), b, frame)
        }
        latest.values.filter { it.id.v.startsWith(CUTOUT_PREFIX) && it.decision != FeatureDecision.REJECTED }
            .filter { it.id.v.removePrefix(CUTOUT_PREFIX).toIntOrNull().let { n -> n == null || n > sketch.cutouts.size } }
            .forEach { out += it.copy(revision = it.revision + 1, decision = FeatureDecision.REJECTED) }
        latest.values.filter { it.id.v.startsWith(BUMPOUT_PREFIX) && it.decision != FeatureDecision.REJECTED }
            .filter { it.id.v.removePrefix(BUMPOUT_PREFIX).toIntOrNull().let { n -> n == null || n > sketch.bumpouts.size } }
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

    private fun bumpoutFeature(id: String, rev: Int, b: CaseBumpout, frame: FrameRef) = Feature(
        id = FeatureId(id), revision = rev, kind = FeatureKind.OTHER, templateRole = "$BUMPOUT_ROLE_PREFIX${b.kind.name}:protrusion-mm:${b.protrusionMm}" + (if (b.unitChecked) ":$BUMPOUT_CHECKED" else ""),
        origin = FeatureOrigin.USER_DRAWN, decision = FeatureDecision.PROPOSED, frame = frame,
        geometry = FeatureGeometry.Outline2D(
            listOf(Vec3(b.x0, b.y0, 0.0), Vec3(b.x1, b.y0, 0.0), Vec3(b.x1, b.y1, 0.0), Vec3(b.x0, b.y1, 0.0)), NORMAL,
        ),
        valueClass = ValueClass.ESTIMATED, basis = BUMPOUT_BASIS,
    )

    /** The current sketch, or null when none was saved. Unreadable cut-out records are skipped, not guessed; an unreadable bump-out comes back with no number so the export refuses it. */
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
        val bumps = latest.values
            .filter { it.id.v.startsWith(BUMPOUT_PREFIX) && it.decision != FeatureDecision.REJECTED }
            .sortedBy { it.id.v.removePrefix(BUMPOUT_PREFIX).toIntOrNull() ?: Int.MAX_VALUE }
            .map { f ->
                // A record that cannot be read is NOT dropped: the case would then be exported plain, without the pocket the plug needs
                // (ADR-0017). It comes back as a bump-out with no number, which CaseSketch.problems() refuses.
                val parts = f.templateRole?.removePrefix(BUMPOUT_ROLE_PREFIX)?.split(':')
                val kind = BumpoutKind.entries.firstOrNull { it.name == parts?.getOrNull(0) }
                val prot = parts?.getOrNull(2)?.toDoubleOrNull()?.takeIf { parts.getOrNull(1) == "protrusion-mm" }
                val pts = (f.geometry as? FeatureGeometry.Outline2D)?.pointsMm?.takeIf { it.size == 4 }
                if (kind == null || prot == null || pts == null) CaseBumpout(kind ?: BumpoutKind.EDGE, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN)
                else CaseBumpout(kind, pts[0].x, pts[0].y, pts[2].x, pts[2].y, prot, parts?.getOrNull(3) == BUMPOUT_CHECKED)
            }
        return CaseSketch(radius, cuts, bumps)
    }

    private fun latestById(fs: List<Feature>): Map<String, Feature> =
        fs.groupBy { it.id.v }.mapValues { (_, v) -> v.maxBy { it.revision } }
}
