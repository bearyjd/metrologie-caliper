package io.github.bearyjd.metrologie.feature.viewfinder

import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.PlanItemId
import io.github.bearyjd.metrologie.core.model.PlanStatus
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.core.model.canBeMeasured
import io.github.bearyjd.metrologie.core.model.isAccepted
import io.github.bearyjd.metrologie.perception.Registration
import io.github.bearyjd.metrologie.perception.RegistrationState
import io.github.bearyjd.metrologie.session.CaptureStatus
import io.github.bearyjd.metrologie.session.CaptureView
import io.github.bearyjd.metrologie.session.GuidanceItem
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.ui.design.StatusKind
import io.github.bearyjd.metrologie.ui.design.Tone

/** What kind of number (if any) an overlay row carries. Never an estimate: priors are not shown on the camera view. */
enum class OverlayValue {
    /** No reading exists for this item. */
    NONE,

    /** A confirmed instrument (or typed) reading: ValueClass MEASURED. */
    MEASURED,

    /** Confirmed, but not from an instrument or typed entry (DATA_MODEL 3.2): never MEASURED. */
    NOT_MEASURED,

    /** A reading bound to the item but not yet confirmed. Not evidence. */
    UNCONFIRMED,

    /** A reading the estimator flags as conflicting. */
    CONFLICTING,
}

/** Said next to a reading whose source is not an instrument or typed entry, whatever its confirmation state. */
enum class SourceNote { SIMULATED, NOT_INSTRUMENT_OR_TYPED }

enum class OverlayRole { ACTIVE, DONE, PENDING_SUMMARY }

data class OverlayRow(
    val role: OverlayRole,
    val itemId: PlanItemId?,
    val label: String,
    val status: PlanStatus?,
    val jaw: ContactMode?,
    /** Contact surfaces to touch (A, B) for the active item. */
    val contacts: List<String>,
    val value: OverlayValue,
    /** Exact capture text in mm (never re-rounded), null when [value] is NONE. */
    val valueText: String?,
    /** For PENDING_SUMMARY: the number of items collapsed into it. */
    val pendingCount: Int = 0,
    /** Null for instrument and typed readings, and when [value] is NONE. */
    val note: SourceNote? = null,
) {
    /** Status chip colour. Green is for confirmed instrument or typed readings only (VIEWFINDER_UX rule G1). */
    val chipTone: Tone
        get() {
            val tone = StatusKind.of(status ?: PlanStatus.PENDING).tone
            return if (tone == Tone.CONFIRMED && note != null) Tone.PENDING else tone
        }
}

/** Why the overlay is or is not positioned on the image. */
enum class PlacementNote {
    /** No registration: the rows are a schematic list over the preview, not drawn at positions on the part. */
    SCHEMATIC_NOT_REGISTERED,

    /** Marker detector is acquiring or lost the board: still not positioned. */
    SCHEMATIC_ACQUIRING,

    /** Registered. Positioning in the image is FUTURE (needs the board-frame annotation ledger, BACKLOG E8-6). */
    REGISTERED_NOT_YET_PROJECTED,
}

data class ViewfinderOverlay(
    val rows: List<OverlayRow>,
    val placement: PlacementNote,
    /** ADR-0001 banner text from the session; non-null while any uncertainty is a PLACEHOLDER. Always shown when present. */
    val banner: String?,
    val projectOpen: Boolean,
)

/**
 * Pure mapping from [SessionViewState] and [Registration] to the camera overlay. Computes no status, no geometry, no
 * accuracy: the session decided those (VIEWFINDER_UX section 1, point 4; D9). Overlay position error is not
 * measurement error and no value here is derived from the image.
 */
object OverlayModel {
    /** Cap on completed rows drawn (VIEWFINDER_UX 3.5: one active, six confirmed, the rest collapsed). */
    const val MAX_DONE = 6

    fun of(state: SessionViewState, registration: Registration): ViewfinderOverlay {
        val placement = placement(registration)
        val g = state.guidance ?: return ViewfinderOverlay(emptyList(), placement, null, projectOpen = false)
        val rows = buildList {
            g.active?.let { add(activeRow(it)) }
            val notWaived = g.completed.filter { it.status != PlanStatus.WAIVED }
            val done = notWaived.takeLast(MAX_DONE)
            done.forEach { add(doneRow(it, state.captures)) }
            val collapsed = g.queue.size + (notWaived.size - done.size)
            if (collapsed > 0) add(OverlayRow(OverlayRole.PENDING_SUMMARY, null, "", null, null, emptyList(), OverlayValue.NONE, null, collapsed))
        }
        return ViewfinderOverlay(rows, placement, g.banner, projectOpen = true)
    }

    fun placement(r: Registration): PlacementNote = when (r.state) {
        RegistrationState.UNREGISTERED -> PlacementNote.SCHEMATIC_NOT_REGISTERED
        RegistrationState.REGISTERED, RegistrationState.BRIDGED -> PlacementNote.REGISTERED_NOT_YET_PROJECTED
        else -> PlacementNote.SCHEMATIC_ACQUIRING
    }

    private fun activeRow(i: GuidanceItem) =
        OverlayRow(OverlayRole.ACTIVE, i.id, i.label, i.status, i.jaw, i.contacts, OverlayValue.NONE, null)

    /**
     * CONFIRMED / CONFLICT rows show the item's determined value (GuidanceItem.value, what the estimator used), with the text
     * and source of the accepted capture it names; equal numbers from other captures are never consulted. CAPTURED rows show
     * the newest capture bound to the item that is not yet confirmed and are labelled UNCONFIRMED. An unconfirmed value is never
     * labelled MEASURED, nor is a confirmed one unless its source can be MEASURED; a simulated or otherwise sourced reading
     * carries a [SourceNote].
     */
    private fun doneRow(i: GuidanceItem, captures: List<CaptureView>): OverlayRow {
        val mine = captures.filter { it.planItemId == i.id && it.status != CaptureStatus.NEEDS_ASSIGNMENT }
        val accepted = mine.filter { it.status == CaptureStatus.CONFIRMED && it.confirmation.isAccepted }
        // The reading shown and its source; the source is null when the value names no accepted capture.
        fun determined(): Pair<String, ValueSource?>? = i.value?.let { v ->
            val capture = captures.firstOrNull { it.measurementId == v.measurementId && it.status == CaptureStatus.CONFIRMED && it.confirmation.isAccepted }
            (capture?.valueText ?: java.math.BigDecimal.valueOf(v.valueMm).toPlainString()) to capture?.source
        }
        val shown: Triple<OverlayValue, String, ValueSource?>? = when (i.status) {
            PlanStatus.CONFIRMED -> determined()?.let { (text, source) ->
                Triple(if (source?.canBeMeasured == true) OverlayValue.MEASURED else OverlayValue.NOT_MEASURED, text, source)
            }
            PlanStatus.CAPTURED -> mine.lastOrNull { it !in accepted }?.let { Triple(OverlayValue.UNCONFIRMED, it.valueText, it.source) }
            PlanStatus.CONFLICT -> determined()?.let { (text, source) -> Triple(OverlayValue.CONFLICTING, text, source) }
            else -> null
        }
        val note = shown?.let { (_, _, source) ->
            when {
                source == ValueSource.SIMULATED -> SourceNote.SIMULATED
                source?.canBeMeasured == true -> null
                else -> SourceNote.NOT_INSTRUMENT_OR_TYPED
            }
        }
        return OverlayRow(OverlayRole.DONE, i.id, i.label, i.status, i.jaw, emptyList(), shown?.first ?: OverlayValue.NONE, shown?.second, note = note)
    }
}

/** Residual display: rounded (not truncated), never shows a gate-failing value as passing, handles missing/non-finite input. */
object ResidualText {
    private fun oneDecimal(x: Double): String {
        val tenths = kotlin.math.round(x * 10).toLong()
        return "${tenths / 10}.${tenths % 10}"
    }

    /** "?" when unknown or non-finite; ">1.5 px" when over the [gatePx] gate; otherwise the value rounded to 0.1 px. */
    fun of(residualPx: Double?, gatePx: Double): String = when {
        residualPx == null || !residualPx.isFinite() || residualPx < 0 -> "?"
        residualPx > gatePx -> ">" + oneDecimal(gatePx) + " px"
        else -> oneDecimal(residualPx) + " px"
    }
}
