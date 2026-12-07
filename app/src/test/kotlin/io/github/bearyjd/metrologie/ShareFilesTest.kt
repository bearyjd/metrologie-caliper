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

class BoardSvgShareTest {
    @Test fun writesBoardSvgIntoSharesAndReplacesEarlierCopyAndRejectsUnsafeNames() {
        val cache = kotlin.io.path.createTempDirectory("boardshare").toFile()
        val svg = io.github.bearyjd.metrologie.perception.fiducial.BoardSvg.render(io.github.bearyjd.metrologie.perception.fiducial.BoardLayout.PLACEHOLDER, io.github.bearyjd.metrologie.perception.fiducial.PageSize.LETTER)
        val f = ShareFiles.writeBoardSvg(cache, "Letter", svg)
        assertEquals(File(cache, "shares/metrologie-board-letter.svg"), f)
        assertTrue(f.readText().startsWith("<?xml"))
        assertEquals("image/svg+xml", ShareFiles.mimeFor(f.name))
        ShareFiles.writeBoardSvg(cache, "Letter", "<svg/>")
        assertEquals("<svg/>", f.readText())
        assertTrue(runCatching { ShareFiles.writeBoardSvg(cache, "../x", svg) }.isFailure)
    }
}
