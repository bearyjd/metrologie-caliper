package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.ExportProfile
import io.github.bearyjd.metrologie.core.model.FrameKind
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.project.ImportLimits
import io.github.bearyjd.metrologie.project.Ledgers
import io.github.bearyjd.metrologie.project.ProjectStore
import io.github.bearyjd.metrologie.project.StoreConfig
import io.github.bearyjd.metrologie.project.ZipArchiveCodec
import kotlin.test.Test
import kotlin.test.assertEquals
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
    fun aSharePackageHoldsNoSerialAndNoAddressInAnyEntry() = runTest {
        val a = Rig(this, codec = ZipArchiveCodec)
        val pid = a.createPlate()
        a.connect()
        while (a.guidance.active != null) a.measureAndConfirm()
        a.ok(UserEvent.Export(ExportRequest()))
        val serial = a.caliper.identity.value.serial!!
        a.ok(UserEvent.CloseProject)
        a.ok(UserEvent.RenameProject(pid, "Plate, read with $serial"))

        // As a connection to a real caliper could leave them (made up here; no caliper was read).
        val mac = "A1:B2:C3:D4:E5:F6"
        val bare = "a1b2c3d4e5f6"
        fun hex(s: String) = s.encodeToByteArray().joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
        fun dis(id: String) = "0000$id-0000-1000-8000-00805f9b34fb"
        val payloads = listOf(
            dis("2a25") to hex(serial),
            dis("2a23") to "f6e5d4fffec3b2a1",       // system id: the address with FFFE in the middle
            dis("2a00") to hex("Caliper $serial"),   // device name that repeats the serial
            "vendor" to "01${bare}02",               // address as bytes
            "vendor" to "01f6e5d4c3b2a102",          // and in the order it has on air
            dis("5020") to "2f7b3903",               // an ordinary reading stays
        )
        val store = ProjectStore.open(a.fs, a.root / pid, StoreConfig(testTool, { a.clock.now() }))
        store.appendRawFrames(SIM.v, payloads.mapIndexed { i, (channel, bytes) ->
            RawFrame(SIM, "ble-1", i + 1L, channel, FrameKind.READ_RESPONSE, bytes, a.clock.now(), mapOf("address" to mac, "other" to "seen $bare", "label" to serial.lowercase()))
        })
        store.putBlob("notes.txt", "serial $serial".encodeToByteArray())
        store.close()
        val before = a.fs.listRecursively(a.root / pid).filter { a.fs.metadata(it).isRegularFile && "/exports/" in "$it" || "/raw/" in "$it" && "$it".endsWith(".jsonl") }
            .associateWith { a.fs.read(it) { readByteString() } }

        a.ok(UserEvent.OpenProject(pid))
        val archive = "/out/redacted.zip".toPath()
        a.fs.createDirectories(archive.parent!!)
        a.ok(UserEvent.SharePackage(ExportProfile.SHARE, archive))

        val out = "/unzipped".toPath()
        a.fs.createDirectories(out)
        val names = ZipArchiveCodec.extract(a.fs, archive, out, ImportLimits())
        val texts = names.associateWith { a.fs.read(out / it) { readByteArray() }.decodeToString() }
        val secrets = listOf(serial, hex(serial), mac, bare, "f6e5d4c3b2a1", "f6e5d4fffec3b2a1")
        val leaks = texts.flatMap { (n, text) -> secrets.filter { text.contains(it, ignoreCase = true) || n.contains(it, ignoreCase = true) }.map { "$n holds $it" } }
        assertEquals(emptyList(), leaks)
        val frames = texts.filterKeys { it.startsWith("raw/") }.values.joinToString("").lines().filter { "\"ble-1\"" in it }
        assertEquals(payloads.size, frames.size, "the frames themselves are kept")
        assertTrue(frames.any { "2f7b3903" in it }, "and so is a payload without an identifier")
        assertTrue(names.none { it.startsWith("exports/") })
        assertTrue(a.state.export.lastShare!!.redactions.containsAll(listOf("exports", "instrument.serial", "ble.mac", "files.unredactable")))

        // The private project is as it was.
        assertTrue(before.isNotEmpty())
        for ((p, bytes) in before) assertEquals(bytes, a.fs.read(p) { readByteString() }, "$p")
        assertTrue(before.values.any { hex(serial) in it.utf8() } && before.values.any { serial in it.utf8() })

        val b = Rig(this, codec = ZipArchiveCodec)
        b.fs.createDirectories(archive.parent!!)
        b.fs.write(archive) { write(a.fs.read(archive) { readByteArray() }) }
        b.ok(UserEvent.ImportPackage(archive))
        assertNoProblems(b.problems(b.state.export.lastImport!!.projectId!!))
    }

    private val shared = "/out/shared.zip".toPath()

    private suspend fun Rig.share(): ByteArray {
        fs.createDirectories(shared.parent!!)
        ok(UserEvent.SharePackage(ExportProfile.SHARE, shared))
        return fs.read(shared) { readByteArray() }
    }

    private suspend fun Rig.import(archive: ByteArray): String {
        fs.createDirectories(shared.parent!!)
        fs.write(shared) { write(archive) }
        ok(UserEvent.ImportPackage(shared))
        val imp = state.export.lastImport!!
        assertEquals("IMPORTED", imp.outcome, imp.toString())
        return imp.projectId!!
    }

    private fun Rig.serials(id: String): List<String> =
        entries(id, Ledgers.MEASUREMENTS).mapNotNull { Regex("\"serial\":\"([^\"]*)\"").find(it.line)?.groupValues?.get(1) }

    @Test
    fun aSharePackageOfAnInstrumentWithAnEmptySerialCanBeImported() = runTest {
        for (serial in listOf("", "  ")) {
            val a = Rig(this, codec = ZipArchiveCodec, serial = serial)
            a.createPlate()
            a.connect()
            a.measureAndConfirm()
            val b = Rig(this, codec = ZipArchiveCodec)
            val id = b.import(a.share())
            assertNoProblems(b.problems(id))
            assertEquals(setOf("instrument-1"), b.serials(id).toSet())
        }
    }

    @Test
    fun sharingASharedProjectAgainKeepsItsInstrumentsApart() = runTest {
        val a = Rig(this, codec = ZipArchiveCodec, serial = "AAAA-1111")
        a.createPlate()
        a.connect()
        a.measureAndConfirm()
        val b = Rig(this, codec = ZipArchiveCodec, serial = "BBBB-2222", link = "sim-2")
        val id = b.import(a.share())
        b.ok(UserEvent.OpenProject(id))
        b.connect()
        b.measureAndConfirm()
        val before = b.serials(id)
        assertEquals(setOf("instrument-1", "BBBB-2222"), before.toSet())
        val c = Rig(this, codec = ZipArchiveCodec)
        assertEquals(before.map { if (it == "BBBB-2222") "instrument-2" else it }, c.serials(c.import(b.share())))
    }

    @Test
    fun aSerialWrittenDirectlyAfterLettersIsNotInTheArchive() = runTest {
        for ((serial, title) in listOf(
            "12345678" to "Plate SN12345678", "12345678" to "Mitutoyo12345678", "12345678" to "x 12345678.5", "AB12345" to "SNAB12345",
        )) {
            val a = Rig(this, codec = ZipArchiveCodec, serial = serial)
            val pid = a.createPlate()
            a.connect()
            a.measureAndConfirm()
            a.ok(UserEvent.CloseProject)
            a.ok(UserEvent.RenameProject(pid, title))
            a.ok(UserEvent.OpenProject(pid))
            val archive = a.share()
            val out = "/unzipped".toPath()
            a.fs.createDirectories(out)
            val leaks = ZipArchiveCodec.extract(a.fs, shared, out, ImportLimits())
                .filter { n -> n.contains(serial, ignoreCase = true) || a.fs.read(out / n) { readByteArray() }.decodeToString().contains(serial, ignoreCase = true) }
            assertEquals(emptyList(), leaks, title)
            val b = Rig(this, codec = ZipArchiveCodec)
            assertNoProblems(b.problems(b.import(archive)))
        }
    }
}
