package io.github.bearyjd.metrologie.feature.instruments

import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.InstrumentCapability
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.session.InstrumentView
import io.github.bearyjd.metrologie.session.LinkView

/** Plain logic of the instruments screen (unit tested). */

/** Jaw modes the user can declare. The instrument cannot report its jaw mode, so the user must. */
internal val declarableJaws: List<ContactMode> = listOf(ContactMode.OUTSIDE, ContactMode.INSIDE, ContactMode.DEPTH, ContactMode.STEP)

internal fun canConnect(i: InstrumentView): Boolean = !i.connected && i.link in setOf(LinkView.IDLE, LinkView.LOST, LinkView.CLOSED)

internal fun canDisconnect(i: InstrumentView): Boolean = i.connected || i.link in setOf(LinkView.CONNECTING, LinkView.BONDING, LinkView.SETTING_UP, LinkView.RECONNECTING)

internal fun canRecord(t: TraceUi): Boolean = !t.recording && t.sources.any { it.key == t.selected }

/** Only what has been previewed can be shared. */
internal fun canShare(t: TraceUi): Boolean = !t.recording && t.preview.isNotEmpty()

/** Battery as 0..100, or null when the instrument does not report it. */
internal fun batteryPercent(i: InstrumentView): Int? = i.battery?.coerceIn(0, 100)

internal const val LOW_BATTERY_PERCENT = 20

internal fun isLowBattery(i: InstrumentView): Boolean = batteryPercent(i)?.let { it < LOW_BATTERY_PERCENT } ?: false

internal fun isHid(i: InstrumentView): Boolean = i.transport == TransportKind.BLE_HID_KEYS

/** What the live area of an instrument shows. A live value is never a capture. */
internal enum class LiveKind {
    /** Value shown, labelled "live value, not a capture". */
    STREAMING,

    /** Streaming instrument that has not delivered a value (yet). */
    WAITING,

    /** Delivers one value per button press: no live widget at all (absent, not zero). */
    BUTTON_ONLY,

    /** Not connected: nothing to show. */
    OFFLINE,
}

internal fun liveKind(i: InstrumentView): LiveKind = when {
    isHid(i) || InstrumentCapability.LIVE_STREAM !in i.capabilities -> if (i.connected || i.link == LinkView.READY) LiveKind.BUTTON_ONLY else LiveKind.OFFLINE
    !i.connected -> LiveKind.OFFLINE
    i.live != null -> LiveKind.STREAMING
    else -> LiveKind.WAITING
}

/** Whether the simulator filter hides this instrument. */
internal fun visibleInstruments(all: List<InstrumentView>, showSimulated: Boolean): List<InstrumentView> =
    if (showSimulated) all else all.filter { !it.simulated }

internal fun hasSimulated(all: List<InstrumentView>): Boolean = all.any { it.simulated }

internal fun hasHid(all: List<InstrumentView>): Boolean = all.any(::isHid)

/** Can the user's jaw declaration be sent? Only for a connected instrument and a real mode. */
internal fun canDeclare(i: InstrumentView, mode: ContactMode): Boolean = i.connected && mode in declarableJaws && i.declaredJaw != mode

/** Instruments the user still has to declare a jaw mode for (connected, nothing declared). */
internal fun needsDeclaration(i: InstrumentView): Boolean =
    i.connected && i.declaredJaw == null && InstrumentCapability.LENGTH_SOURCE in i.capabilities
