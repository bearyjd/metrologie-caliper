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
    @Volatile var message = "No space left on device"
    /** Appends a changing number to every failure, as a path or byte count would. */
    @Volatile var varying = false
    private var n = 0
    private fun check() { if (failWrites) throw IOException(if (varying) "$message (${n++})" else message) }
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
    fun persistentCollectorFailureIsDeduplicatedAndRateLimited() = runTest {
        val fs = FakeFileSystem().also { it.createDirectories("/".toPath()) }
        val flaky = FlakyFileSystem(fs)
        val rig = Rig(this, fs = fs, sessionFs = flaky)
        rig.createPlate()
        rig.connect()
        flaky.failWrites = true
        val rev0 = rig.state.revision
        repeat(1000) { rig.press(10.0 + it * 0.01, gapMs = 10) }
        val errors = rig.state.notices.filter { it.level == NoticeLevel.ERROR }
        assertTrue(rig.state.notices.size <= rig.options.maxNotices, "rolling list stays bounded: ${rig.state.notices.size}")
        assertTrue(errors.size <= 3, "identical failures collapse: ${errors.map { it.text }}")
        assertTrue(errors.any { "repeated" in it.text }, "the repeat count is shown: ${errors.map { it.text }}")
        val publishes = rig.state.revision - rev0
        assertTrue(publishes < 100, "publishes are rate limited, was $publishes for 1000 failing events")

        // a different error still surfaces as its own notice
        flaky.message = "Input/output error"
        rig.press(99.0, gapMs = 2000)
        rig.tick(1_500)   // same source: the latest message replaces the old one, published by the trailing flush
        assertTrue(rig.state.notices.any { it.level == NoticeLevel.ERROR && "Input/output error" in it.text }, "a different error surfaces")
        flaky.failWrites = false
    }

    @Test
    fun varyingAndIntermittentFailuresOfOneSourceStillCollapseAndTheFinalCountIsFlushed() = runTest {
        val fs = FakeFileSystem().also { it.createDirectories("/".toPath()) }
        val flaky = FlakyFileSystem(fs)
        val rig = Rig(this, fs = fs, sessionFs = flaky)
        rig.createPlate()
        rig.connect()
        flaky.varying = true
        repeat(200) {
            flaky.failWrites = it % 3 != 0   // failures interleaved with successes, each with different text
            rig.press(10.0 + it * 0.01, gapMs = 10)
        }
        flaky.failWrites = true
        rig.press(50.0, gapMs = 10)
        val errors = rig.state.notices.filter { it.level == NoticeLevel.ERROR }
        assertTrue(errors.size <= 4, "one source collapses despite varying text and successes: ${errors.map { it.text }}")
        val before = rig.state.notices.joinToString { it.text }
        rig.press(51.0, gapMs = 10)
        rig.press(52.0, gapMs = 10)
        rig.tick(2_000)   // the trailing publish flushes the count the rate limit held back
        assertTrue(rig.state.notices.joinToString { it.text } != before, "the displayed count is not left stale")
        flaky.failWrites = false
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
