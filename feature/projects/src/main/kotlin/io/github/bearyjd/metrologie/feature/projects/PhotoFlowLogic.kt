package io.github.bearyjd.metrologie.feature.projects

import io.github.bearyjd.metrologie.export.CaseSketch
import io.github.bearyjd.metrologie.export.ProtrusionStatus
import io.github.bearyjd.metrologie.core.model.PlanItemId
import io.github.bearyjd.metrologie.session.MarkKind
import io.github.bearyjd.metrologie.session.NeedItem
import io.github.bearyjd.metrologie.session.NeedKind
import io.github.bearyjd.metrologie.session.NeedState
import io.github.bearyjd.metrologie.session.OutlineAdjustmentInfo
import io.github.bearyjd.metrologie.session.OutlineAdjustmentKind
import io.github.bearyjd.metrologie.session.OutlineMark
import io.github.bearyjd.metrologie.session.OutlinePoint
import io.github.bearyjd.metrologie.session.OutlineShape
import io.github.bearyjd.metrologie.session.OutlineView
import io.github.bearyjd.metrologie.session.PhotoOutline
import io.github.bearyjd.metrologie.session.TappedOutline
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Plain, UI-framework-free logic of "Photograph something" (ADR-0018 step F4); unit tested. Everything here is pixels: nothing has a size. */

internal const val PHOTO_STEP_PHOTO = 0
internal const val PHOTO_STEP_TAP = 1
internal const val PHOTO_STEP_READINGS = 2
internal const val PHOTO_STEP_MAKE = 3
internal const val PHOTO_STEPS = 4

/** The most points an outline may have (the same cap as `OutlineFromTaps.MAX_VERTICES`). */
internal const val MAX_TAPS = 64
/** How many earlier states Undo can go back to. */
internal const val MAX_UNDO = 40
/** A dragged rectangle smaller than this (picture pixels) is taken for a slip of the finger and not kept. */
internal const val MIN_MARK_PX = 8.0

/**
 * The flow's entries, kept outside the dialog so Back, rotation and process death do not lose them (as [WizardDraft] does for the
 * phone wizard). It holds the taps and the picture's pixel size, never the photo: after process death the points are still there and
 * the picture is not. Once [projectId] is set the three readings live in that project, not here.
 *
 * [photo] names the picture these taps were made on (a token made when the picture was taken or picked, see [PhotoSlot]); null when
 * the draft was made from a saved project, which has no picture. It is a name only, never picture data.
 */
data class PhotoDraft(val step: Int = PHOTO_STEP_PHOTO, val outline: TappedOutline? = null, val projectId: String? = null, val photo: String? = null) {
    val isEmpty: Boolean get() = outline == null && projectId == null

    /**
     * True when replacing this draft would lose something that is in no project: taps and marks that were never saved (no project
     * yet), or changes made on the tap step since the last save. From the list of readings on, everything is in the project.
     */
    val hasUnsavedWork: Boolean get() = !isEmpty && (projectId == null || step <= PHOTO_STEP_TAP)

    /** Flat form for the saved-state bundle. */
    fun encode(): List<String> = listOf(step.toString(), outline?.let(::encodeOutline) ?: "", projectId ?: "", photo ?: "")

    companion object {
        val EMPTY = PhotoDraft()

        /** The draft that continues a project which already holds a tapped outline: at its list of readings. */
        fun forProject(outline: TappedOutline, projectId: String): PhotoDraft = PhotoDraft(PHOTO_STEP_READINGS, outline, projectId)

        /** Defensive: anything malformed yields [EMPTY]. */
        fun decode(saved: List<String>?): PhotoDraft {
            if (saved == null || saved.size != 4) return EMPTY
            val step = saved[0].toIntOrNull() ?: return EMPTY
            val outline = if (saved[1].isEmpty()) null else decodeOutline(saved[1]) ?: return EMPTY
            val draft = PhotoDraft(step, outline, saved[2].takeIf { it.isNotEmpty() && it.length <= 200 }, saved[3].takeIf { it.isNotEmpty() && it.length <= 200 })
            return draft.copy(step = photoResumeStep(draft))
        }
    }
}

/**
 * The step a draft reopens at. Without an outline there is nothing to continue but the photo step; the readings and the last step
 * need the project the readings are stored in.
 */
fun photoResumeStep(d: PhotoDraft): Int = when {
    d.outline == null -> PHOTO_STEP_PHOTO
    d.projectId == null -> d.step.coerceIn(PHOTO_STEP_PHOTO, PHOTO_STEP_TAP)
    else -> d.step.coerceIn(PHOTO_STEP_PHOTO, PHOTO_STEP_MAKE)
}

/** What opening a saved project that holds a tapped outline does to the draft in progress. */
enum class PhotoOpen {
    /** The draft is this project's own: it is continued as it is, with its picture and any change not saved yet. */
    RESUME,
    /** The draft is empty, or all of it is in its project: it is replaced without a question. */
    REPLACE,
    /** The draft holds work that is in no project: the user is asked before it is replaced. */
    ASK,
}

/** See [PhotoOpen]. [projectId] is the project being opened. */
fun photoOpen(current: PhotoDraft, projectId: String): PhotoOpen = when {
    current.projectId == projectId -> PhotoOpen.RESUME
    current.hasUnsavedWork -> PhotoOpen.ASK
    else -> PhotoOpen.REPLACE
}

/**
 * Holds the one picture of the flow in progress under the token of the draft it belongs to ([PhotoDraft.photo]). A picture is given
 * out only for its own token, so a picture left over from other work is never drawn under another outline's points: two photos from
 * one camera have the same pixel size, so the size cannot tell them apart.
 */
internal class PhotoSlot<T : Any> {
    private var held: Pair<String, T>? = null

    fun put(token: String, picture: T) { held = token to picture }
    /** The picture, when it is the one named [token]; else null. */
    fun get(token: String?): T? = held?.takeIf { token != null && it.first == token }?.second
    fun clear() { held = null }
}

/**
 * The side readings (side A, side B) that must be taken again if [next] is saved over [saved]: the sides the change puts on another
 * edge ([PhotoOutline.movedSides]) that already have a reading, confirmed or not. Empty when nothing was saved yet.
 */
internal fun readingsToRetake(saved: TappedOutline?, needs: List<NeedItem>, next: TappedOutline): List<NeedKind> {
    if (saved == null || saved == next) return emptyList()
    val moved = PhotoOutline.movedSides(saved, next)
    return needs.filter { it.kind in moved && it.state != NeedState.MISSING }.map { it.kind }
}

private fun n(v: Double) = v.toString()
private fun point(p: OutlinePoint) = "${n(p.x)},${n(p.y)}"

internal fun encodeOutline(o: TappedOutline): String = listOf(
    o.imageWidth.toString(), o.imageHeight.toString(), o.scaleEdge?.toString() ?: "-", o.checkEdge?.toString() ?: "-",
    o.taps.joinToString(" ", transform = ::point),
    o.marks.joinToString(" ") { "${it.kind.name}:${point(it.a)}:${point(it.b)}:${it.protrusionMm?.let(::n) ?: "-"}${if (it.protrusionChecked) ":mm" else ""}" },
).joinToString("|")

/** Null when [s] is not what [encodeOutline] writes, or holds a number that is not finite, or more points or marks than allowed. */
internal fun decodeOutline(s: String): TappedOutline? {
    val f = s.split('|')
    if (f.size != 6) return null
    val w = f[0].toIntOrNull()?.takeIf { it > 0 } ?: return null
    val h = f[1].toIntOrNull()?.takeIf { it > 0 } ?: return null
    fun edge(t: String): Int? = if (t == "-") null else t.toIntOrNull()
    if ((f[2] != "-" && edge(f[2]) == null) || (f[3] != "-" && edge(f[3]) == null)) return null
    fun pt(t: String): OutlinePoint? {
        val xy = t.split(',')
        val x = xy.getOrNull(0)?.toDoubleOrNull()?.takeIf { it.isFinite() }; val y = xy.getOrNull(1)?.toDoubleOrNull()?.takeIf { it.isFinite() }
        return if (xy.size == 2 && x != null && y != null) OutlinePoint(x, y) else null
    }
    val taps = if (f[4].isEmpty()) emptyList() else f[4].split(' ').map { pt(it) ?: return null }
    val marks = if (f[5].isEmpty()) emptyList() else f[5].split(' ').map { m ->
        val p = m.split(':')
        // The fifth part is there only when the user confirmed that the number is in millimetres.
        if (p.size != 4 && !(p.size == 5 && p[4] == "mm")) return null
        val kind = MarkKind.entries.firstOrNull { it.name == p[0] } ?: return null
        val prot = if (p[3] == "-") null else (p[3].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null)
        OutlineMark(kind, pt(p[1]) ?: return null, pt(p[2]) ?: return null, prot, p.size == 5)
    }
    if (taps.size > MAX_TAPS || marks.size > TappedOutline.MAX_MARKS) return null
    return TappedOutline(w, h, taps, marks, edge(f[2]), edge(f[3]))
}

/**
 * The tap screen's state: the outline as tapped so far, the highlighted point and what Undo goes back to. [note] is a plain message
 * about the last action that was not done (too many points and so on), or null.
 */
internal data class TapEditor(
    val outline: TappedOutline,
    /** Index into the taps of the highlighted point; a new point is added after it. Null when there is no point. */
    val selected: Int? = outline.taps.lastIndex.takeIf { it >= 0 },
    val undo: List<Pair<TappedOutline, Int?>> = emptyList(),
    val note: TapNote? = null,
    /** The point a drag picked up, from [TapAction.BeginMove] until the drag ends. Null when a drag began away from every point: it then moves nothing. */
    val dragging: Int? = null,
) {
    val canUndo: Boolean get() = undo.isNotEmpty()
}

internal enum class TapNote { TOO_MANY_POINTS, TOO_MANY_MARKS, MARK_TOO_SMALL }

internal sealed interface TapAction {
    /** A tap on the picture at [p]: it selects the point within [hitRadius] (picture pixels), else adds a point after the highlighted one. */
    data class Tap(val p: OutlinePoint, val hitRadius: Double) : TapAction
    /** A finger went down at [p] and started to drag: the point within [hitRadius] is picked up, if any. One Undo step for the whole drag. */
    data class BeginMove(val p: OutlinePoint, val hitRadius: Double) : TapAction
    /** The picked-up point follows the finger. Nothing moves when the drag did not begin on a point. */
    data class MoveTo(val p: OutlinePoint) : TapAction
    /** The finger went up, or the drag was taken away: no point is held any more. */
    data object EndMove : TapAction
    data object DeleteSelected : TapAction
    data object Undo : TapAction
    /** Removes every point and mark (one Undo step). */
    data object Clear : TapAction
    data class AddMark(val kind: MarkKind, val a: OutlinePoint, val b: OutlinePoint) : TapAction
    data class DeleteMark(val index: Int) : TapAction
}

/** The tap nearest to [p] within [radius] picture pixels, or null. */
internal fun hitPoint(taps: List<OutlinePoint>, p: OutlinePoint, radius: Double): Int? =
    taps.indices.minByOrNull { hypot(taps[it].x - p.x, taps[it].y - p.y) }?.takeIf { hypot(taps[it].x - p.x, taps[it].y - p.y) <= radius }

private fun onPicture(o: TappedOutline, p: OutlinePoint) = OutlinePoint(p.x.coerceIn(0.0, o.imageWidth.toDouble()), p.y.coerceIn(0.0, o.imageHeight.toDouble()))

/**
 * A point more or a point less renumbers the outline's edges, so an edge chosen for a reading no longer names the same edge: back to
 * the suggestion. A point that is only moved renumbers nothing and keeps the chosen edges (see [TapAction.MoveTo]).
 */
private fun TappedOutline.withTaps(taps: List<OutlinePoint>) = copy(taps = taps, scaleEdge = null, checkEdge = null)

private fun TapEditor.pushed(next: TappedOutline, select: Int?): TapEditor =
    copy(outline = next, selected = select, undo = (undo + (outline to selected)).takeLast(MAX_UNDO), note = null, dragging = null)

/** The tap screen's reducer. Pure: the same state and action always give the same state. No point is ever moved, merged or snapped by the app. */
internal fun reduce(s: TapEditor, a: TapAction): TapEditor {
    val o = s.outline
    return when (a) {
        is TapAction.Tap -> {
            if (!a.p.x.isFinite() || !a.p.y.isFinite()) return s
            val hit = hitPoint(o.taps, a.p, a.hitRadius)
            when {
                hit != null -> s.copy(selected = hit, note = null)
                o.taps.size >= MAX_TAPS -> s.copy(note = TapNote.TOO_MANY_POINTS)
                else -> {
                    val at = (s.selected?.takeIf { it in o.taps.indices } ?: o.taps.lastIndex) + 1
                    s.pushed(o.withTaps(o.taps.toMutableList().also { it.add(at, onPicture(o, a.p)) }), at)
                }
            }
        }
        // A drag that begins away from every point holds no point: the highlighted one stays highlighted and is not moved.
        is TapAction.BeginMove -> hitPoint(o.taps, a.p, a.hitRadius)?.let { s.pushed(o, it).copy(dragging = it) } ?: s.copy(note = null, dragging = null)
        is TapAction.MoveTo -> {
            val i = s.dragging?.takeIf { it in o.taps.indices } ?: return s
            if (!a.p.x.isFinite() || !a.p.y.isFinite()) return s
            // Edge k still runs from point k to the next one, so the edges chosen for the readings stay chosen and a reading stays on its edge.
            s.copy(outline = o.copy(taps = o.taps.toMutableList().also { it[i] = onPicture(o, a.p) }))
        }
        TapAction.EndMove -> if (s.dragging == null) s else s.copy(dragging = null)
        TapAction.DeleteSelected -> {
            val i = s.selected?.takeIf { it in o.taps.indices } ?: return s
            val taps = o.taps.filterIndexed { k, _ -> k != i }
            s.pushed(o.withTaps(taps), if (taps.isEmpty()) null else (i - 1).coerceAtLeast(0))
        }
        TapAction.Undo -> s.undo.lastOrNull()?.let { (prev, sel) -> s.copy(outline = prev, selected = sel, undo = s.undo.dropLast(1), note = null, dragging = null) } ?: s
        TapAction.Clear -> if (o.taps.isEmpty() && o.marks.isEmpty()) s else s.pushed(o.copy(taps = emptyList(), marks = emptyList(), scaleEdge = null, checkEdge = null), null)
        is TapAction.AddMark -> {
            val p = onPicture(o, a.a); val q = onPicture(o, a.b)
            when {
                abs(p.x - q.x) < MIN_MARK_PX || abs(p.y - q.y) < MIN_MARK_PX -> s.copy(note = TapNote.MARK_TOO_SMALL)
                o.marks.size >= TappedOutline.MAX_MARKS -> s.copy(note = TapNote.TOO_MANY_MARKS)
                else -> s.pushed(o.copy(marks = o.marks + OutlineMark(a.kind, OutlinePoint(min(p.x, q.x), min(p.y, q.y)), OutlinePoint(max(p.x, q.x), max(p.y, q.y)))), s.selected)
            }
        }
        is TapAction.DeleteMark -> if (a.index in o.marks.indices) s.pushed(o.copy(marks = o.marks.filterIndexed { k, _ -> k != a.index }), s.selected) else s
    }
}

/**
 * The next edge to offer for a reading on an outline that is not a box, going round the outline and skipping [other] (the edge the
 * other reading is on). The same edge comes back when there is no other choice.
 */
internal fun nextEdge(current: Int, other: Int?, edgeCount: Int): Int {
    if (edgeCount <= 0) return current
    var e = current
    repeat(edgeCount) { e = (e + 1) % edgeCount; if (e != other) return e }
    return current
}

/** The outline with another edge for the first ([first] true) or the second reading. A box has fixed sides and is returned unchanged. */
internal fun withNextEdge(o: TappedOutline, shape: OutlineShape, first: Boolean): TappedOutline {
    val p = shape as? OutlineShape.Polygon ?: return o
    val count = p.vertices.size
    return if (first) o.copy(scaleEdge = nextEdge(p.firstEdge, p.secondEdge, count), checkEdge = p.secondEdge)
    else o.copy(scaleEdge = p.firstEdge, checkEdge = nextEdge(p.secondEdge ?: p.firstEdge, p.firstEdge, count))
}

/**
 * A tap-derived length for display, rounded to half a millimetre: a tap cannot carry more, and display resolution is not accuracy.
 * Never used for a caliper reading, which is shown as it was read.
 */
internal fun estimateText(mm: Double): String {
    val half = Math.round(mm * 2) / 2.0
    return if (half == Math.floor(half)) half.toLong().toString() else half.toString()
}

/** The number a user typed for "how far it stands out", in millimetres; comma or point. Null when blank, not a number, or not above zero. */
internal fun typedMm(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }

/** What the screen where "how far it stands out" is typed does with the text in the field. */
internal enum class TypedOut {
    /** Blank or not a number above zero: nothing can be used. */
    NOTHING,
    /** Below the lower limit or above the hard limit: refused, with the limits said. */
    OUT_OF_RANGE,
    /** Used as typed, no question. */
    USE,
    /** Above the limit that needs a question: used only after "Yes, use it" to the one-line check that it is in millimetres. */
    ASK_UNIT,
}

/** See [TypedOut]. The limits are the generator's ([CaseSketch.protrusionStatus]), so the screen and the export cannot disagree. */
internal fun typedOut(text: String): TypedOut {
    val mm = typedMm(text) ?: return TypedOut.NOTHING
    return when (CaseSketch.protrusionStatus(mm)) {
        ProtrusionStatus.PLAIN -> TypedOut.USE
        ProtrusionStatus.NEEDS_UNIT_CHECK -> TypedOut.ASK_UNIT
        else -> TypedOut.OUT_OF_RANGE
    }
}

/**
 * [o] with [mm] as the typed number of mark [index]. [confirmedMm] is true when the user answered "Yes, use it" to the check that the
 * number is in millimetres. The answer is kept only for a number that needs the check, and a new number never inherits it.
 */
internal fun withTypedOut(o: TappedOutline, index: Int, mm: Double, confirmedMm: Boolean): TappedOutline {
    val checked = confirmedMm && CaseSketch.protrusionStatus(mm) == ProtrusionStatus.NEEDS_UNIT_CHECK
    return o.copy(marks = o.marks.mapIndexed { i, m -> if (i == index) m.copy(protrusionMm = mm, protrusionChecked = checked) else m })
}

/** A limit as text for a sentence: no trailing ".0". */
internal fun limitText(mm: Double): String = mm.toString().removeSuffix(".0")

/** How many lines of the list still need something. */
internal fun openNeeds(needs: List<NeedItem>): Int = needs.count { it.state != NeedState.DONE }

/** Side letter shown on the picture and in the list for the two side readings: text, so colour is not the only channel. */
internal fun sideLetter(kind: NeedKind): String? = when (kind) { NeedKind.FIRST_SIDE -> "A"; NeedKind.SECOND_SIDE -> "B"; else -> null }

/** Which sentence tells the user that the tapped outline was adjusted to the caliper readings. */
internal enum class AdjustmentNoticeKind { STRETCHED, SQUEEZED, BOX }

/** The notice for the "Make the case" screen: the sentence to use and its numbers as text (percent, one decimal). */
internal data class AdjustmentNotice(val kind: AdjustmentNoticeKind, val disagreement: String, val stretch: String?)

/**
 * The notice to show for [a], or null when none is needed (no adjustment record, or a disagreement within the silent limit). One
 * decimal: the numbers come from taps, and more digits would be arithmetic, not accuracy.
 */
internal fun adjustmentNotice(a: OutlineAdjustmentInfo?): AdjustmentNotice? {
    if (a == null || !a.noticeNeeded || !a.disagreementPercent.isFinite()) return null
    fun pct(v: Double) = (Math.round(abs(v) * 10) / 10.0).toString()
    val s = a.stretchPercent?.takeIf { it.isFinite() }
    return if (a.kind == OutlineAdjustmentKind.PER_AXIS && s != null) AdjustmentNotice(if (s >= 0) AdjustmentNoticeKind.STRETCHED else AdjustmentNoticeKind.SQUEEZED, pct(a.disagreementPercent), pct(s))
    else AdjustmentNotice(AdjustmentNoticeKind.BOX, pct(a.disagreementPercent), null)
}

/** The readings "Photograph something" has on the screen: those of [items], and with [unassigned] those that belong to no dimension yet. */
data class PhotoReadingsShown(val items: Set<PlanItemId>, val unassigned: Boolean) {
    companion object { val NONE = PhotoReadingsShown(emptySet(), false) }
}

/**
 * What the screen of [step] shows of the project's readings: the list and the last step all three sizes, an open question
 * ([capturing]) its own, and while that has no reading also those without a dimension, which it offers. Asking how far a feature
 * sticks out shows none. [view] is null while the open project is not the flow's own.
 */
internal fun photoReadingsShown(step: Int, view: OutlineView?, capturing: Int?): PhotoReadingsShown {
    if (view == null || step < PHOTO_STEP_READINGS) return PhotoReadingsShown.NONE
    val need = capturing?.takeIf { step == PHOTO_STEP_READINGS }?.let { view.evaluation.needs.getOrNull(it) }
        ?: return PhotoReadingsShown(setOfNotNull(view.firstItem, view.secondItem, view.heightItem), false)
    val item = when (need.kind) { NeedKind.FIRST_SIDE -> view.firstItem; NeedKind.SECOND_SIDE -> view.secondItem; NeedKind.HEIGHT -> view.heightItem; NeedKind.STANDS_OUT -> null }
    return if (item == null) PhotoReadingsShown.NONE else PhotoReadingsShown(setOf(item), need.state == NeedState.MISSING)
}
