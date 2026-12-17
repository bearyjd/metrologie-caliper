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

    @Test fun touchTargetsMeetTheMinimum() {
        assertTrue(Touch.min.value >= 48f)
        assertTrue(Touch.primary.value >= 56f)
    }
}
