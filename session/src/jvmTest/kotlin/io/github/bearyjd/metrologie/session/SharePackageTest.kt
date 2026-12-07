package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.ExportProfile
import io.github.bearyjd.metrologie.project.ZipArchiveCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath

class SharePackageTest {
    @Test
    fun shareThenImportOnAnotherDeviceRoundTrips() = runTest {
        val a = Rig(this, codec = ZipArchiveCodec)
        val pid = a.createPlate()
        a.connect()
        a.measureAndConfirm()
        val archive = "/out/plate.zip".toPath()
        a.fs.createDirectories(archive.parent!!)
        a.ok(UserEvent.SharePackage(ExportProfile.FULL, archive))
        assertTrue(a.fs.exists(archive))
        assertNotNull(a.state.export.lastShare)
        assertEquals("FULL", a.state.export.lastShare!!.profile)

        // a second device (own file system) imports it
        val b = Rig(this, codec = ZipArchiveCodec)
        b.fs.createDirectories(archive.parent!!)
        b.fs.write(archive) { write(a.fs.read(archive) { readByteArray() }) }
        b.ok(UserEvent.ImportPackage(archive))
        val imp = assertNotNull(b.state.export.lastImport)
        assertEquals("IMPORTED", imp.outcome, imp.toString())
        assertTrue(b.state.projects.any { it.id == imp.projectId }, "imported project is listed")
        assertNoProblems(b.problems(imp.projectId!!))
        val keep = setOf("measurements", "associations")
        assertEquals(a.heads(pid).filterKeys { it in keep }, b.heads(imp.projectId!!).filterKeys { it in keep }, "evidence ledger heads survive the round trip")
    }
}
