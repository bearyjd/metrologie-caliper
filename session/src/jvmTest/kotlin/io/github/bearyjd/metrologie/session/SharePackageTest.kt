package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.ExportProfile
import io.github.bearyjd.metrologie.core.model.FrameKind
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.project.ProjectStore
import io.github.bearyjd.metrologie.project.StoreConfig
import io.github.bearyjd.metrologie.project.ImportLimits
import io.github.bearyjd.metrologie.project.ZipArchiveCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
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

    @Test
    fun importThatWouldUpdateTheOpenProjectIsRejected() = runTest {
        val a = Rig(this, codec = ZipArchiveCodec)
        a.createPlate()
        val v1 = "/out/v1.zip".toPath()
        a.fs.createDirectories(v1.parent!!)
        a.ok(UserEvent.SharePackage(ExportProfile.FULL, v1))

        val b = Rig(this, codec = ZipArchiveCodec)
        b.fs.createDirectories(v1.parent!!)
        b.fs.write(v1) { write(a.fs.read(v1) { readByteArray() }) }
        b.ok(UserEvent.ImportPackage(v1))
        val bid = b.state.export.lastImport!!.projectId!!
        b.ok(UserEvent.OpenProject(bid))

        // device A moves on; its newer archive extends B's copy
        a.connect()
        a.measureAndConfirm()
        val v2 = "/out/v2.zip".toPath()
        a.ok(UserEvent.SharePackage(ExportProfile.FULL, v2))
        b.fs.write(v2) { write(a.fs.read(v2) { readByteArray() }) }

        val r = b.send(UserEvent.ImportPackage(v2))
        assertIs<CommandResult.Rejected>(r)
        assertEquals(bid, b.state.project?.id, "the open project stays open")
        assertTrue(b.fs.exists(b.root / bid / "manifest.json"))

        // after closing it the same archive updates the project
        b.ok(UserEvent.CloseProject)
        b.ok(UserEvent.ImportPackage(v2))
        assertEquals("UPDATED", b.state.export.lastImport!!.outcome)
    }

    @Test
    fun aRedactedPackageCarriesNoSerialInAnyFile() = runTest {
        val a = Rig(this, codec = ZipArchiveCodec)
        a.createPlate()
        a.connect()
        while (a.guidance.active != null) a.measureAndConfirm()
        a.ok(UserEvent.Export(ExportRequest()))
        val serial = a.caliper.identity.value.serial!!
        a.ok(UserEvent.CloseProject)
        // As a real caliper's connection leaves them: the serial read as bytes, and an address in a frame's metadata.
        val address = "AA:BB:CC:DD:EE:FF"
        val serialHex = serial.encodeToByteArray().joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
        val pid = a.state.projects.single().id
        val store = ProjectStore.open(a.fs, a.root / pid, StoreConfig(testTool, { a.clock.now() }))
        store.appendRawFrames(
            SIM.v,
            listOf(RawFrame(SIM, "ble-1", 1, "00002a25-0000-1000-8000-00805f9b34fb", FrameKind.READ_RESPONSE, serialHex, a.clock.now(), mapOf("address" to address))),
        )
        store.close()
        a.ok(UserEvent.OpenProject(pid))
        val archive = "/out/redacted.zip".toPath()
        a.fs.createDirectories(archive.parent!!)
        a.ok(UserEvent.SharePackage(ExportProfile.SHARE, archive))

        val out = "/unzipped".toPath()
        a.fs.createDirectories(out)
        val names = ZipArchiveCodec.extract(a.fs, archive, out, ImportLimits())
        assertTrue(names.any { "ble-1" in a.fs.read(out / it) { readByteArray() }.decodeToString() }, "the frame itself is kept")
        for (n in names) {
            val text = a.fs.read(out / n) { readByteArray() }.decodeToString()
            for (secret in listOf(serial, serialHex, address)) assertFalse(secret in text, "$n holds $secret")
        }
        assertTrue("exports" in a.state.export.lastShare!!.redactions)

        val b = Rig(this, codec = ZipArchiveCodec)
        b.fs.createDirectories(archive.parent!!)
        b.fs.write(archive) { write(a.fs.read(archive) { readByteArray() }) }
        b.ok(UserEvent.ImportPackage(archive))
        assertNoProblemsExceptHistoricSnapshots(b.problems(b.state.export.lastImport!!.projectId!!))
    }
}

