package io.github.bearyjd.metrologie.feature.projects

import io.github.bearyjd.metrologie.core.model.InstrumentCapability
import io.github.bearyjd.metrologie.session.InstrumentView
import io.github.bearyjd.metrologie.session.LinkView

/** Plain logic of the wizard's caliper step and the pairing sheet (unit tested). Unlike the Instruments screen, a lost instrument can be connected again without Disconnect. */

internal const val STEP_NAME = 0
internal const val STEP_SIZE = 1
internal const val STEP_CALIPER = 2
internal const val STEP_PHOTO = 3
internal const val STEP_GO = 4
internal const val WIZARD_STEPS = 5

/** [InstrumentView.connected] says only that the user connected it and has not disconnected it; whether it can send a reading is its link. */
internal fun usable(i: InstrumentView): Boolean = i.connected && i.link == LinkView.READY

/** A caliper (anything that can supply a length) is connected, so the pairing step has nothing to do. */
internal fun caliperConnected(all: List<InstrumentView>): Boolean =
    all.any { usable(it) && InstrumentCapability.LENGTH_SOURCE in it.capabilities }

/** Offers that can never give a reading: an unknown Bluetooth device (inspector only), and the entry that stands for "no keyboard present". */
private fun noCaliper(i: InstrumentView): Boolean = i.driverId == "ble-inspector" || i.id.v == "hid-keyboard"

/**
 * Instruments offered on the pairing step: length sources, connected ones first, then by label. What an instrument can do is known
 * only once it has been connected, so one without capabilities is listed too; otherwise none could be picked to connect.
 */
internal fun nearbyCalipers(all: List<InstrumentView>): List<InstrumentView> =
    all.filter { !noCaliper(it) && (it.capabilities.isEmpty() || InstrumentCapability.LENGTH_SOURCE in it.capabilities) }.sortedWith(compareByDescending<InstrumentView> { usable(it) }.thenBy { it.label })

/** Not connected, or its link ended: the session then starts a new connection. */
internal fun connectable(i: InstrumentView): Boolean = i.link in setOf(LinkView.LOST, LinkView.CLOSED) || (!i.connected && i.link == LinkView.IDLE)

internal fun connecting(i: InstrumentView): Boolean = !usable(i) && !connectable(i)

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

/** What the Home caliper pill says. Text is always shown, never colour alone. */
sealed interface CaliperPill {
    /** A length source is connected; [label] is its name; [simulated] keeps the provenance visible. */
    data class Connected(val label: String, val simulated: Boolean = false) : CaliperPill
    /** One is connecting (no connected one yet). */
    data object Connecting : CaliperPill
    /** None connected or connecting; also when the link of the one that was connected is lost. */
    data object NotConnected : CaliperPill
}

fun caliperPill(all: List<InstrumentView>): CaliperPill {
    val calipers = nearbyCalipers(all)
    calipers.firstOrNull(::usable)?.let { return CaliperPill.Connected(it.label, it.simulated) }
    return if (calipers.any { connecting(it) }) CaliperPill.Connecting else CaliperPill.NotConnected
}
