package io.github.bearyjd.metrologie

import java.io.ByteArrayInputStream
import java.io.File
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShareFilesTest {
    private fun tmp(): File = kotlin.io.path.createTempDirectory("share").toFile()

    @Test fun resolvesExportFileInsideItsDirectory() {
        val root = tmp()
        File(root, "p-1/exports/e-9/sub").mkdirs()
        File(root, "p-1/exports/e-9/sub/model.scad").writeText("x")
        File(root, "p-1/secret.txt").writeText("s")
        assertNotNull(ShareFiles.resolveExportFile(root, "p-1", "e-9", "sub/model.scad"))
        assertNull(ShareFiles.resolveExportFile(root, "p-1", "e-9", "../../secret.txt"))
        assertNull(ShareFiles.resolveExportFile(root, "p-1", "e-9", "/etc/passwd"))
        assertNull(ShareFiles.resolveExportFile(root, "p-1", "e-9", "sub"), "a directory is not a file")
        assertNull(ShareFiles.resolveExportFile(root, "p-1", "e-9", "missing.txt"))
        assertNull(ShareFiles.resolveExportFile(root, "..", "e-9", "x"))
        assertNull(ShareFiles.resolveExportFile(root, "p-1", "e/../..", "x"))
    }

    @Test fun shareDestinationIsFreshAndKeepsRecentPackagesButRemovesOldOnes() {
        val cache = tmp()
        val now = 10L * ShareFiles.SHARE_RETENTION_MS
        val old = ShareFiles.newShareDestination(cache, 1)
        old.writeText("old"); old.setLastModified(now - ShareFiles.SHARE_RETENTION_MS - 1)
        val recent = ShareFiles.newShareDestination(cache, 2)
        recent.writeText("in flight"); recent.setLastModified(now - 1000)
        val b = ShareFiles.newShareDestination(cache, now)
        assertFalse(old.exists(), "older than the retention window")
        assertTrue(recent.exists(), "an in-flight share is not deleted")
        assertEquals("project-$now.metrologie", b.name)
        assertEquals("shares", b.parentFile.name)
        assertTrue(b.parentFile.isDirectory)
    }

    @Test fun copyWritesBytesAndImportCopyReplacesOlder() {
        val cache = tmp()
        val t = ShareFiles.newImportCopy(cache, 5)
        ShareFiles.copy(ByteArrayInputStream(byteArrayOf(1, 2, 3)), t)
        assertEquals(listOf<Byte>(1, 2, 3), t.readBytes().toList())
        val t2 = ShareFiles.newImportCopy(cache, 6)
        assertFalse(t.exists()); assertEquals("import-6.metrologie", t2.name)
    }

    @Test fun mimeTypes() {
        assertEquals("application/json", ShareFiles.mimeFor("a.JSON"))
        assertEquals("text/plain", ShareFiles.mimeFor("m.scad"))
        assertEquals("application/octet-stream", ShareFiles.mimeFor("noext"))
    }
}

class ShareNameTest {
    @Test fun placeholderMarkerOnGeometryOnly() {
        assertEquals("p_phone_case_PLACEHOLDER.stl", ShareFiles.shareName("p_phone_case.stl", true))
        assertEquals("p_phone_case_PLACEHOLDER.scad", ShareFiles.shareName("p_phone_case.scad", true))
        assertEquals("p_phone_case.stl", ShareFiles.shareName("p_phone_case.stl", false))
        assertEquals("p_phone_case_PLACEHOLDER.3mf", ShareFiles.shareName("p_phone_case.3mf", true))
        assertEquals("p_phone_case.3mf", ShareFiles.shareName("p_phone_case.3mf", false))
        assertEquals("model/3mf", ShareFiles.mimeFor("p_phone_case_PLACEHOLDER.3mf"))
        assertEquals("readings.csv", ShareFiles.shareName("readings.csv", true))
        assertEquals("a_PLACEHOLDER.stl", ShareFiles.shareName("a_PLACEHOLDER.stl", true), "no double marker")
        assertEquals("noext", ShareFiles.shareName("noext", true))
    }

    @Test fun theCopyOfAnExportHasAPlaceOfItsOwnAndOldCopiesArePruned() {
        val cache = kotlin.io.path.createTempDirectory("stage").toFile()
        val now = 10L * ShareFiles.SHARE_RETENTION_MS
        val old = ShareFiles.newStagedFile(cache, "old.scad", false, 1L).also { it.writeText("x") }
        old.parentFile.setLastModified(now - ShareFiles.SHARE_RETENTION_MS - 1)
        val out = ShareFiles.newStagedFile(cache, "p_phone_case.stl", true, now)
        assertEquals("p_phone_case_PLACEHOLDER.stl", out.name)
        assertTrue(out.parentFile.isDirectory && !out.exists() && !old.exists())
        assertTrue(ShareFiles.isShareCopy(cache, out))
    }
}

/** A stored export names the caliper with its serial, so only copies the session wrote may leave the app. */
class ShareOnlyCopiesTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile }

    @Test fun aStoredFileIsNoShareCopy() {
        val dir = kotlin.io.path.createTempDirectory("app").toFile()
        val cache = File(dir, "cache").also { File(it, "shares").mkdirs() }
        for (p in listOf("files/projects/p-1/exports/e-1/a.scad", "cache/shares/../../files/projects/a.scad", "cache/shares", "cache/shares2/a"))
            assertFalse(ShareFiles.isShareCopy(cache, File(dir, p)), p)
    }

    @Test fun everyPlaceThatSendsAFileIsKnown() {
        val sources = root.walkTopDown().onEnter { it.name != "build" && !it.name.startsWith(".") }
            .filter { it.extension == "kt" && "/src/" in it.invariantSeparatorsPath && "Test/" !in it.invariantSeparatorsPath && "/test/" !in it.invariantSeparatorsPath }.toList()
        assertTrue(sources.size > 100)
        // AskMyApp sends the photo the user just took or picked, never a project file.
        assertEquals(setOf("ShareFiles.kt", "AskMyApp.kt"), sources.filter { "Intent.ACTION_SEND" in it.readText() }.map { it.name }.toSet())
        // The package, a printable board, and the copy of an export file.
        assertEquals(mapOf("AppRoot.kt" to 3), sources.associate { it.name to it.readText().split("ShareFiles.sendIntent(").size - 1 }.filterValues { it > 0 })
        assertFalse("files-path" in File(root, "app/src/main/res/xml/file_paths.xml").readText(), "Android itself refuses a stored file")
    }
}

class BoardSvgShareTest {
    @Test fun writesUniqueNamePerShareAndPrunesOldBoardsAndRejectsUnsafeNames() {
        val cache = kotlin.io.path.createTempDirectory("boardshare").toFile()
        val svg = io.github.bearyjd.metrologie.perception.fiducial.BoardSvg.render(io.github.bearyjd.metrologie.perception.fiducial.BoardLayout.PLACEHOLDER, io.github.bearyjd.metrologie.perception.fiducial.PageSize.LETTER)
        val now = 10_000_000_000L
        val pdf = io.github.bearyjd.metrologie.perception.fiducial.BoardPdf.render(io.github.bearyjd.metrologie.perception.fiducial.BoardLayout.PLACEHOLDER, io.github.bearyjd.metrologie.perception.fiducial.PageSize.LETTER)
        val p = ShareFiles.writeBoardPdf(cache, "Letter", pdf, now)
        assertEquals(File(cache, "shares/metrologie-board-letter-$now.pdf"), p)
        assertTrue(p.readBytes().contentEquals(pdf))
        assertEquals("application/pdf", ShareFiles.mimeFor(p.name))
        val f = ShareFiles.writeBoardSvg(cache, "Letter", svg, now)
        assertEquals(File(cache, "shares/metrologie-board-letter-$now.svg"), f)
        assertTrue(f.readText().startsWith("<?xml"))
        assertEquals("image/svg+xml", ShareFiles.mimeFor(f.name))
        // a second share within retention gets another name and does not overwrite the first (a receiver may still hold it)
        val g = ShareFiles.writeBoardSvg(cache, "Letter", "<svg/>", now + 1000)
        assertTrue(f != g); assertEquals(svg, f.readText()); assertEquals("<svg/>", g.readText())
        // an old board copy is pruned; unrelated files are left alone
        f.setLastModified(now - ShareFiles.BOARD_RETENTION_MS - 1)
        val other = File(cache, "shares/project-1.metrologie").also { it.writeText("x"); it.setLastModified(now - ShareFiles.BOARD_RETENTION_MS - 1) }
        val h = ShareFiles.writeBoardSvg(cache, "A4", "<svg/>", now + 2000)
        assertTrue(!f.exists() && g.exists() && h.exists() && other.exists())
        assertTrue(runCatching { ShareFiles.writeBoardSvg(cache, "../x", svg, now) }.isFailure)
    }
}
