package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.engine.constraints.Templates
import io.github.bearyjd.metrologie.project.Ledgers
import io.github.bearyjd.metrologie.project.Problem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import okio.FileHandle
import okio.ForwardingFileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem

/** A file system that stops accepting writes right after the first rename onto a path [dieAfterMoving] names, as if the app had died there. */
internal class CrashingFileSystem(val disk: FakeFileSystem = FakeFileSystem().also { it.createDirectories("/".toPath()) }) : ForwardingFileSystem(disk) {
    var dieAfterMoving: (Path) -> Boolean = { false }
    var diedAt: Path? = null
        private set

    private fun alive() { if (diedAt != null) throw IOException("the app is dead") }

    override fun atomicMove(source: Path, target: Path) {
        alive()
        super.atomicMove(source, target)
        if (dieAfterMoving(target)) { diedAt = target; alive() }
    }

    override fun openReadWrite(file: Path, mustCreate: Boolean, mustExist: Boolean): FileHandle { alive(); return super.openReadWrite(file, mustCreate, mustExist) }
    override fun delete(path: Path, mustExist: Boolean) { alive(); super.delete(path, mustExist) }
}

class ProjectIntegrityTest {
    /** A plan or a model snapshot is on disk and the manifest does not list it: the next reading must still be confirmed. */
    @Test fun aSnapshotACrashLeftUnlistedDoesNotBlockTheNextConfirmation() = runTest {
        for (dir in listOf("snapshots/plan", "snapshots/model")) {
            val fs = CrashingFileSystem()
            val rig = Rig(this, fs = fs.disk, sessionFs = fs)
            val pid = rig.createPlate()
            rig.connect()
            rig.measureAndConfirm()
            val item = assertNotNull(rig.guidance.active)
            rig.ok(UserEvent.DeclareJawMode(SIM, item.jaw))
            rig.press(rig.truthFor(item.techniqueId))
            fs.dieAfterMoving = { dir in it.toString() }
            assertFalse(rig.send(UserEvent.ConfirmCapture(rig.pending.single().id)).ok)
            val left = assertNotNull(fs.diedAt)
            val bytes = fs.disk.read(left) { readByteArray() }
            val rel = left.relativeTo(rig.root / pid).toString()
            assertEquals(listOf(rel), rig.reopen(pid).unlistedPaths(dir))

            val next = Rig(this, fs = fs.disk, link = "sim-2")
            next.ok(UserEvent.OpenProject(pid))
            next.connect()
            next.measureAndConfirm()
            next.measureAndConfirm()
            next.ok(UserEvent.CloseProject)
            assertTrue(fs.disk.read(left) { readByteArray() }.contentEquals(bytes), "the file left by the crash is not overwritten")
            assertTrue(next.reopen(pid).blobs().none { it.path == rel }, "nor passed off as a snapshot of another reading")
            assertNoProblemsExceptHistoricSnapshots(next.problems(pid))
        }
    }

    /** Fixed by #144, checked here through a whole session: the measured y margin (9.90) and y pitch (20.05) reach the export. */
    @Test fun aMeasuredPlateExportsItsHoleRowsAsRead() = runTest {
        val rig = Rig(this)
        val pid = rig.createPlate()
        rig.connect()
        var guard = 0
        while (rig.guidance.active != null && guard++ < 40) rig.measureAndConfirm()
        rig.ok(UserEvent.Export())
        val ex = assertNotNull(rig.state.export.last)
        val scad = rig.fs.read(rig.root / pid / ex.directory / ex.files.single { it.path.endsWith(".scad") }.path) { readUtf8() }
        fun value(name: String) = assertNotNull(Regex("(?m)^$name = ([0-9.]+);").find(scad), "$name is not a number in\n$scad").groupValues[1].toDouble()
        assertEquals(9.90, value("ey"), 0.03)
        assertEquals(20.05, value("py"), 0.03)
        assertFalse("ey = ex" in scad)
    }

    // ---- L-bracket: its width names the feature `stock`, which the template does not list

    /** Invented part: what the simulated caliper reads. */
    private val bracket = mapOf("A" to 52.40, "B" to 37.90, "Wd" to 24.60, "t1" to 3.20, "t2" to 4.10)

    private suspend fun Rig.measuredBracket(): String {
        val pid = (ok(UserEvent.CreateProject(NewProjectRequest("Shelf angle", "l_bracket"))) as CommandResult.Done).message!!
        connect()
        repeat(20) {
            val item = guidance.active ?: return pid
            if (state.instruments.first { it.id == SIM }.declaredJaw != item.jaw) ok(UserEvent.DeclareJawMode(SIM, item.jaw))
            press(Templates.byId("l_bracket")!!.technique(item.techniqueId)!!.expr.eval { bracket.getValue(it) })
            ok(UserEvent.ConfirmCapture(pending.single { it.planItemId == item.id }.id))
        }
        error("the bracket is still not measured")
    }

    private fun Rig.featureIds(pid: String) = entries(pid, Ledgers.FEATURES).map { it.entityId }

    @Test fun aMeasuredBracketVerifies() = runTest {
        val rig = Rig(this)
        val pid = rig.measuredBracket()
        rig.ok(UserEvent.CloseProject)
        assertEquals(listOf("leg[1]", "leg[2]", "stock"), rig.featureIds(pid))
        assertNoProblemsExceptHistoricSnapshots(rig.problems(pid))
    }

    /** As saved before the fix: the width reading names `stock` and no record of it exists. */
    @Test fun aBracketSavedWithoutTheRecordGetsItOnceWhenOpened() = runTest {
        val rig = Rig(this)
        val pid = rig.measuredBracket()
        rig.ok(UserEvent.CloseProject)
        val ledger = rig.root / pid / Ledgers.FEATURES.path
        val lines = rig.fs.read(ledger) { readUtf8() }.trimEnd('\n').split('\n')
        assertTrue("\"stock\"" in lines.last())
        val old = lines.dropLast(1).joinToString("") { "$it\n" }
        rig.fs.write(ledger) { writeUtf8(old) }
        rig.reopenForWriting(pid) // brings the manifest checkpoint in line, as that version of the app had left it
        assertTrue(rig.reopen(pid).verify().any { it is Problem.OlderRecordMissing }, "reported, as a warning")
        assertNoProblemsExceptHistoricSnapshots(rig.problems(pid))

        repeat(2) {
            rig.ok(UserEvent.OpenProject(pid))
            rig.ok(UserEvent.CloseProject)
            assertEquals(listOf("leg[1]", "leg[2]", "stock"), rig.featureIds(pid))
        }
        assertTrue(rig.fs.read(ledger) { readUtf8() }.startsWith(old), "nothing stored was rewritten")
        assertNoProblemsExceptHistoricSnapshots(rig.problems(pid))
    }

    /** Opening and closing leaves the features of a project that lacks no record alone. */
    @Test fun openingAProjectAddsNoFeatureThatNoReadingNames() = runTest {
        for (template in listOf("l_bracket", "plate_rect_holes_2x2", "block", "cylinder")) {
            val rig = Rig(this)
            val pid = (rig.ok(UserEvent.CreateProject(NewProjectRequest("Part", template))) as CommandResult.Done).message!!
            val before = rig.entries(pid, Ledgers.FEATURES).map { it.line }
            rig.ok(UserEvent.CloseProject)
            rig.ok(UserEvent.OpenProject(pid))
            rig.ok(UserEvent.CloseProject)
            assertEquals(before, rig.entries(pid, Ledgers.FEATURES).map { it.line }, template)
        }
    }

    private suspend fun Rig.reopenForWriting(pid: String) =
        io.github.bearyjd.metrologie.project.ProjectStore.open(fs, root / pid, io.github.bearyjd.metrologie.project.StoreConfig(testTool, { clock.now() })).close()
}
