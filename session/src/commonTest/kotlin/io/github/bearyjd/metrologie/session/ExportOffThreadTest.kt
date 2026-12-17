package io.github.bearyjd.metrologie.session

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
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

    /** Holds the first progress report of an export (on the work thread) until [release]; later exports pass straight through. */
    private class Gate {
        val reached = java.util.concurrent.CountDownLatch(1)
        private val open = java.util.concurrent.CountDownLatch(1)
        private val first = java.util.concurrent.atomic.AtomicBoolean(true)
        val hook: (Float) -> Unit = { _ ->
            if (first.compareAndSet(true, false)) {
                reached.countDown()
                check(open.await(60, java.util.concurrent.TimeUnit.SECONDS)) { "gate never released" }
            }
        }
        fun release() = open.countDown()
        suspend fun awaitReached() = withContext(Dispatchers.Default) { check(reached.await(60, java.util.concurrent.TimeUnit.SECONDS)) { "export never started" } }
    }

    private suspend fun Rig.awaitIdle() = withContext(Dispatchers.Default) {
        val t0 = System.nanoTime()
        while (state.export.running && System.nanoTime() - t0 < 60_000_000_000L) Thread.sleep(2)
    }

    @Test fun cancelStopsARunningExportAndLeavesTheSessionUsable() = runTest {
        val gate = Gate()
        val rig = Rig(this, workDispatcher = Dispatchers.Default, onExportProgress = gate.hook)
        rig.measured()
        val pending = async { rig.session.send(UserEvent.Export()) }
        rig.run()
        gate.awaitReached()   // the export is certainly mid-generation, before storing
        assertTrue(rig.state.export.running)
        assertTrue(rig.session.send(UserEvent.CancelExport).ok)
        gate.release()
        val r = pending.await()
        assertFalse(r.ok, "cancelled export is not Done: $r")
        assertFalse(rig.state.export.running)
        assertEquals(null, rig.state.export.last, "nothing stored for a cancelled export")
        // still usable: a fresh export works
        assertTrue(rig.send(UserEvent.Export()).ok)
        assertNotNull(rig.state.export.last)
    }

    @Test fun leavingTheScreenDoesNotOrphanTheExportSoCancelAndTheGuardStillWork() = runTest {
        val gate = Gate()
        val rig = Rig(this, workDispatcher = Dispatchers.Default, onExportProgress = gate.hook)
        rig.measured()
        val caller = async { rig.session.send(UserEvent.Export()) }
        rig.run()
        gate.awaitReached()
        caller.cancel()   // rotation / back: the caller goes away, the export keeps running
        assertTrue(rig.state.export.running, "the export outlives its caller")
        val second = rig.session.send(UserEvent.Export())
        assertFalse(second.ok, "a second export while one runs is refused: $second")
        assertTrue(rig.session.send(UserEvent.CancelExport).ok, "Cancel reaches the orphan-proof export")
        gate.release()
        rig.awaitIdle()
        assertFalse(rig.state.export.running, "the export ended")
        assertEquals(null, rig.state.export.last, "cancelled: nothing stored")
        assertTrue(rig.send(UserEvent.Export()).ok, "usable afterwards")
    }

    @Test fun anExportWhoseCallerLeftStillCompletesAndStores() = runTest {
        val gate = Gate()
        val rig = Rig(this, workDispatcher = Dispatchers.Default, onExportProgress = gate.hook)
        rig.measured()
        val caller = async { rig.session.send(UserEvent.Export()) }
        rig.run()
        gate.awaitReached()
        caller.cancel()
        gate.release()
        rig.awaitIdle()
        rig.run()
        assertFalse(rig.state.export.running)
        assertNotNull(rig.state.export.last, "the export finished and stored although its caller left")
    }

    @Test fun theStageNamesSimplifyingAndCancelStillWorksDuringIt() = runTest {
        val reached = java.util.concurrent.CountDownLatch(1)
        val open = java.util.concurrent.CountDownLatch(1)
        val held = java.util.concurrent.atomic.AtomicBoolean(false)
        val seenSimplify = java.util.concurrent.atomic.AtomicBoolean(false)
        val early = java.util.Collections.synchronizedList(ArrayList<ExportStage>())
        lateinit var rig: Rig
        val hook: (Float) -> Unit = { p ->
            if (p < 0.4f) early += rig.state.export.stage
            // The session publishes a callback's stage AFTER this hook returns. Hold only on a later callback than the first one past the start of
            // simplification, so the stage of that earlier callback (SIMPLIFYING) is already published when the assertions run.
            val first = p > io.github.bearyjd.metrologie.export.CaseMesh.SIMPLIFY_START && seenSimplify.compareAndSet(false, true)
            if (!first && seenSimplify.get() && p > io.github.bearyjd.metrologie.export.CaseMesh.SIMPLIFY_START + 0.02f && held.compareAndSet(false, true)) {
                reached.countDown()
                check(open.await(60, java.util.concurrent.TimeUnit.SECONDS)) { "never released" }
            }
        }
        rig = Rig(this, workDispatcher = Dispatchers.Default, onExportProgress = hook)
        rig.measured()
        val pending = async { rig.session.send(UserEvent.Export()) }
        rig.run()
        withContext(Dispatchers.Default) { check(reached.await(60, java.util.concurrent.TimeUnit.SECONDS)) { "simplification never reported" } }
        assertTrue(rig.state.export.running)
        assertEquals(ExportStage.SIMPLIFYING, rig.state.export.stage, "progress ${rig.state.export.progress}")
        assertTrue(rig.state.export.progress > io.github.bearyjd.metrologie.export.CaseMesh.SIMPLIFY_START)
        assertTrue(early.isNotEmpty() && early.all { it == ExportStage.MAKING }, "sampling shows MAKING: $early")
        assertTrue(rig.session.send(UserEvent.CancelExport).ok)
        open.countDown()
        assertFalse(pending.await().ok)
        assertFalse(rig.state.export.running)
        assertEquals(ExportStage.MAKING, rig.state.export.stage, "stage is reset")
        assertEquals(null, rig.state.export.last)
    }

    @Test fun aReopenedFinishedProjectIsStillReadyToExport() = runTest {
        val rig = Rig(this)
        rig.measured()
        assertTrue(rig.state.export.readiness.canExport, rig.state.export.readiness.toString())
        val id = rig.state.project!!.id
        rig.ok(UserEvent.CloseProject)
        rig.ok(UserEvent.OpenProject(id))
        assertTrue(rig.state.export.readiness.canExport, "readiness was reset by opening: ${rig.state.export.readiness}")
    }
}
