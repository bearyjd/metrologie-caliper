package io.github.bearyjd.metrologie.feature.guided

import io.github.bearyjd.metrologie.core.model.InstrumentCapability
import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.PlanItemId
import io.github.bearyjd.metrologie.core.model.PlanRole
import io.github.bearyjd.metrologie.core.model.PlanStatus
import io.github.bearyjd.metrologie.session.Attention
import io.github.bearyjd.metrologie.session.CaptureStatus
import io.github.bearyjd.metrologie.session.CaptureId
import io.github.bearyjd.metrologie.session.CaptureView
import io.github.bearyjd.metrologie.session.ConflictView
import io.github.bearyjd.metrologie.session.GuidanceItem
import io.github.bearyjd.metrologie.session.GuidanceState
import io.github.bearyjd.metrologie.session.InstrumentView
import io.github.bearyjd.metrologie.session.LinkView
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.ui.design.AssignChoice
import io.github.bearyjd.metrologie.ui.design.CaptureConfirmModel
import io.github.bearyjd.metrologie.ui.design.DiagramAnchor
import io.github.bearyjd.metrologie.ui.design.DiagramDim
import io.github.bearyjd.metrologie.ui.design.DiagramShape
import io.github.bearyjd.metrologie.ui.design.LiveReadingModel
import io.github.bearyjd.metrologie.ui.design.StatusKind
import io.github.bearyjd.metrologie.ui.design.ValueFormat

/**
 * Pure mapping from [SessionViewState] to what the guided screen draws. Nothing here computes status, DOF or
 * plausibility: it only re-shapes what the session already decided (session/README, contract rule 1).
 */
object GuidedMapping {
    private val plateId = Regex("^plate_rect_holes_(\\d+)x(\\d+)$")

    /** Schematic for a project's template id (concrete ids like `plate_rect_holes_2x2`, or the catalogue id). */
    fun shapeFor(templateId: String?, guidance: GuidanceState?): DiagramShape {
        plateId.matchEntire(templateId.orEmpty())?.let { return DiagramShape.Plate(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
        return when (templateId) {
            "block" -> DiagramShape.Block
            "cylinder" -> DiagramShape.Cylinder
            "plate_rect_holes" -> {
                // Catalogue id without the grid: recover it from the plan's technique ids (`dia_<i>_<j>`).
                val dia = guidance?.allItems().orEmpty().mapNotNull { Regex("^dia_(\\d+)_(\\d+)$").matchEntire(it.techniqueId) }
                DiagramShape.Plate((dia.maxOfOrNull { it.groupValues[1].toInt() } ?: 1) + 1, (dia.maxOfOrNull { it.groupValues[2].toInt() } ?: 1) + 1)
            }
            else -> DiagramShape.Generic
        }
    }

    private val rules: List<Pair<Regex, (MatchResult) -> DiagramAnchor>> = listOf(
        Regex("^len_L(_2)?$") to { _ -> DiagramAnchor.Length },
        Regex("^len_H(_2)?$") to { _ -> DiagramAnchor.Length },
        Regex("^len_W(_2)?$") to { _ -> DiagramAnchor.Width },
        Regex("^len_T(_2)?$") to { _ -> DiagramAnchor.Height },
        Regex("^dia_[abc]$") to { _ -> DiagramAnchor.Diameter },
        Regex("^dia_(\\d+)_(\\d+)$") to { m -> DiagramAnchor.HoleDia(m.groupValues[1].toInt(), m.groupValues[2].toInt()) },
        Regex("^edge_near_x_(\\d+)$") to { m -> DiagramAnchor.EdgeX(m.groupValues[1].toInt(), false) },
        Regex("^edge_far_x_(\\d+)$") to { m -> DiagramAnchor.EdgeX(m.groupValues[1].toInt(), true) },
        Regex("^edge_near_y_(\\d+)$") to { m -> DiagramAnchor.EdgeY(m.groupValues[1].toInt(), false) },
        Regex("^edge_far_y_(\\d+)$") to { m -> DiagramAnchor.EdgeY(m.groupValues[1].toInt(), true) },
        Regex("^pitch_lig_x_(\\d+)_(\\d+)$") to { m -> DiagramAnchor.PitchX(m.groupValues[1].toInt(), m.groupValues[2].toInt(), false) },
        Regex("^pitch_span_x_(\\d+)_(\\d+)$") to { m -> DiagramAnchor.PitchX(m.groupValues[1].toInt(), m.groupValues[2].toInt(), true) },
        Regex("^pitch_lig_y_(\\d+)_(\\d+)$") to { m -> DiagramAnchor.PitchY(m.groupValues[1].toInt(), m.groupValues[2].toInt(), false) },
        Regex("^pitch_span_y_(\\d+)_(\\d+)$") to { m -> DiagramAnchor.PitchY(m.groupValues[1].toInt(), m.groupValues[2].toInt(), true) },
    )

    /** Template technique id to schematic anchor; null for techniques the schematic cannot place (listed as text). */
    fun anchorFor(techniqueId: String): DiagramAnchor? =
        rules.firstNotNullOfOrNull { (re, f) -> re.matchEntire(techniqueId)?.let(f) }

    /** Dimensions to draw. Values are the exact capture text, never re-rounded. */
    fun dims(state: SessionViewState): List<DiagramDim> {
        val g = state.guidance ?: return emptyList()
        val textByItem = state.captures.filter { it.planItemId != null }.associate { it.planItemId!! to it.valueText }
        return g.allItems().mapNotNull { item ->
            val anchor = anchorFor(item.techniqueId) ?: return@mapNotNull null
            val status = StatusKind.of(item.status)
            DiagramDim(anchor, status, if (status == StatusKind.PENDING || status == StatusKind.NEXT) null else textByItem[item.id])
        }
    }

    fun GuidanceState.allItems(): List<GuidanceItem> = listOfNotNull(active) + queue + completed

    /**
     * "Measurement [first] of [second]" for the ask screen (required measurements only). A captured but unconfirmed item does not advance the number,
     * whether it is still active or the user has selected another item.
     */
    fun progress(g: GuidanceState): Pair<Int, Int> {
        // Only the required measurements are counted: repeats, checks and assumption tests are extras that would make the total
        // grow and the number jump while the user is still measuring the dimensions the part needs.
        fun required(i: GuidanceItem) = i.role == PlanRole.REQUIRED
        val total = g.completed.count(::required) + g.queue.count(::required) + if (g.active?.let(::required) == true) 1 else 0
        val done = g.completed.count { required(it) && it.status != PlanStatus.CAPTURED }
        return (done + 1).coerceAtMost(total.coerceAtLeast(1)) to total
    }

    /** True while the active item is not one of the required measurements (a repeat, refinement or check). */
    fun isExtra(g: GuidanceState): Boolean = g.active?.let { it.role != PlanRole.REQUIRED } == true

    /** True when every required measurement is confirmed (none waiting in the queue or for confirmation). */
    fun requiredDone(g: GuidanceState): Boolean {
        val (n, total) = progress(g)
        val doneCount = g.completed.count { it.role == PlanRole.REQUIRED && it.status != PlanStatus.CAPTURED }
        return total > 0 && doneCount >= total && n >= 1
    }

    /** Plain wording for the template's own labels ("length, second position" -> "length (again, at another spot)"). Display only: the template text is hashed. */
    fun plainLabel(label: String, phoneCase: Boolean = false, plate: Boolean = false): String =
        label.replace(Regex("datum (?:edge )?([BC])\\b")) { m ->
            if (plate) "edge " + m.groupValues[1] else if (m.groupValues[1] == "B") "one end" else "one side"
        }.replace(secondPosition, " (again, at another spot)").let { if (phoneCase) it.replace(heightWord, "thickness") else it }
    /** True for the extra "second position" reading of a dimension (the optional check at another spot). */
    fun isSecondPosition(label: String): Boolean = secondPosition.containsMatchIn(label)

    /**
     * Plain wording for datum jargon in the template's instruction and label text ("datum edge B" -> "edge B"). Display only: the
     * template text is hashed. On a plate the edges are named as the diagram letters them (B is the left edge, C the top edge); on
     * other shapes there is no lettered diagram, so the edge is named by what the jaws touch.
     */
    fun plainInstruction(text: String, plate: Boolean): String {
        var t = text.replace(Regex("opposite datum (edge )?([BC])")) {
            if (plate) "opposite edge " + it.groupValues[2] else if (it.groupValues[2] == "B") "opposite the first end" else "opposite the first side"
        }
        t = if (plate) {
            t.replace("datum edge B", "edge B (the left edge on the drawing)").replace("datum edge C", "edge C (the top edge on the drawing)")
        } else {
            t.replace("datum edge B", "one end").replace("datum edge C", "one side")
                .replace(Regex("nearest B\\b"), "nearest that end").replace(Regex("nearest C\\b"), "nearest that side")
        }
        return t.replace(Regex("\\(datum [A-C]\\)"), "").replace(Regex("datum ([A-C])\\b")) {
            when {
                it.groupValues[1] == "A" -> "face A"
                plate -> "edge " + it.groupValues[1]
                it.groupValues[1] == "B" -> "one end"
                else -> "one side"
            }
        }
            .replace(Regex("\\s+([.,])"), "$1").replace("  ", " ").trim()
    }

    private val heightWord = Regex("\\bheight\\b")
    private val secondPosition = Regex(",\\s*second position$")

    /**
     * The instruction without its leading "<jaws>: <label>. " title, which the ask card already shows as headline and jaw
     * line. Falls back to the whole text when it does not have that shape.
     */
    fun shortInstruction(item: GuidanceItem): String {
        val title = Regex("^[^.:]{1,20}: " + Regex.escape(item.label) + "\\. ")
        return title.find(item.instruction)?.let { item.instruction.substring(it.range.last + 1) } ?: item.instruction
    }

    /** A reading named in a conflict, as the user knows it: what was measured and the value taken. */
    data class SuspectReading(val captureId: CaptureId, val label: String, val valueText: String, val valueMm: Double)

    /** The captures behind a suspect-reading conflict (those still in the session's view), in the planner's order. */
    fun suspectReadings(k: ConflictView, captures: List<CaptureView>, phoneCase: Boolean = false, plate: Boolean = false): List<SuspectReading> =
        k.captureIds.mapNotNull { id -> captures.firstOrNull { it.id == id } }
            .map { SuspectReading(it.id, plainLabel(it.itemLabel ?: "reading", phoneCase, plate), it.valueText, it.valueMm) }

    /** How far apart two readings are, formatted like the app's other values; null unless exactly two. */
    fun spreadText(rs: List<SuspectReading>): String? =
        if (rs.size == 2) ValueFormat.mm(kotlin.math.abs(rs[0].valueMm - rs[1].valueMm), 2) else null

    /** The instrument whose live value and jaw declaration the screen shows: connected with a live value first, and one whose link is lost only when no other is connected. */
    fun primaryInstrument(state: SessionViewState): InstrumentView? =
        state.instruments.filter { it.connected && it.link == LinkView.READY }.let { ready -> ready.firstOrNull { it.live != null } ?: ready.firstOrNull() }
            ?: state.instruments.firstOrNull { it.connected && it.live != null }
            ?: state.instruments.firstOrNull { it.connected }
            ?: state.instruments.firstOrNull()

    /** Only a streaming caliper that is ready has a live value. The last press of a keyboard-type one, or a value from before a loss, is none. */
    fun showsLive(i: InstrumentView?): Boolean =
        i != null && i.connected && i.link == LinkView.READY && i.live != null && InstrumentCapability.LIVE_STREAM in i.capabilities

    /** The session captures only a value the caliper streamed, not one it sent on a press. */
    fun canCaptureLive(i: InstrumentView?): Boolean = showsLive(i) && i?.live?.kind == "LIVE"

    fun liveModel(i: InstrumentView?, uncertaintyText: String?): LiveReadingModel =
        LiveReadingModel(
            valueText = i?.live?.text, unit = i?.live?.unit.orEmpty(), instrumentLabel = i?.label.orEmpty(), linkText = i?.linkText.orEmpty(),
            resolutionText = i?.live?.let { ValueFormat.resolutionFromDisplay(it.text, it.unit) }, uncertaintyText = uncertaintyText,
        )

    /** The capture that needs the user now: awaiting confirmation first, then the tray. Null if none. */
    fun pendingCapture(captures: List<CaptureView>): CaptureView? =
        captures.firstOrNull { it.status == CaptureStatus.AWAITING_CONFIRMATION }
            ?: captures.firstOrNull { it.status == CaptureStatus.NEEDS_ASSIGNMENT }

    /**
     * The capture to watch for the green readout: the one waiting for the user now (so a pending-to-confirmed transition is
     * seen), else the newest capture that became CONFIRMED since the screen's [baseline] (confirmed ids at load; typed readings
     * confirm instantly and are never seen pending), else the one already watched.
     */
    fun watchTarget(captures: List<CaptureView>, baseline: Set<CaptureId>, watched: CaptureId?): CaptureId? =
        pendingCapture(captures)?.id
            ?: captures.lastOrNull { it.status == CaptureStatus.CONFIRMED && it.id !in baseline }?.id
            ?: watched

    /** Ids already CONFIRMED when the screen (or project) was first shown: never shown green. */
    fun confirmedBaseline(captures: List<CaptureView>): Set<CaptureId> =
        captures.filter { it.status == CaptureStatus.CONFIRMED }.map { it.id }.toSet()

    /**
     * The capture that was seen waiting for confirmation ([watched]) and is now CONFIRMED, else null: what to show green.
     * Keyed to an observed pending-to-confirmed transition, so an already-confirmed capture (project loaded late, other
     * project, reopened screen) is never shown green.
     */
    fun justConfirmed(captures: List<CaptureView>, watched: CaptureId?): CaptureView? =
        watched?.let { w -> captures.firstOrNull { it.id == w && it.status == CaptureStatus.CONFIRMED } }

    /** The newest confirmed capture bound to the item, or null (offers correct / retake of a confirmed reading). */
    fun confirmedCaptureFor(item: PlanItemId, captures: List<CaptureView>): CaptureView? =
        captures.lastOrNull { it.status == CaptureStatus.CONFIRMED && it.planItemId == item }

    /** String resource for why a capture needs a look, or null. */
    fun attentionRes(a: Attention): Int? = when (a) {
        Attention.NONE -> null
        Attention.CONTESTED -> R.string.capture_attention_contested
        Attention.UNASSIGNED -> R.string.capture_attention_unassigned
        Attention.MODE_MISMATCH -> R.string.capture_attention_mode_mismatch
        Attention.OTHER_CAPTURE_PENDING -> R.string.capture_attention_other_pending
        Attention.INSTRUMENT_MISMATCH -> R.string.capture_attention_instrument_mismatch
        Attention.SUSPICIOUS -> R.string.capture_attention_suspicious
        Attention.IMPLAUSIBLE -> R.string.capture_attention_implausible
        Attention.INSTRUMENT_MODE -> R.string.capture_attention_instrument_mode
    }

    fun jawRes(m: ContactMode): Int = when (m) {
        ContactMode.OUTSIDE -> R.string.jaw_outside
        ContactMode.INSIDE -> R.string.jaw_inside
        ContactMode.DEPTH -> R.string.jaw_depth
        ContactMode.STEP -> R.string.jaw_step
        ContactMode.NOT_APPLICABLE -> R.string.jaw_none
        ContactMode.UNSPECIFIED -> R.string.jaw_unspecified
    }

    fun roleRes(r: PlanRole): Int = when (r) {
        PlanRole.REQUIRED -> R.string.role_required
        PlanRole.REFINEMENT -> R.string.role_refinement
        PlanRole.CHECK -> R.string.role_check
        PlanRole.ASSUMPTION_TEST -> R.string.role_assumption_test
    }

    /** Jaw modes the user can declare. */
    val declarableJaws: List<ContactMode> = listOf(ContactMode.OUTSIDE, ContactMode.INSIDE, ContactMode.DEPTH, ContactMode.STEP)

    /**
     * Model for [io.github.bearyjd.metrologie.ui.design.CaptureConfirmSheet]. [attentionText] is the resolved text of [attentionRes].
     * Rules: the expected value is passed through only when the session supplied it (suspicious / implausible);
     * a tray capture cannot be confirmed before it is assigned; the sigma is shown but flagged as placeholder.
     */
    fun confirmModel(c: CaptureView, attentionText: String?, phoneCase: Boolean = false, plate: Boolean = false): CaptureConfirmModel = CaptureConfirmModel(
        valueText = c.valueText,
        unit = "mm",
        itemLabel = c.itemLabel?.let { plainLabel(it, phoneCase, plate).replaceFirstChar { ch -> ch.uppercase() } },
        attentionText = attentionText,
        expectedText = c.expectedMm?.let { ValueFormat.mm(it, 2) + " mm" },
        sigmaText = if (c.placeholderUncertainty) null else "±" + ValueFormat.mm(2 * c.sigmaMm, 3) + " mm (k = 2)",
        placeholderSigma = c.placeholderUncertainty,
        autoConfirmInMs = c.autoConfirmInMs,
        choices = c.choices.map { AssignChoice(it.id.v, plainLabel(it.label, phoneCase, plate)) },
        canConfirm = c.status == CaptureStatus.AWAITING_CONFIRMATION,
        confirmed = c.status == CaptureStatus.CONFIRMED,
        checkErrorText = c.check?.let { (if (it.errorMm > 0) "+" else "") + ValueFormat.mm(it.errorMm, 3) + " mm" },
    )
}

/** Something the user should feel or hear (haptic, tone, speech). */
sealed interface FeedbackEvent {
    data object Captured : FeedbackEvent
    data object Confirmed : FeedbackEvent
    data object Conflict : FeedbackEvent
    data class NextItem(val spoken: String) : FeedbackEvent
}

/** Pure diff of two consecutive states into feedback events. States with a lower revision are ignored by the caller. */
object FeedbackDiff {
    fun between(prev: SessionViewState?, next: SessionViewState): List<FeedbackEvent> {
        if (prev == null || next.revision <= prev.revision) return emptyList()
        val out = ArrayList<FeedbackEvent>()
        val prevStatus = prev.captures.associate { it.id to it.status }
        val becamePending = next.captures.any { c ->
            (c.status == CaptureStatus.AWAITING_CONFIRMATION || c.status == CaptureStatus.NEEDS_ASSIGNMENT) &&
                prevStatus[c.id].let { it == null || it == CaptureStatus.CONFIRMED }
        }
        val becameConfirmed = next.captures.any { c -> c.status == CaptureStatus.CONFIRMED && prevStatus[c.id] != null && prevStatus[c.id] != CaptureStatus.CONFIRMED }
        val newlyConfirmedNew = next.captures.any { c -> c.status == CaptureStatus.CONFIRMED && prevStatus[c.id] == null }
        if (becamePending) out += FeedbackEvent.Captured
        if (becameConfirmed || newlyConfirmedNew) out += FeedbackEvent.Confirmed
        if ((next.guidance?.conflicts?.size ?: 0) > (prev.guidance?.conflicts?.size ?: 0)) out += FeedbackEvent.Conflict
        val a = next.guidance?.active
        if (a != null && a.id != prev.guidance?.active?.id && a.voice != null) out += FeedbackEvent.NextItem(a.voice!!)
        return out
    }
}
