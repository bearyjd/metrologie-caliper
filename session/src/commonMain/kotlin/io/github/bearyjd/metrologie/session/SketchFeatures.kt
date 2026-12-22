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
import io.github.bearyjd.metrologie.export.OutlinePointMm

/**
 * How a photo sketch (ADR-0015) is stored in the `features` ledger: features the template does not own, all
 * origin USER_DRAWN, value class ESTIMATED (read from pixels, never measured; ASSUMED for a corner radius that was not found), frame = the template instance.
 * Decision is PROPOSED: saving the sketch is not a confirmation of its values, and no geometry uncertainty is
 * recorded (none has been measured; the basis text says so). Removal is recorded as a REJECTED revision.
 *
 * - `sketch-corner`: kind FILLET, no geometry; the radius (mm) is in the role text. Value class ASSUMED when no rounding was found on the photo and the
 *   radius is a default (`CaseSketch.cornerAssumed`); such a default saved before 2026-12-22 was stored as ESTIMATED and cannot be told apart.
 * - `sketch-cutout-N`: kind OTHER, role `cutout:ROLE`, geometry Outline2D = the four corners (mm from the phone centre).
 *
 *   A cut-out tapped point by point (ADR-0019) has role `cutout-polygon:ROLE` and all its points, in the order tapped, as geometry. The role
 *   differs so that a shape of four points is not read as a box. It needs a reader that knows it ([POLYGON_MIN_READER]).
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
 *
 * A change made after the project exists ([edit]) writes a new revision only for the records that change, with a basis that says the
 * numbers were edited: they are then no longer only what was read from the photo. They stay ESTIMATED and PROPOSED.
 * A default corner radius stays ASSUMED until the user types one; typing the same number is a change too, because the user then stands for it.
 */
internal object SketchFeatures {
    const val CORNER_ID = "sketch-corner"
    const val CUTOUT_PREFIX = "sketch-cutout-"
    const val BUMPOUT_PREFIX = "sketch-bumpout-"
    /** The format version that first stores bump-outs (PROJECT_FORMAT 5.1: additive field, MINOR bump); older readers must not open such a project. */
    const val BUMPOUT_MIN_READER = "1.1"
    /** The format version that first stores a cut-out with more than a box (ADR-0019); an older reader would skip the record and export the case without the opening. */
    const val POLYGON_MIN_READER = "1.3"
    private const val POLYGON_ROLE_PREFIX = "cutout-polygon:"
    private const val BUMPOUT_ROLE_PREFIX = "bumpout:"
    private const val BUMPOUT_CHECKED = "mm-checked"
    private const val BUMPOUT_BASIS = "photo sketch; footprint ESTIMATED from pixels, not measured; protrusion typed by the user from a caliper reading, not captured as a reading, PLACEHOLDER uncertainty; not confirmed by the user"
    private const val EDITED = "photo sketch, edited after the project was made: one or more numbers typed by the user, not read from the photo; "
    private const val EDITED_BASIS = EDITED + "ESTIMATED, not measured; no uncertainty estimated; not confirmed by the user"
    private const val EDITED_BUMPOUT_BASIS = EDITED + "footprint ESTIMATED, not measured; protrusion typed by the user, not captured as a reading, PLACEHOLDER uncertainty; not confirmed by the user"
    /** The sentence for the reader of the case files when [edited] is true. */
    const val EDITED_NOTE = "the photo sketch was edited after the project was made: some of its numbers were typed by the user, not read from the photo. All of them stay estimates, not measurements"
    private const val CORNER_ROLE_PREFIX = "corner-radius-mm:"
    private const val CUTOUT_ROLE_PREFIX = "cutout:"
    private const val BASIS = "photo sketch; ESTIMATED from pixels, not measured; no uncertainty estimated; not confirmed by the user"
    private const val ASSUMED_CORNER_BASIS = "photo sketch; no corner rounding was found on the photo, so this radius is an ASSUMED default; not estimated, not measured, not confirmed by the user"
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
                decision = FeatureDecision.PROPOSED, frame = frame,
                valueClass = if (sketch.cornerAssumed) ValueClass.ASSUMED else ValueClass.ESTIMATED, basis = if (sketch.cornerAssumed) ASSUMED_CORNER_BASIS else BASIS,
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

    /**
     * The revisions for a change of the saved sketch to [sketch]: as [revisions], without the records that stay the same. A cut-out that
     * only moved to another number (one before it was deleted) keeps the basis it had; every other changed record says it was edited.
     */
    fun edit(sketch: CaseSketch, existing: List<Feature>, frame: FrameRef): List<Feature> {
        val latest = latestById(existing)
        val live = latest.values.filter { it.decision != FeatureDecision.REJECTED && it.isSketch }
        return revisions(sketch, existing, frame).mapNotNull { f ->
            val was = latest[f.id.v]
            when {
                f.decision == FeatureDecision.REJECTED -> f
                was != null && was.decision == f.decision && was.sameShape(f) -> null
                else -> f.copy(basis = live.firstOrNull { it.sameShape(f) }?.basis ?: if (f.id.v.startsWith(BUMPOUT_PREFIX)) EDITED_BUMPOUT_BASIS else EDITED_BASIS)
            }
        }
    }

    /** The revisions that take back [written] (what [edit] gave): the records as they were in [before], or REJECTED when there was none. */
    fun restore(written: List<Feature>, before: List<Feature>, now: List<Feature>): List<Feature> {
        val old = latestById(before); val latest = latestById(now)
        return written.map { f ->
            val rev = latest.getValue(f.id.v).revision + 1
            old[f.id.v]?.copy(revision = rev) ?: f.copy(revision = rev, decision = FeatureDecision.REJECTED)
        }
    }

    /** True when the current sketch holds a number that was typed after the project was made. */
    fun edited(features: List<Feature>): Boolean =
        latestById(features).values.any { it.isSketch && it.decision != FeatureDecision.REJECTED && it.basis.startsWith(EDITED) }

    private val Feature.isSketch: Boolean get() = id.v == CORNER_ID || id.v.startsWith(CUTOUT_PREFIX) || id.v.startsWith(BUMPOUT_PREFIX)
    private fun Feature.sameShape(o: Feature): Boolean = kind == o.kind && templateRole == o.templateRole && geometry == o.geometry && valueClass == o.valueClass

    private fun cutoutFeature(id: String, rev: Int, c: CaseCutout, frame: FrameRef) = Feature(
        id = FeatureId(id), revision = rev, kind = FeatureKind.OTHER, templateRole = (if (c.isPolygon) POLYGON_ROLE_PREFIX else CUTOUT_ROLE_PREFIX) + c.role.name,
        origin = FeatureOrigin.USER_DRAWN, decision = FeatureDecision.PROPOSED, frame = frame,
        geometry = FeatureGeometry.Outline2D(
            if (c.isPolygon) c.points.map { Vec3(it.x, it.y, 0.0) }
            else listOf(Vec3(c.x0, c.y0, 0.0), Vec3(c.x1, c.y0, 0.0), Vec3(c.x1, c.y1, 0.0), Vec3(c.x0, c.y1, 0.0)), NORMAL,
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

    /** The current sketch, or null when none was saved. Unreadable box cut-out records are skipped, not guessed; an unreadable polygon one comes back as a point that is not a number, so the export says so; an unreadable bump-out comes back with no number so the export refuses it. */
    fun current(features: List<Feature>): CaseSketch? {
        val latest = latestById(features)
        val corner = latest[CORNER_ID]?.takeIf { it.decision != FeatureDecision.REJECTED }
        val radius = corner?.templateRole?.removePrefix(CORNER_ROLE_PREFIX)?.toDoubleOrNull() ?: return null
        val cuts = latest.values
            .filter { it.id.v.startsWith(CUTOUT_PREFIX) && it.decision != FeatureDecision.REJECTED }
            .sortedBy { it.id.v.removePrefix(CUTOUT_PREFIX).toIntOrNull() ?: Int.MAX_VALUE }
            .mapNotNull { f ->
                if (f.templateRole?.startsWith(POLYGON_ROLE_PREFIX) == true) {
                    val role = CutoutRole.entries.firstOrNull { it.name == f.templateRole?.removePrefix(POLYGON_ROLE_PREFIX) }
                    val pts = (f.geometry as? FeatureGeometry.Outline2D)?.pointsMm?.takeIf { it.isNotEmpty() }
                    return@mapNotNull if (role == null || pts == null) CaseCutout.polygon(CutoutRole.CAMERA, listOf(OutlinePointMm(Double.NaN, Double.NaN)))
                    else CaseCutout.polygon(role, pts.map { OutlinePointMm(it.x, it.y) })
                }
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
        return CaseSketch(radius, cuts, bumps, cornerAssumed = corner.valueClass == ValueClass.ASSUMED)
    }

    private fun latestById(fs: List<Feature>): Map<String, Feature> =
        fs.groupBy { it.id.v }.mapValues { (_, v) -> v.maxBy { it.revision } }
}
