package io.github.bearyjd.metrologie.drivers.android

import io.github.bearyjd.metrologie.drivers.api.BackoffPolicy
import io.github.bearyjd.metrologie.drivers.api.LinkState
import io.github.bearyjd.metrologie.drivers.api.ReconnectLoop
import io.github.bearyjd.metrologie.drivers.api.SetupPlan
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class RestartGateTest {
    private val plan = SetupPlan()
    private val lost = LinkState.Lost("x")

    @Test fun notOpenedNeverRestarts() {
        assertNull(RestartGate().planForRestart(lost, supervisorActive = false))
    }

    @Test fun restartsAfterFailedInitialOpenAndKeepsPlan() {
        val g = RestartGate()
        g.onOpen(plan)   // open failed: the transport sets Lost and drops the supervisor
        assertSame(plan, g.planForRestart(lost, supervisorActive = false))
    }

    @Test fun restartsAfterNeverConnectedGiveUp() {
        val g = RestartGate()
        g.onOpen(plan)
        assertSame(plan, g.planForRestart(LinkState.Lost("gave up after 20 attempts"), supervisorActive = false))
    }

    @Test fun neverWhileActiveOrNotLost() {
        val g = RestartGate()
        g.onOpen(plan)
        assertNull(g.planForRestart(lost, supervisorActive = true))
        assertNull(g.planForRestart(LinkState.Ready, supervisorActive = false))
        assertNull(g.planForRestart(LinkState.Reconnecting(1, 10), supervisorActive = false))
    }

    @Test fun neverAfterTerminalOrClose() {
        val t = RestartGate(); t.onOpen(plan); t.onTerminal()
        assertNull(t.planForRestart(lost, false))
        val c = RestartGate(); c.onOpen(plan); c.onClose()
        assertNull(c.planForRestart(lost, false))
    }

    @Test fun explicitReopenClearsTerminalAndClosed() {
        val g = RestartGate(); g.onOpen(plan); g.onTerminal(); g.onClose()
        g.onOpen(plan)
        assertSame(plan, g.planForRestart(lost, false))
    }

    @Test fun backgroundedEstablishedLoopParksWithoutGrowingAttempts() = runTest {
        val fg = ForegroundGate(initial = false)
        val states = mutableListOf<LinkState>()
        var connects = 0
        val job = launch {
            ReconnectLoop(BackoffPolicy(100, 2.0, 1000), wait = { d -> fg.awaitForeground(); delay(d) }, retryForeverOnceEstablished = true)
                .run({ states += it }, established = true) { _ -> connects++; throw IllegalStateException("gone") }
        }
        advanceUntilIdle()
        assertEquals(1, connects, "no retry while backgrounded")
        assertEquals(1, states.filterIsInstance<LinkState.Reconnecting>().size)
        fg.set(true)
        advanceTimeBy(5_000)
        assertTrue(connects > 1, "retries resume on foreground")
        job.cancel()
    }
}
