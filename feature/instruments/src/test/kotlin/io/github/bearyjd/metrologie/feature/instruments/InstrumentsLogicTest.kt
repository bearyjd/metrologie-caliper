package io.github.bearyjd.metrologie.feature.instruments

import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.InstrumentCapability
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.session.InstrumentView
import io.github.bearyjd.metrologie.session.LinkView
import io.github.bearyjd.metrologie.session.LiveReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstrumentsLogicTest {
    private fun inst(
        transport: TransportKind = TransportKind.BLE_GATT,
        link: LinkView = LinkView.READY,
        connected: Boolean = true,
        live: LiveReading? = null,
        jaw: ContactMode? = null,
        sim: Boolean = false,
        battery: Int? = 50,
        caps: Set<InstrumentCapability> = setOf(InstrumentCapability.LENGTH_SOURCE, InstrumentCapability.LIVE_STREAM),
    ) = InstrumentView(InstrumentId("i"), "I", "d", transport, connected, link, "", battery, caps, live, jaw, sim)

    @Test fun connectAndDisconnectAreExclusiveByLinkState() {
        assertTrue(canConnect(inst(link = LinkView.IDLE, connected = false)))
        assertTrue(canConnect(inst(link = LinkView.LOST, connected = false)))
        assertFalse(canConnect(inst(link = LinkView.CONNECTING, connected = false)))
        assertTrue(canDisconnect(inst(link = LinkView.CONNECTING, connected = false)))
        assertTrue(canDisconnect(inst()))
        assertFalse(canDisconnect(inst(link = LinkView.IDLE, connected = false)))
        assertFalse(canConnect(inst()))
    }

    @Test fun aTraceNeedsAPresentSourceAndIsSharedOnlyAfterPreview() {
        val idle = TraceUi(listOf(TraceSource("k", "Keyboard")), "k", false, 0, false, emptyList(), 0, {}, {}, {}, {})
        assertTrue(canRecord(idle))
        assertFalse(canShare(idle))
        assertFalse(canRecord(idle.copy(selected = null)))
        assertFalse(canRecord(idle.copy(sources = emptyList())))
        assertFalse(canRecord(idle.copy(recording = true)))
        assertTrue(canShare(idle.copy(preview = listOf("0.00"))))
        assertFalse(canShare(idle.copy(recording = true, preview = listOf("0.00"))))
    }

    @Test fun batteryIsClampedAndLowDetected() {
        assertEquals(100, batteryPercent(inst(battery = 130)))
        assertEquals(0, batteryPercent(inst(battery = -5)))
        assertNull(batteryPercent(inst(battery = null)))
        assertTrue(isLowBattery(inst(battery = 10)))
        assertFalse(isLowBattery(inst(battery = 20)))
        assertFalse(isLowBattery(inst(battery = null)))
    }

    @Test fun streamingShowsLiveValueOnlyWhenOneExists() {
        assertEquals(LiveKind.STREAMING, liveKind(inst(live = LiveReading("1.0", "mm", 0, "s"))))
        assertEquals(LiveKind.WAITING, liveKind(inst()))
        assertEquals(LiveKind.OFFLINE, liveKind(inst(connected = false, link = LinkView.IDLE)))
    }

    @Test fun hidIsButtonOnlyNeverALiveValue() {
        val hid = inst(transport = TransportKind.BLE_HID_KEYS, live = LiveReading("9", "mm", 0, "s"))
        assertEquals(LiveKind.BUTTON_ONLY, liveKind(hid))
        val noStream = inst(caps = setOf(InstrumentCapability.LENGTH_SOURCE, InstrumentCapability.BUTTON_CAPTURE))
        assertEquals(LiveKind.BUTTON_ONLY, liveKind(noStream))
        assertTrue(hasHid(listOf(hid)))
    }

    @Test fun simulatedFilter() {
        val a = inst(sim = true)
        val b = inst(sim = false)
        assertEquals(listOf(b), visibleInstruments(listOf(a, b), false))
        assertEquals(listOf(a, b), visibleInstruments(listOf(a, b), true))
        assertTrue(hasSimulated(listOf(a)))
    }

    @Test fun jawDeclaration() {
        assertEquals(listOf(ContactMode.OUTSIDE, ContactMode.INSIDE, ContactMode.DEPTH, ContactMode.STEP), declarableJaws)
        assertTrue(needsDeclaration(inst()))
        assertFalse(needsDeclaration(inst(jaw = ContactMode.INSIDE)))
        assertFalse(needsDeclaration(inst(connected = false, link = LinkView.IDLE)))
        assertTrue(canDeclare(inst(jaw = ContactMode.INSIDE), ContactMode.OUTSIDE))
        assertFalse(canDeclare(inst(jaw = ContactMode.INSIDE), ContactMode.INSIDE))
        assertFalse(canDeclare(inst(), ContactMode.UNSPECIFIED))
        assertFalse(canDeclare(inst(connected = false, link = LinkView.IDLE), ContactMode.OUTSIDE))
    }
}
