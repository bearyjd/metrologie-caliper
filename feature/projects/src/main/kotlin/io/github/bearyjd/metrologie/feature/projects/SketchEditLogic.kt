package io.github.bearyjd.metrologie.feature.projects

import io.github.bearyjd.metrologie.export.BumpoutKind
import io.github.bearyjd.metrologie.export.CaseBumpout
import io.github.bearyjd.metrologie.export.CaseCutout
import io.github.bearyjd.metrologie.export.CaseSketch
import io.github.bearyjd.metrologie.export.CutoutRole
import io.github.bearyjd.metrologie.export.OutlinePointMm
import io.github.bearyjd.metrologie.export.ProtrusionStatus
import io.github.bearyjd.metrologie.session.ProjectListItem
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.session.SketchCheck
import io.github.bearyjd.metrologie.session.SketchSize

/** The numbers of a marking that can be typed on the screen of the saved sketch. */
internal enum class EditField { CENTRE_X, CENTRE_Y, SIZE_X, SIZE_Y, PROTRUSION }

/**
 * One marking of the saved sketch while it is changed. [from] is its place in the saved list (cut-outs, or bump-outs for that role), null
 * for a new one. [typed] holds only the fields the user touched, exactly as typed: a number that was not touched keeps its stored value,
 * not the rounded one on the screen.
 */
internal data class EditMark(
    val role: SketchRole,
    val from: Int? = null,
    val typed: Map<EditField, String> = emptyMap(),
    /** The answer to "is this number in millimetres?" for a protrusion typed here; the stored answer counts while the number is not touched. */
    val unitChecked: Boolean = false,
)

/** The saved sketch [base] and what the user has changed so far. Pure state of the screen; nothing is stored until it is saved. */
internal data class SketchEditor(val base: CaseSketch, val radius: String? = null, val marks: List<EditMark> = marksOf(base)) {
    private fun cutout(m: EditMark): CaseCutout? = if (m.role == SketchRole.BUMPOUT) null else m.from?.let { base.cutouts.getOrNull(it) }
    private fun bumpout(m: EditMark): CaseBumpout? = if (m.role != SketchRole.BUMPOUT) null else m.from?.let { base.bumpouts.getOrNull(it) }

    /** Number of corners when [m] was tapped point by point (ADR-0019), else 0. Such a shape can be moved, not resized. */
    fun points(m: EditMark): Int = cutout(m)?.points?.size ?: 0

    /** The stored number of [field], or null for a new marking and for a record that cannot be read. */
    private fun stored(m: EditMark, field: EditField): Double? {
        val c = cutout(m); val b = bumpout(m)
        val box = when { c != null -> listOf(c.x0, c.y0, c.x1, c.y1); b != null -> listOf(b.x0, b.y0, b.x1, b.y1); else -> return null }
        return when (field) {
            EditField.CENTRE_X -> (box[0] + box[2]) / 2
            EditField.CENTRE_Y -> (box[1] + box[3]) / 2
            EditField.SIZE_X -> box[2] - box[0]
            EditField.SIZE_Y -> box[3] - box[1]
            EditField.PROTRUSION -> b?.protrusionMm
        }?.takeIf { it.isFinite() }
    }

    /** The number [field] stands for now; NaN when it is empty or no number, so the check refuses it and nothing is left out silently. */
    fun value(m: EditMark, field: EditField): Double =
        m.typed[field]?.let { typedProtrusionMm(it) ?: Double.NaN } ?: stored(m, field) ?: Double.NaN

    fun text(m: EditMark, field: EditField): String = m.typed[field] ?: stored(m, field)?.let(::fmtMm).orEmpty()
    val radiusText: String get() = radius ?: base.cornerRadiusMm.takeIf { it.isFinite() }?.let(::fmtMm).orEmpty()
    val radiusMm: Double get() = if (radius == null) base.cornerRadiusMm else typedProtrusionMm(radius) ?: Double.NaN

    /** The radius is still the default the app took because the photo showed none; a typed number is the user's. */
    val radiusAssumed: Boolean get() = radius == null && base.cornerAssumed

    fun unitConfirmed(m: EditMark): Boolean = if (EditField.PROTRUSION in m.typed) m.unitChecked else m.unitChecked || bumpout(m)?.unitChecked == true
    /** True when the typed protrusion is used only after the user has said that it is in millimetres, and that is still open. */
    fun asksUnit(m: EditMark): Boolean = m.role == SketchRole.BUMPOUT && !unitConfirmed(m) && CaseSketch.protrusionStatus(value(m, EditField.PROTRUSION)) == ProtrusionStatus.NEEDS_UNIT_CHECK

    fun fields(m: EditMark): List<EditField> = when {
        points(m) > 0 -> listOf(EditField.CENTRE_X, EditField.CENTRE_Y)
        m.role == SketchRole.BUMPOUT -> EditField.entries
        else -> EditField.entries - EditField.PROTRUSION
    }

    /** True when every field holds a number. */
    val filled: Boolean get() = radiusMm.isFinite() && marks.all { m -> fields(m).all { value(m, it).isFinite() } }

    /** Number of [m] as the messages count: cut-outs and bump-outs separately, from 1. */
    fun number(index: Int): Int = marks.take(index + 1).count { (it.role == SketchRole.BUMPOUT) == (marks[index].role == SketchRole.BUMPOUT) }

    fun withRadius(text: String): SketchEditor = copy(radius = text.take(MAX_PROTRUSION_TEXT))
    fun type(index: Int, field: EditField, text: String): SketchEditor = change(index) {
        it.copy(typed = it.typed + (field to text.take(MAX_PROTRUSION_TEXT)), unitChecked = if (field == EditField.PROTRUSION) false else it.unitChecked)
    }
    fun confirmUnit(index: Int): SketchEditor = change(index) { it.copy(unitChecked = true) }
    fun delete(index: Int): SketchEditor = copy(marks = marks.filterIndexed { i, _ -> i != index })
    fun canAdd(role: SketchRole): Boolean =
        if (role == SketchRole.BUMPOUT) marks.count { it.role == role } < CaseSketch.MAX_BUMPOUTS else marks.count { it.role != SketchRole.BUMPOUT } < CaseSketch.MAX_CUTOUTS
    /** A new marking has no numbers: the app does not make any up. */
    fun add(role: SketchRole): SketchEditor = if (canAdd(role)) copy(marks = marks + EditMark(role)) else this

    private fun change(index: Int, f: (EditMark) -> EditMark) = copy(marks = marks.mapIndexed { i, m -> if (i == index) f(m) else m })

    /** From and to along one axis: the stored numbers, bit for bit, when neither the centre nor the size was touched. */
    private fun span(m: EditMark, centre: EditField, size: EditField, from: Double?, to: Double?): Pair<Double, Double> {
        if (from != null && to != null && centre !in m.typed && size !in m.typed) return from to to
        val c = value(m, centre); val half = value(m, size) / 2
        return c - half to c + half
    }

    fun toCaseSketch(): CaseSketch = CaseSketch(
        radiusMm,
        marks.filter { it.role != SketchRole.BUMPOUT }.map { m ->
            val c = cutout(m)
            if (c != null && m.typed.isEmpty()) return@map c
            if (c != null && c.isPolygon) {
                val dx = if (EditField.CENTRE_X in m.typed) value(m, EditField.CENTRE_X) - (c.x0 + c.x1) / 2 else 0.0
                val dy = if (EditField.CENTRE_Y in m.typed) value(m, EditField.CENTRE_Y) - (c.y0 + c.y1) / 2 else 0.0
                return@map CaseCutout.polygon(c.role, c.points.map { OutlinePointMm(it.x + dx, it.y + dy) })
            }
            val x = span(m, EditField.CENTRE_X, EditField.SIZE_X, c?.x0, c?.x1); val y = span(m, EditField.CENTRE_Y, EditField.SIZE_Y, c?.y0, c?.y1)
            CaseCutout(CutoutRole.valueOf(m.role.name), x.first, y.first, x.second, y.second)
        },
        marks.filter { it.role == SketchRole.BUMPOUT }.map { m ->
            val b = bumpout(m)
            val x = span(m, EditField.CENTRE_X, EditField.SIZE_X, b?.x0, b?.x1); val y = span(m, EditField.CENTRE_Y, EditField.SIZE_Y, b?.y0, b?.y1)
            CaseBumpout(b?.kind ?: BumpoutKind.EDGE, x.first, y.first, x.second, y.second, value(m, EditField.PROTRUSION), unitConfirmed(m))
        },
        cornerAssumed = radiusAssumed,
    )

    /** For saved screen state. The saved sketch itself is not in it, only its text, so entries are never applied to another sketch. */
    fun encode(): List<String> = listOf(base.toString(), if (radius == null) "" else "=$radius") + marks.flatMap { m ->
        listOf("${m.role.name}|${m.from ?: "-"}|${m.unitChecked}") + EditField.entries.map { f -> m.typed[f]?.let { "=$it" } ?: "" }
    }

    companion object {
        private const val PER_MARK = 6

        fun marksOf(s: CaseSketch): List<EditMark> =
            s.cutouts.mapIndexed { i, c -> EditMark(SketchRole.valueOf(c.role.name), i) } + s.bumpouts.indices.map { EditMark(SketchRole.BUMPOUT, it) }

        /** The entries [saved] for [base]; a fresh editor when they were made for another sketch or cannot be read. */
        fun decode(saved: List<String>, base: CaseSketch): SketchEditor {
            val fresh = SketchEditor(base)
            if (saved.size < 2 || saved[0] != base.toString() || (saved.size - 2) % PER_MARK != 0) return fresh
            fun typed(t: String) = if (t.startsWith("=")) t.drop(1) else null
            val marks = saved.drop(2).chunked(PER_MARK).map { r ->
                val h = r[0].split('|')
                val role = SketchRole.entries.firstOrNull { it.name == h[0] } ?: return fresh
                if (h.size != 3) return fresh
                val from = if (h[1] == "-") null else h[1].toIntOrNull() ?: return fresh
                EditMark(role, from, EditField.entries.mapNotNull { f -> typed(r[1 + f.ordinal])?.let { f to it } }.toMap(), h[2] == "true")
            }
            return SketchEditor(base, typed(saved[1]), marks)
        }
    }
}

/** What the screen says about the entries and whether they can be saved. The checks are the session's ([SketchCheck]), so the two cannot disagree. */
internal data class SketchEditStatus(val changed: Boolean, val errors: List<String>, val warnings: List<String>, val filled: Boolean) {
    val canSave: Boolean get() = changed && filled && errors.isEmpty()
}

internal fun sketchEditStatus(e: SketchEditor, sketch: CaseSketch, size: SketchSize?): SketchEditStatus {
    fun plain(s: String) = s.replaceFirstChar { it.uppercase() } + "."
    // With an empty field the checks would say "not a number" about it: the screen marks the field instead.
    if (!e.filled) return SketchEditStatus(sketch != e.base, emptyList(), emptyList(), false)
    return SketchEditStatus(sketch != e.base, SketchCheck.problems(sketch, size).map(::plain), SketchCheck.warnings(sketch, size).map(::plain), true)
}

/** The id of the open project when its saved sketch can be changed: it has one, and its case is not made from a tapped outline. */
internal fun editableSketchProject(state: SessionViewState): String? =
    state.project?.id?.takeIf { state.sketch != null && state.outline == null }

/** Whether the row of [project] offers the sketch screen. */
internal fun offersSketch(state: SessionViewState, project: ProjectListItem): Boolean = editableSketchProject(state) == project.id
