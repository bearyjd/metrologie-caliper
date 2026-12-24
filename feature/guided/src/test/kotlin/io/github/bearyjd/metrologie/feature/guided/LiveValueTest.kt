package io.github.bearyjd.metrologie.feature.guided

import io.github.bearyjd.metrologie.core.model.InstrumentCapability
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.session.InstrumentView
import io.github.bearyjd.metrologie.session.LinkView
import io.github.bearyjd.metrologie.session.LiveReading
import io.github.bearyjd.metrologie.session.SessionViewState
import org.junit.Assert.assertEquals
import org.junit.Test

/** When Measure shows a live value and offers to capture it. */
class LiveValueTest {
    private fun inst(streams: Boolean = true, kind: String? = "LIVE", link: LinkView = LinkView.READY, connected: Boolean = true) = InstrumentView(
        InstrumentId("i"), "i", "d", if (streams) TransportKind.BLE_GATT else TransportKind.BLE_HID_KEYS, connected, link, "", null,
        setOf(InstrumentCapability.LENGTH_SOURCE, if (streams) InstrumentCapability.LIVE_STREAM else InstrumentCapability.BUTTON_CAPTURE),
        kind?.let { LiveReading("25.00", "mm", 0, it) }, null, false,
    )

    private fun check(shown: Boolean, capture: Boolean, i: InstrumentView?) =
        assertEquals("$i", shown to capture, GuidedMapping.showsLive(i) to GuidedMapping.canCaptureLive(i))

    @Test fun onlyAReadyStreamingCaliperHasALiveValue() {
        check(shown = true, capture = true, inst())
        check(shown = true, capture = false, inst(kind = "BUTTON"))
        check(shown = false, capture = false, inst(streams = false, kind = "BUTTON"))
        check(shown = false, capture = false, inst(kind = null))
        for (l in LinkView.entries - LinkView.READY) check(shown = false, capture = false, inst(link = l))
        check(shown = false, capture = false, inst(connected = false))
        check(shown = false, capture = false, null)
    }

    @Test fun theLastPressOfAKeyboardDoesNotHideALiveValue() {
        val keyboard = inst(streams = false, kind = "BUTTON"); val streaming = inst()
        for (all in listOf(listOf(keyboard, streaming), listOf(streaming, keyboard)))
            assertEquals(streaming, GuidedMapping.primaryInstrument(SessionViewState.EMPTY.copy(instruments = all)))
    }
}
