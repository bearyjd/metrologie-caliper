package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.project.ZipArchiveCodec
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import okio.Sink
import okio.fakefilesystem.FakeFileSystem

/** A file system whose writes can be switched to fail like a full disk. */
private class FlakyFileSystem(delegate: FileSystem) : ForwardingFileSystem(delegate) {
    @Volatile var failWrites = false
    private fun check() { if (failWrites) throw IOException("No space left on device") }
    override fun sink(file: Path, mustCreate: Boolean): Sink { check(); return super.sink(file, mustCreate) }
    override fun appendingSink(file: Path, mustExist: Boolean): Sink { check(); return super.appendingSink(file, mustExist) }
    override fun openReadWrite(file: Path, mustCreate: Boolean, mustExist: Boolean): okio.FileHandle { check(); return super.openReadWrite(file, mustCreate, mustExist) }
    override fun atomicMove(source: Path, target: Path) { check(); super.atomicMove(source, target) }
}

class CommandFailureTest {
    @Test
    fun corruptArchiveImportIsRejectedAndSessionStaysUsable() = runTest {
        val rig = Rig(this, codec = ZipArchiveCodec)
        val bad = "/in/corrupt.metrologie".toPath()
        rig.fs.createDirectories(bad.parent!!)
        rig.fs.write(bad) { writeUtf8("this is not a zip archive at all") }

        val r = rig.send(UserEvent.ImportPackage(bad))
        assertIs<CommandResult.Rejected>(r)

        val pid = rig.createPlate()
        assertTrue(rig.state.projects.any { it.id == pid })
    }

    @Test
    fun diskFullDuringCaptureIsANoticeNotACrash() = runTest {
        val fs = FakeFileSystem().also { it.createDirectories("/".toPath()) }
        val flaky = FlakyFileSystem(fs)
        val rig = Rig(this, fs = fs, sessionFs = flaky)
        rig.createPlate()
        rig.connect()
        val before = rig.state.notices.size
        flaky.failWrites = true
        rig.press(10.0)
        rig.run()
        assertTrue(rig.state.notices.size > before, "a Notice reports the failure")
        assertTrue(rig.state.notices.any { it.level == NoticeLevel.ERROR })

        flaky.failWrites = false
        val r = rig.send(UserEvent.RefreshProjects)
        assertTrue(r.ok, "session still answers commands: $r")
    }

    @Test
    fun failingCommandIsRejectedWithNotice() = runTest {
        val fs = FakeFileSystem().also { it.createDirectories("/".toPath()) }
        val flaky = FlakyFileSystem(fs)
        val rig = Rig(this, fs = fs, sessionFs = flaky)
        flaky.failWrites = true
        val r = rig.send(UserEvent.CreateProject(NewProjectRequest("Bracket plate", "plate_rect_holes", mapOf("nx" to 2, "ny" to 2))))
        assertFalse(r.ok)
        assertTrue(rig.state.notices.any { it.level == NoticeLevel.ERROR })
        flaky.failWrites = false
        rig.createPlate()
    }
}
