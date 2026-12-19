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

/**
 * How a tapped outline (ADR-0018 step F4) is stored in the `features` ledger: features the template does not own (decision 10), all
 * origin USER_DRAWN, value class ESTIMATED, decision PROPOSED. Saving is not a confirmation of any value. The photo is not stored
 * (decision 6, the default until OQ-44 is decided): only the taps, the picture's pixel size and what was derived from them.
 *
 * - `tap-outline`: kind OTHER, no geometry. The role text holds the raw input in PICTURE PIXELS, not millimetres:
 *   `tap-outline:v1;picture=WxH;scale=E;check=E;taps=x,y x,y ...`. It is kept out of the geometry field
 *   because that field is in millimetres and a tap has no size. `scale` and `check` are the edges the two side readings of an
 *   outline that is not a box are taken on. Since step F5 the session writes both numbers ([PhotoOutline.withEdgesNamed]): a
 *   reading is bound to its edge only through them, so they may not depend on a rule that can change. `-` is written for a box
 *   (its sides are fixed) and for `check` when no edge runs across the first. Step F4 wrote `-` for "the suggested edge"; such a
 *   record is read with F4's rule ([PhotoOutline.fromStored]), so its readings stay on the edges they were taken on.
 * - `tap-mark-N`: kind OTHER, no geometry; role `tap-mark:v1;kind=KIND;protrusion-mm=V;box=x0,y0 x1,y1` (picture pixels; `-` when the
 *   protrusion was not typed yet). The protrusion is a number the user TYPED from a caliper reading (ADR-0017): ESTIMATED, not a
 *   captured reading. `;mm-checked=true` follows the box when the user confirmed that a number above 20 mm is in millimetres
 *   ([OutlineMark.protrusionChecked], step F6); the field is left out otherwise, so older records and records without the
 *   confirmation are the same text. An app from before F6 does not know the field and refuses such a number at export (its limit
 *   was 20 mm), so it cannot make a case from it. A mark that is no longer in the outline gets a REJECTED revision, kept as history.
 * - `tap-outline-derived`: written when a case is made. Geometry Outline2D = the outline in millimetres, with its PLACEHOLDER
 *   uncertainty; role `tap-outline-derived:v1;shape=BOX|POLYGON;corner-radius-mm=R;readings=ids;adjustment=KIND;disagreement-percent=D;stretch-percent=S;notice=true|false`.
 *   The last four fields are the adjustment record ([OutlineAdjustmentInfo], step F5): how far the outline was moved to meet the two
 *   side readings (`-` for a stretch that does not apply). They were added to `v1` as extra fields; a record written before F5 has
 *   none and reads back as "no adjustment record". The geometry is the ADJUSTED outline, a derived value; the raw taps stay in
 *   `tap-outline`, unchanged. The basis names the readings used and says by how much the outline was adjusted.
 *   A derived record is a snapshot of one export: it is recomputed from the taps and the readings every time and never read back as input.
 *   It is written once the export has passed its checks and before the files are made; when the export is then refused, fails or is
 *   cancelled, a REJECTED revision follows it, so a PROPOSED latest revision always belongs to an export that was stored.
 *
 * The three sizes (two sides or edges, and the height) are NOT here: they are ordinary caliper readings in the `measurements` ledger.
 *
 * A project that holds a tapped outline needs a reader that knows it ([MIN_READER]); see PROJECT_FORMAT 5.2a.
 */
internal object TapOutlineFeatures {
    const val OUTLINE_ID = "tap-outline"
    const val DERIVED_ID = "tap-outline-derived"
    const val MARK_PREFIX = "tap-mark-"
    /** The format version that first stores a tapped outline (PROJECT_FORMAT 5.1: additive records, MINOR bump). */
    const val MIN_READER = "1.2"
    private const val OUTLINE_ROLE = "tap-outline:v1;"
    private const val MARK_ROLE = "tap-mark:v1;"
    private const val DERIVED_ROLE = "tap-outline-derived:v1;"
    private const val MARK_CHECKED = "mm-checked"
    private const val BASIS = "taps on a photo, in picture pixels; raw input, not a size; ESTIMATED, not measured; the photo is not stored; not confirmed by the user"
    private const val MARK_BASIS = "rectangle dragged on a photo, in picture pixels; ESTIMATED, not measured; a protrusion is typed by the user from a caliper reading, not captured as a reading, PLACEHOLDER uncertainty; not confirmed by the user"
    private val NORMAL = Vec3(0.0, 0.0, 1.0)

    private fun pt(p: OutlinePoint) = "${p.x},${p.y}"
    private fun pts(s: String): List<OutlinePoint>? {
        if (s.isBlank()) return emptyList()
        return s.split(' ').map { xy ->
            val parts = xy.split(',')
            val x = parts.getOrNull(0)?.toDoubleOrNull(); val y = parts.getOrNull(1)?.toDoubleOrNull()
            if (parts.size != 2 || x == null || y == null) return null
            OutlinePoint(x, y)
        }
    }
    private fun fields(role: String, prefix: String): Map<String, String>? =
        role.takeIf { it.startsWith(prefix) }?.removePrefix(prefix)?.split(';')?.mapNotNull { kv -> kv.indexOf('=').takeIf { it > 0 }?.let { kv.substring(0, it) to kv.substring(it + 1) } }?.toMap()

    /** The feature revisions that make [o] the current tapped outline, given the [existing] features. */
    fun revisions(o: TappedOutline, existing: List<Feature>, frame: FrameRef): List<Feature> {
        val latest = latestById(existing)
        fun next(id: String): Int = (latest[id]?.revision ?: 0) + 1
        val out = mutableListOf<Feature>()
        out += Feature(
            id = FeatureId(OUTLINE_ID), revision = next(OUTLINE_ID), kind = FeatureKind.OTHER,
            templateRole = OUTLINE_ROLE + "picture=${o.imageWidth}x${o.imageHeight};scale=${o.scaleEdge ?: "-"};check=${o.checkEdge ?: "-"};taps=" + o.taps.joinToString(" ", transform = ::pt),
            origin = FeatureOrigin.USER_DRAWN, decision = FeatureDecision.PROPOSED, frame = frame, valueClass = ValueClass.ESTIMATED, basis = BASIS,
        )
        o.marks.forEachIndexed { i, m ->
            val id = MARK_PREFIX + (i + 1)
            out += Feature(
                id = FeatureId(id), revision = next(id), kind = FeatureKind.OTHER,
                templateRole = MARK_ROLE + "kind=${m.kind.name};protrusion-mm=${m.protrusionMm ?: "-"};box=${pt(m.a)} ${pt(m.b)}" + (if (m.protrusionChecked) ";$MARK_CHECKED=true" else ""),
                origin = FeatureOrigin.USER_DRAWN, decision = FeatureDecision.PROPOSED, frame = frame, valueClass = ValueClass.ESTIMATED, basis = MARK_BASIS,
            )
        }
        latest.values.filter { it.id.v.startsWith(MARK_PREFIX) && it.decision != FeatureDecision.REJECTED }
            .filter { it.id.v.removePrefix(MARK_PREFIX).toIntOrNull().let { n -> n == null || n > o.marks.size } }
            .forEach { out += it.copy(revision = it.revision + 1, decision = FeatureDecision.REJECTED) }
        return out
    }

    /**
     * The current tapped outline, or null when the project has none. A record that cannot be read is NOT dropped: it comes back as an
     * outline with no taps, or a mark with no number, so that the export refuses instead of making a plain case without it.
     */
    fun current(features: List<Feature>): TappedOutline? {
        val latest = latestById(features)
        val f = latest[OUTLINE_ID]?.takeIf { it.decision != FeatureDecision.REJECTED } ?: return null
        val kv = f.templateRole?.let { fields(it, OUTLINE_ROLE) }
        val size = kv?.get("picture")?.split('x')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 2 }
        val taps = kv?.get("taps")?.let(::pts)
        if (kv == null || size == null || taps == null) return TappedOutline(0, 0, emptyList())
        val marks = latest.values
            .filter { it.id.v.startsWith(MARK_PREFIX) && it.decision != FeatureDecision.REJECTED }
            .sortedBy { it.id.v.removePrefix(MARK_PREFIX).toIntOrNull() ?: Int.MAX_VALUE }
            .map { m ->
                val mk = m.templateRole?.let { fields(it, MARK_ROLE) }
                val kind = MarkKind.entries.firstOrNull { it.name == mk?.get("kind") }
                val box = mk?.get("box")?.let(::pts)?.takeIf { it.size == 2 }
                if (kind == null || box == null) OutlineMark(MarkKind.STANDS_OUT, OutlinePoint(Double.NaN, Double.NaN), OutlinePoint(Double.NaN, Double.NaN), null)
                else OutlineMark(kind, box[0], box[1], mk["protrusion-mm"]?.toDoubleOrNull(), mk[MARK_CHECKED] == "true")
            }
        // A record without a second edge (step F4) gets the edge F4 suggested, not today's suggestion: its reading was taken there.
        return PhotoOutline.fromStored(TappedOutline(size[0], size[1], taps, marks, kv["scale"]?.toIntOrNull(), kv["check"]?.toIntOrNull()))
    }

    /** A new revision of the derived record for [d], or null when the latest one already says the same. */
    fun derivedRevision(d: OutlineDerived, box: Boolean, existing: List<Feature>, frame: FrameRef): Feature? {
        val latest = latestById(existing)[DERIVED_ID]
        val f = Feature(
            id = FeatureId(DERIVED_ID), revision = (latest?.revision ?: 0) + 1, kind = FeatureKind.OTHER,
            templateRole = DERIVED_ROLE + "shape=${if (box) "BOX" else "POLYGON"};corner-radius-mm=${d.cornerRadiusMm ?: "-"};readings=${d.readingIds.joinToString(",")}" +
                (d.adjustment?.let { ";adjustment=${it.kind.name};disagreement-percent=${it.disagreementPercent};stretch-percent=${it.stretchPercent ?: "-"};notice=${it.noticeNeeded}" } ?: ""),
            origin = FeatureOrigin.USER_DRAWN, decision = FeatureDecision.PROPOSED, frame = frame,
            geometry = FeatureGeometry.Outline2D(d.verticesMm.map { Vec3(it.x, it.y, 0.0) }, NORMAL), geometryUncertainty = d.uncertainty,
            valueClass = ValueClass.ESTIMATED, basis = d.basis,
        )
        return f.takeIf { latest == null || latest.copy(revision = f.revision) != f }
    }

    /**
     * The adjustment record of the latest derived record that was not withdrawn, as it was stored with that export; null when there
     * is none, when it was written before F5, or when it cannot be read (never a guessed record). For the record of an export only:
     * the current adjustment is always recomputed from the taps and the readings ([PhotoOutline.evaluate]).
     */
    fun storedAdjustment(features: List<Feature>): OutlineAdjustmentInfo? {
        val f = latestById(features)[DERIVED_ID]?.takeIf { it.decision != FeatureDecision.REJECTED } ?: return null
        val kv = f.templateRole?.let { fields(it, DERIVED_ROLE) } ?: return null
        val kind = OutlineAdjustmentKind.entries.firstOrNull { it.name == kv["adjustment"] } ?: return null
        val disagreement = kv["disagreement-percent"]?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 } ?: return null
        val stretchText = kv["stretch-percent"] ?: return null
        val stretch = if (stretchText == "-") null else stretchText.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
        val notice = when (kv["notice"]) { "true" -> true; "false" -> false; else -> return null }
        return OutlineAdjustmentInfo(kind, disagreement, stretch, notice)
    }

    private fun latestById(fs: List<Feature>): Map<String, Feature> =
        fs.groupBy { it.id.v }.mapValues { (_, v) -> v.maxBy { it.revision } }
}
