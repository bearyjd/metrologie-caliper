package io.github.bearyjd.metrologie

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BluetoothBannerVisibilityTest {
    @Test fun onlyTheCaliperScreenShowsTheBanner() {
        assertTrue(showsBluetoothBanner(Dest.INSTRUMENTS))
        assertEquals(listOf(Dest.INSTRUMENTS), Dest.entries.filter { showsBluetoothBanner(it) })
    }

    @Test fun homeSettingsMeasureAndResultStayQuiet() {
        listOf(Dest.HOME, Dest.SETTINGS, Dest.PROJECTS, Dest.GUIDED, Dest.RESULT, Dest.EXPORT, Dest.CAMERA, Dest.COMPARE).forEach { assertFalse(showsBluetoothBanner(it), "$it") }
    }
}
