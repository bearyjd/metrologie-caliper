package io.github.bearyjd.metrologie.feature.projects

import io.github.bearyjd.metrologie.core.model.InstrumentCapability
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.session.InstrumentView
import io.github.bearyjd.metrologie.session.LinkView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingLogicTest {
    private fun inst(id: String, label: String = id, link: LinkView = LinkView.IDLE, connected: Boolean = false, length: Boolean = true, sim: Boolean = false) =
        InstrumentView(
            InstrumentId(id), label, "d", TransportKind.BLE_GATT, connected, link, "", null,
            if (length) setOf(InstrumentCapability.LENGTH_SOURCE) else emptySet(), null, null, sim,
        )

    @Test fun connectedCaliperSkipsStep() {
        assertFalse(caliperConnected(emptyList()))
        assertFalse(caliperConnected(listOf(inst("a"))))
        assertTrue(caliperConnected(listOf(inst("a"), inst("b", link = LinkView.READY, connected = true))))
        assertFalse(caliperConnected(listOf(inst("c", link = LinkView.READY, connected = true, length = false))))
    }

    @Test fun stepNavigationSkipsAndReturns() {
        assertEquals(STEP_CALIPER, nextStep(STEP_SIZE, connected = false))
        assertEquals(STEP_PHOTO, nextStep(STEP_SIZE, connected = true))
        assertEquals(STEP_PHOTO, nextStep(STEP_CALIPER, connected = true))
        assertEquals(STEP_GO, nextStep(STEP_GO, connected = false))
        assertEquals(STEP_CALIPER, previousStep(STEP_PHOTO, connected = false))
        assertEquals(STEP_SIZE, previousStep(STEP_PHOTO, connected = true))
        assertEquals(0, previousStep(0, connected = true))
    }

    @Test fun listShowsOnlyLengthSourcesConnectedFirst() {
        val l = nearbyCalipers(listOf(inst("z", "Zed"), inst("n", length = false), inst("a", "Alpha", LinkView.READY, true), inst("b", "Beta")))
        assertEquals(listOf("a", "b", "z"), l.map { it.id.v })
    }

    @Test fun actionFollowsSelectionAndLink() {
        val all = listOf(inst("a"), inst("b", link = LinkView.CONNECTING), inst("c", link = LinkView.LOST))
        assertEquals(PairingAction.NONE, pairingAction(all, null))
        assertEquals(PairingAction.NONE, pairingAction(all, "missing"))
        assertEquals(PairingAction.CONNECT, pairingAction(all, "a"))
        assertEquals(PairingAction.WAIT, pairingAction(all, "b"))
        assertEquals(PairingAction.CONNECT, pairingAction(all, "c"))
        assertEquals(PairingAction.NEXT, pairingAction(all + inst("d", link = LinkView.READY, connected = true), "a"))
    }

    @Test fun photoButtonSaysSkipUntilAnOutlineExists() {
        assertEquals(PhotoButton.SKIP, photoButton(false))
        assertEquals(PhotoButton.DONE, photoButton(true))
    }

    @Test fun photoStepIsSkippableBothWaysAndNeverLeavesTheWizard() {
        assertEquals(STEP_GO, nextStep(STEP_PHOTO, false))
        assertEquals(STEP_GO, nextStep(STEP_PHOTO, true))
        assertEquals(STEP_CALIPER, previousStep(STEP_PHOTO, false))
        assertEquals(STEP_SIZE, previousStep(STEP_PHOTO, true))
    }

    @Test fun pillKeepsTheSimulatedMarker() {
        assertEquals(CaliperPill.Connected("S", true), caliperPill(listOf(inst("s", "S", LinkView.READY, true, sim = true))))
    }

    @Test fun pillShowsConnectedThenConnectingThenNone() {
        assertEquals(CaliperPill.NotConnected, caliperPill(emptyList()))
        assertEquals(CaliperPill.NotConnected, caliperPill(listOf(inst("a"), inst("n", link = LinkView.CONNECTING, length = false))))
        assertEquals(CaliperPill.Connecting, caliperPill(listOf(inst("a"), inst("b", link = LinkView.BONDING))))
        assertEquals(CaliperPill.Connected("Bee"), caliperPill(listOf(inst("a", link = LinkView.CONNECTING), inst("b", "Bee", LinkView.READY, true))))
        // a connected non-length instrument does not count
        assertEquals(CaliperPill.NotConnected, caliperPill(listOf(inst("c", link = LinkView.READY, connected = true, length = false))))
    }
}
