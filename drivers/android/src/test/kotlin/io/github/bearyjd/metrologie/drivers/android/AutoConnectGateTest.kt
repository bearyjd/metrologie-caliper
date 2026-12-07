package io.github.bearyjd.metrologie.drivers.android

import io.github.bearyjd.metrologie.drivers.api.LinkState
import org.junit.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AutoConnectGateTest {
    @Test fun autoConnectOnlyAfterConsecutiveFailuresAndResetsOnReady() {
        val g = AutoConnectGate(3)
        assertFalse(g.autoConnect())
        for (a in 1..3) g.onState(LinkState.Reconnecting(a, 100))
        assertTrue(g.autoConnect())
        g.onState(LinkState.Ready)
        assertFalse(g.autoConnect(), "a successful link must reset the streak")
        g.onState(LinkState.Reconnecting(1, 100))
        assertFalse(g.autoConnect())
    }
}
