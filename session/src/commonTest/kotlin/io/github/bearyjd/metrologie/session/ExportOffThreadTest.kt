package io.github.bearyjd.metrologie.session

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The export (the slow case mesh) runs on the session's work dispatcher, not the caller's thread; it can be cancelled. */
class ExportOffThreadTest {
    /** Runs everything on one named thread and records that it was used. */
    private class Named : CoroutineDispatcher() {
        @Volatile var used = 0
        @Volatile var threads = emptySet<String>()
        private val ex = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "export-work-test").apply { isDaemon = true } }
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            used++
            ex.execute { threads = threads + Thread.currentThread().name; block.run() }
        }
    }

    private suspend fun Rig.measured() {
        ok(UserEvent.CreateProject(NewProjectRequest("Phone case", "block")))
        connect()
        var guard = 0
        while (state.guidance!!.status == io.github.bearyjd.metrologie.core.model.ModelStatus.UNDER_CONSTRAINED && guard++ < 20) {
            val item = assertNotNull(guidance.active)
            if (state.instruments.first { it.id == SIM }.declaredJaw != item.jaw) ok(UserEvent.DeclareJawMode(SIM, item.jaw))
            press(when { item.label.startsWith("length") -> 150.0; item.label.startsWith("width") -> 72.0; else -> 8.0 })
            ok(UserEvent.ConfirmCapture(pending.single { it.planItemId == item.id }.id))
        }
    }

    @Test fun exportRunsOnTheWorkDispatcherNotTheCallingThread() = runTest {
        val work = Named()
        val rig = Rig(this, workDispatcher = work)
        rig.measured()
        val caller = Thread.currentThread().name
        val r = rig.send(UserEvent.Export())
        assertTrue(r.ok, r.toString())
        assertTrue(work.used > 0, "the export was dispatched to the work dispatcher")
        assertTrue("export-work-test" in work.threads && caller !in work.threads, "ran on ${work.threads}, caller $caller")
        assertFalse(rig.state.export.running, "running flag is cleared afterwards")
        assertNotNull(rig.state.export.last)
    }

    @Test fun cancelStopsARunningExportAndLeavesTheSessionUsable() = runTest {
        val rig = Rig(this, workDispatcher = Dispatchers.Default)
        rig.measured()
        val pending = async { rig.session.send(UserEvent.Export()) }
        // wait (real time) until the worker reports it is running, then cancel
        val t0 = System.nanoTime()
        while (!rig.state.export.running && System.nanoTime() - t0 < 20_000_000_000L && !pending.isCompleted) { Thread.sleep(2); rig.run() }
        if (rig.state.export.running) {
            rig.session.send(UserEvent.CancelExport)
            val r = pending.await()
            assertFalse(r.ok, "cancelled export is not Done: $r")
            assertFalse(rig.state.export.running)
            assertEquals(null, rig.state.export.last, "nothing stored for a cancelled export")
        } else pending.await()   // finished before we could cancel (very fast machine): nothing to assert
        // still usable: a fresh export works
        assertTrue(rig.send(UserEvent.Export()).ok)
    }

    @Test fun leavingTheScreenDoesNotOrphanTheExportSoCancelAndTheGuardStillWork() = runTest {
        val rig = Rig(this, workDispatcher = Dispatchers.Default)
        rig.measured()
        val caller = async { rig.session.send(UserEvent.Export()) }
        val t0 = System.nanoTime()
        while (!rig.state.export.running && System.nanoTime() - t0 < 20_000_000_000L && !caller.isCompleted) { Thread.sleep(2); rig.run() }
        if (rig.state.export.running) {
            caller.cancel()   // rotation / back: the caller goes away, the export keeps running
            if (rig.state.export.running) {
                val second = rig.session.send(UserEvent.Export())
                assertFalse(second.ok, "a second export while one runs is refused: $second")
                rig.session.send(UserEvent.CancelExport)   // reaches the still-running export (or is refused once it is storing)
            }
            val t1 = System.nanoTime()
            while (rig.state.export.running && System.nanoTime() - t1 < 60_000_000_000L) { Thread.sleep(5); rig.run() }
            assertFalse(rig.state.export.running, "the export ended")
        } else caller.await()
        assertTrue(rig.send(UserEvent.Export()).ok, "usable afterwards")
    }
}
