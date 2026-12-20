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

    @Test fun stagedCopyKeepsOriginalAndBytes() {
        val cache = kotlin.io.path.createTempDirectory("stage").toFile()
        val src = File(cache, "p_phone_case.stl").also { it.writeText("solid") }
        val out = ShareFiles.stageForShare(cache, src, true, 5L)
        assertEquals("p_phone_case_PLACEHOLDER.stl", out.name)
        assertEquals("solid", out.readText()); assertTrue(src.exists())
        assertTrue(out.path.contains("/shares/"))
    }

    @Test fun stagingAMissingSourceThrowsSoTheCallerCanRefuseToShareAnUnmarkedFile() {
        val cache = kotlin.io.path.createTempDirectory("stage").toFile()
        val missing = File(cache, "p_phone_case.stl")
        assertTrue(runCatching { ShareFiles.stageForShare(cache, missing, true, 5L) }.isFailure)
        // The fallback rule used by the app: the original may be shared only if renaming would not change its name.
        assertTrue(ShareFiles.shareName(missing.name, true) != missing.name)
        assertEquals("manifest.json", ShareFiles.shareName("manifest.json", true))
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
