package io.github.bearyjd.metrologie.feature.projects

import io.github.bearyjd.metrologie.core.model.InstrumentCapability
import io.github.bearyjd.metrologie.session.InstrumentView
import io.github.bearyjd.metrologie.session.LinkView

/** Plain logic of the wizard's caliper step (unit tested). Mirrors the connect rules of the Instruments screen. */

internal const val STEP_NAME = 0
internal const val STEP_SIZE = 1
internal const val STEP_CALIPER = 2
internal const val STEP_PHOTO = 3
internal const val STEP_GO = 4
internal const val WIZARD_STEPS = 5

/** A caliper (anything that can supply a length) is connected, so the pairing step has nothing to do. */
internal fun caliperConnected(all: List<InstrumentView>): Boolean =
    all.any { it.connected && InstrumentCapability.LENGTH_SOURCE in it.capabilities }

/** Instruments offered on the pairing step: length sources, connected ones first, then by label. */
internal fun nearbyCalipers(all: List<InstrumentView>): List<InstrumentView> =
    all.filter { InstrumentCapability.LENGTH_SOURCE in it.capabilities }.sortedWith(compareByDescending<InstrumentView> { it.connected }.thenBy { it.label })

internal fun connectable(i: InstrumentView): Boolean = !i.connected && i.link in setOf(LinkView.IDLE, LinkView.LOST, LinkView.CLOSED)

internal fun connecting(i: InstrumentView): Boolean = !i.connected && i.link in setOf(LinkView.CONNECTING, LinkView.BONDING, LinkView.SETTING_UP, LinkView.RECONNECTING)

/** Forward: the caliper step is skipped when a caliper is already connected. */
internal fun nextStep(step: Int, connected: Boolean): Int = when {
    step >= WIZARD_STEPS - 1 -> step
    step == STEP_SIZE && connected -> STEP_PHOTO
    else -> step + 1
}

/** Back: same skip, so Back from the photo step does not land on a step that was never shown. */
internal fun previousStep(step: Int, connected: Boolean): Int = when {
    step <= 0 -> 0
    step == STEP_PHOTO && connected -> STEP_SIZE
    else -> step - 1
}

/** What the single pinned button of the caliper step does. */
internal enum class PairingAction { CONNECT, WAIT, NEXT, NONE }

internal fun pairingAction(all: List<InstrumentView>, selectedId: String?): PairingAction {
    if (caliperConnected(all)) return PairingAction.NEXT
    val sel = nearbyCalipers(all).firstOrNull { it.id.v == selectedId } ?: return PairingAction.NONE
    return when {
        connecting(sel) -> PairingAction.WAIT
        connectable(sel) -> PairingAction.CONNECT
        else -> PairingAction.NONE
    }
}

/** Label of the pinned button on the cut-outs step: Skip until an outline has been found from a photo, then Done. */
internal enum class PhotoButton { SKIP, DONE }

internal fun photoButton(hasSketch: Boolean): PhotoButton = if (hasSketch) PhotoButton.DONE else PhotoButton.SKIP

/**
 * The photo sketch lives only from the photo step to the final step. It survives exactly one move, photo -> go; any other move
 * (Back, or arriving at the photo step again) drops it, because the photo step starts with no picture. Leaving the photo step
 * forward must NOT clear it: the composable is disposed on that move and the sketch is what the wizard hands to onCreate.
 */
internal fun sketchAfterMove(sketch: io.github.bearyjd.metrologie.export.CaseSketch?, from: Int, to: Int): io.github.bearyjd.metrologie.export.CaseSketch? =
    if (from == STEP_PHOTO && to == STEP_GO) sketch else null

/** What the Home caliper pill says. Text is always shown, never colour alone. */
sealed interface CaliperPill {
    /** A length source is connected; [label] is its name; [simulated] keeps the provenance visible. */
    data class Connected(val label: String, val simulated: Boolean = false) : CaliperPill
    /** One is connecting (no connected one yet). */
    data object Connecting : CaliperPill
    /** None connected or connecting. */
    data object NotConnected : CaliperPill
}

fun caliperPill(all: List<InstrumentView>): CaliperPill {
    val calipers = nearbyCalipers(all)
    calipers.firstOrNull { it.connected }?.let { return CaliperPill.Connected(it.label, it.simulated) }
    return if (calipers.any { connecting(it) }) CaliperPill.Connecting else CaliperPill.NotConnected
}
