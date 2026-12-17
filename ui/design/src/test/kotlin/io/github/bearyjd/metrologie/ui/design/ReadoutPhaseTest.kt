package io.github.bearyjd.metrologie.ui.design

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReadoutPhaseTest {
    @Test fun liveValueIsNeverAnnounced() = assertFalse(ReadoutPhase.LIVE.announces)

    @Test fun captureAndConfirmAreAnnounced() {
        assertTrue(ReadoutPhase.CAPTURED.announces)
        assertTrue(ReadoutPhase.CONFIRMED.announces)
    }

    @Test fun onlyLiveIsSilent() = assertEquals(listOf(ReadoutPhase.LIVE), ReadoutPhase.values().filter { !it.announces })

    @Test fun liveRegionModeFollowsThePhase() {
        assertEquals(null, ReadoutPhase.LIVE.liveRegionMode)
        assertEquals(androidx.compose.ui.semantics.LiveRegionMode.Polite, ReadoutPhase.CAPTURED.liveRegionMode)
        assertEquals(androidx.compose.ui.semantics.LiveRegionMode.Polite, ReadoutPhase.CONFIRMED.liveRegionMode)
    }

    @Test fun defaultPhaseFollowsConfirmation() {
        assertEquals(ReadoutPhase.CONFIRMED, ReadoutPhase.defaultFor(true))
        assertEquals(ReadoutPhase.CAPTURED, ReadoutPhase.defaultFor(false))
    }
}
