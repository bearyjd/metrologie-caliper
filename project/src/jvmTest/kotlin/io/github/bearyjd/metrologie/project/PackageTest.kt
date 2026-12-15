package io.github.bearyjd.metrologie.project

import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.ExportProfile
import io.github.bearyjd.metrologie.core.model.PrintReading
import io.github.bearyjd.metrologie.core.model.Quantity
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.core.model.Measurement
import io.github.bearyjd.metrologie.core.model.ModelJson
import io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath
import okio.buffer
import okio.fakefilesystem.FakeFileSystem

class PackageTest {
    private val g = GoldenProjects.fourHolePlate()
    private val src = "/src".toPath()
    private val pk = { fs: FakeFileSystem -> ProjectPackager(fs, ZipArchiveCodec, testConfig()) }
    private var n = 0
    private fun ids() = "p-fork-${++n}"

    private fun source(fs: FakeFileSystem, withPhoto: Boolean = true): ProjectStore {
        fs.writeGolden(src, g)
        val store = ProjectStore.open(fs, src, testConfig())
        if (withPhoto) {
            kotlinx.coroutines.runBlocking {
                store.putBlob("photos/ph-0001.jpg", syntheticJpeg())
                store.putBlob("photos/ph-0001.capture.json", """{"focalLengthMm":5.9,"deviceModel":"Pixel Test"}""".encodeToByteArray())
            }
        }
        return store
    }

    private fun zipNames(fs: FakeFileSystem, p: okio.Path): List<String> =
        ZipInputStream(fs.source(p).buffer().inputStream()).use { z -> generateSequence { z.nextEntry }.map { it.name }.toList() }

    @Test fun fullExportImportRoundTripVerifiesAndFoldsIdentically() = runTest {
        val fs = fakeFs()
        val store = source(fs)
        val out = pk(fs).export(store, "/out/p.metrologie".toPath())
        assertEquals("manifest.json", zipNames(fs, out.archive).first())

        val r = pk(fs).import(out.archive, "/device2".toPath(), ::ids)
        assertIs<ImportOutcome.Imported>(r)
        val imported = ProjectStore.open(fs, r.dir, testConfig(), readOnly = true)
        assertEquals(emptyList(), imported.verify(includeInvariants = false).filter { it.severity == Severity.ERROR })
        assertEquals(store.fold().state.comparable(), imported.fold().state.comparable())
        for (rel in listOf("ledgers/measurements.jsonl", "photos/ph-0001.jpg", "templates")) {
            if (rel == "templates") continue
            assertEquals(fs.read(src / rel) { readByteString() }, fs.read(r.dir / rel) { readByteString() }, rel)
        }
        assertTrue(imported.entries(Ledgers.PROJECT_EVENTS).any { (it.payload!!["kind"].toString()).contains("import") })
    }

    @Test fun importingTheSameArchiveAgainIsANoOpAndALocalExtensionIsKept() = runTest {
        val fs = fakeFs()
        val out = pk(fs).export(source(fs), "/out/p.metrologie".toPath())
        val first = pk(fs).import(out.archive, "/device2".toPath(), ::ids) as ImportOutcome.Imported
        assertIs<ImportOutcome.AlreadyCurrent>(pk(fs).import(out.archive, "/device2".toPath(), ::ids))
        // device 2 appends locally, then re-imports the older archive: nothing is lost
        val local = ProjectStore.open(fs, first.dir, testConfig())
        local.putRaw(Ledgers.ANNOTATIONS, "n-1", kotlinx.serialization.json.JsonObject(emptyMap()))
        assertIs<ImportOutcome.AlreadyCurrent>(pk(fs).import(out.archive, "/device2".toPath(), ::ids))
        assertEquals(1, local.entries(Ledgers.ANNOTATIONS).size)
    }

    @Test fun incomingExtensionUpdatesAndKeepsTheSupersededCopy() = runTest {
        val fs = fakeFs()
        val store = source(fs)
        val v1 = pk(fs).export(store, "/out/v1.metrologie".toPath())
        pk(fs).import(v1.archive, "/device2".toPath(), ::ids)
        store.putRaw(Ledgers.ANNOTATIONS, "n-1", kotlinx.serialization.json.JsonObject(emptyMap()))
        val v2 = pk(fs).export(store, "/out/v2.metrologie".toPath())
        val r = pk(fs).import(v2.archive, "/device2".toPath(), ::ids)
        assertIs<ImportOutcome.Updated>(r)
        assertTrue(fs.exists(r.superseded / "manifest.json"))
        assertEquals(1, ProjectStore.open(fs, r.dir, testConfig(), readOnly = true).entries(Ledgers.ANNOTATIONS).size)
    }

    @Test fun archiveThatWouldUpdateAnOpenProjectIsRejectedAndLeavesItInPlace() = runTest {
        val fs = fakeFs()
        val store = source(fs)
        val v1 = pk(fs).export(store, "/out/v1.metrologie".toPath())
        val imported = pk(fs).import(v1.archive, "/device2".toPath(), ::ids) as ImportOutcome.Imported
        store.putRaw(Ledgers.ANNOTATIONS, "n-1", kotlinx.serialization.json.JsonObject(emptyMap()))
        val v2 = pk(fs).export(store, "/out/v2.metrologie".toPath())
        val r = pk(fs).import(v2.archive, "/device2".toPath(), ::ids, openProjectIds = setOf(store.projectId))
        assertIs<ImportOutcome.Rejected>(r)
        assertTrue("open" in r.reason, r.reason)
        assertTrue(fs.exists(imported.dir / "manifest.json"), "the project directory was not moved")
        assertTrue(!fs.exists("/device2/.superseded".toPath()), "nothing was superseded")
    }

    @Test fun divergedLedgersImportAsAFork() = runTest {
        val fs = fakeFs()
        val store = source(fs)
        val base = pk(fs).export(store, "/out/base.metrologie".toPath())
        val local = (pk(fs).import(base.archive, "/device2".toPath(), ::ids) as ImportOutcome.Imported).dir
        ProjectStore.open(fs, local, testConfig()).putRaw(Ledgers.ANNOTATIONS, "n-device2", kotlinx.serialization.json.JsonObject(emptyMap()))
        store.putRaw(Ledgers.ANNOTATIONS, "n-device1", kotlinx.serialization.json.JsonObject(emptyMap()))
        val other = pk(fs).export(store, "/out/other.metrologie".toPath())
        val r = pk(fs).import(other.archive, "/device2".toPath(), ::ids)
        assertIs<ImportOutcome.Forked>(r)
        assertEquals(g.state.projectId, r.forkedFrom.projectId)
        assertEquals(r.projectId, ProjectStore.open(fs, r.dir, testConfig(), readOnly = true).projectId)
        assertEquals("n-device2", ProjectStore.open(fs, local, testConfig(), readOnly = true).entries(Ledgers.ANNOTATIONS).single().entityId)
    }

    @Test fun tamperedArchivesAreRejectedWithoutTouchingExistingProjects() = runTest {
        val fs = fakeFs()
        val out = pk(fs).export(source(fs), "/out/p.metrologie".toPath())
        // rebuild the archive with one altered ledger byte
        val tampered = "/out/t.metrologie".toPath()
        ZipOutputStream(fs.sink(tampered).buffer().outputStream()).use { z ->
            ZipInputStream(fs.source(out.archive).buffer().inputStream()).use { zin ->
                while (true) {
                    val e = zin.nextEntry ?: break
                    var bytes = zin.readBytes()
                    if (e.name == "ledgers/measurements.jsonl") bytes = bytes.decodeToString().replaceFirst("\"revision\":1", "\"revision\":9").encodeToByteArray()
                    z.putNextEntry(ZipEntry(e.name)); z.write(bytes); z.closeEntry()
                }
            }
        }
        val r = pk(fs).import(tampered, "/device2".toPath(), ::ids)
        assertIs<ImportOutcome.Rejected>(r)
        assertTrue(r.problems.any { it is Problem.HashMismatch || it is Problem.ChainBroken || it is Problem.CheckpointMismatch }, r.problems.toString())
        assertTrue(!fs.exists("/device2/${g.state.projectId}".toPath()))
        assertTrue(!fs.exists("/device2/.import-tmp".toPath()), "temp directory cleaned")
    }

    @Test fun hostileArchivesAreRejected() = runTest {
        val fs = fakeFs()
        fun zipOf(name: String, size: Int = 10): okio.Path {
            val p = "/out/h-${name.hashCode()}.zip".toPath()
            fs.createDirectories(p.parent!!)
            ZipOutputStream(fs.sink(p).buffer().outputStream()).use { z -> z.putNextEntry(ZipEntry(name)); z.write(ByteArray(size)); z.closeEntry() }
            return p
        }
        for (bad in listOf("../evil.txt", "/etc/passwd", "a/../../b", "a\\b", "C:/x")) {
            val r = pk(fs).import(zipOf(bad), "/device2".toPath(), ::ids)
            assertIs<ImportOutcome.Rejected>(r, bad)
            assertTrue(r.reason.startsWith("unsafe archive"), "$bad: ${r.reason}")
        }
        val big = ProjectPackager(fs, ZipArchiveCodec, testConfig()).import(zipOf("manifest.json", 5000), "/device2".toPath(), ::ids, ImportLimits(maxEntryBytes = 100))
        assertIs<ImportOutcome.Rejected>(big)
        val noManifest = pk(fs).import(zipOf("readme.txt"), "/device2".toPath(), ::ids)
        assertIs<ImportOutcome.Rejected>(noManifest)
    }

    @Test fun shareExportStripsExifAliasesSerialsAndRecordsTheRedaction() = runTest {
        val fs = fakeFs()
        val store = source(fs)
        val out = pk(fs).export(store, "/out/share.metrologie".toPath(), ExportOptions(ExportProfile.SHARE))
        assertEquals(ExportProfile.SHARE, out.redaction!!.profile)
        assertTrue(listOf("photo.exif", "instrument.serial", "ble.mac", "device.model").all { it in out.redaction!!.removed })

        val r = pk(fs).import(out.archive, "/recipient".toPath(), ::ids) as ImportOutcome.Imported
        val imported = ProjectStore.open(fs, r.dir, testConfig(), readOnly = true)
        // EXIF/XMP/comment gone from the photo, pixels kept; originals recorded by hash
        val photo = fs.read(r.dir / "photos/ph-0001.jpg") { readByteArray() }.decodeToString()
        assertTrue(!photo.contains("GPS-LATLON-SECRET") && !photo.contains("secret comment"))
        val sidecar = fs.read(r.dir / "exports/redaction/photo-originals.json") { readUtf8() }
        assertTrue(sidecar.contains(io.github.bearyjd.metrologie.core.model.Sha256.hex(syntheticJpeg())))
        // a later export on the recipient's copy must not delete the sidecar (it cannot be regenerated there)
        val writable = ProjectStore.open(fs, r.dir, testConfig())
        writable.replaceExport("e1", listOf(Triple("a.stl", byteArrayOf(1), "model/stl")))
        writable.replaceExport("e2", listOf(Triple("b.stl", byteArrayOf(2), "model/stl")))
        assertEquals(sidecar, fs.read(r.dir / "exports/redaction/photo-originals.json") { readUtf8() })
        assertTrue(writable.blobs().any { it.path == "exports/redaction/photo-originals.json" })
        assertEquals(listOf("exports/e2/b.stl"), writable.blobs("export").map { it.path })
        // the source project still has its original photo
        assertTrue(fs.read(src / "photos/ph-0001.jpg") { readByteArray() }.decodeToString().contains("GPS-LATLON-SECRET"))
        // serials aliased consistently, device model removed, chain and I-21 valid
        val ms = imported.fold().state.measurements
        assertTrue(ms.isNotEmpty() && ms.all { it.instrument?.serial == "instrument-1" })
        assertTrue(!fs.read(r.dir / "ledgers/measurements.jsonl") { readUtf8() }.contains("FIXTURE-0001"))
        assertTrue(!fs.read(r.dir / "photos/ph-0001.capture.json") { readUtf8() }.contains("Pixel Test"))
        assertTrue(imported.manifestSnapshot.createdBy.deviceModel == null)
        assertEquals(emptyList(), imported.verify().filter { it.severity == Severity.ERROR })
        assertEquals(ExportProfile.SHARE, imported.fold().state.exportProfile)
    }

    @Test fun shareWithoutPhotosAndDataOnlyOmitWhatTheyClaim() = runTest {
        val fs = fakeFs()
        val store = source(fs)
        val noPhotos = pk(fs).export(store, "/out/np.metrologie".toPath(), ExportOptions(ExportProfile.SHARE, includePhotos = false))
        assertTrue(zipNames(fs, noPhotos.archive).none { it.startsWith("photos/") && it.endsWith(".jpg") })
        assertTrue("photos" in noPhotos.redaction!!.removed)

        val data = pk(fs).export(store, "/out/data.metrologie".toPath(), ExportOptions(ExportProfile.DATA_ONLY))
        assertTrue(zipNames(fs, data.archive).none { it.startsWith("raw/") || it.endsWith(".jpg") })
        val r = pk(fs).import(data.archive, "/recipient".toPath(), ::ids)
        assertIs<ImportOutcome.Imported>(r, r.toString())
        // a DATA_ONLY archive that still carried raw frames would contradict its own redaction record (I-21)
        assertTrue("raw.frames" in data.redaction!!.removed)
    }

    @Test fun dataOnlyDropsTheFramePayloadsOfPrintReadings() = runTest {
        val fs = fakeFs()
        val store = source(fs, withPhoto = false)
        val reading = PrintReading(
            id = "pr-1", exportId = "ex-1", item = "len_L", source = ValueSource.MANUAL_ENTRY, contactMode = ContactMode.OUTSIDE,
            value = Quantity.mm("61.25"), rawText = "61.25", rawBytesHex = listOf("36", "31"), received = testConfig().stamps(),
        )
        store.put(Ledgers.PRINT_READINGS, PrintReading.serializer(), reading.id, reading)
        suspend fun printed(profile: ExportProfile, to: String): PrintReading {
            val out = pk(fs).export(store, "/out/$to.metrologie".toPath(), ExportOptions(profile))
            val r = pk(fs).import(out.archive, "/$to".toPath(), ::ids) as ImportOutcome.Imported
            return ProjectStore.open(fs, r.dir, testConfig(), readOnly = true).fold().state.printReadings.single()
        }
        assertEquals(listOf("36", "31"), printed(ExportProfile.SHARE, "share").rawBytesHex)
        val data = printed(ExportProfile.DATA_ONLY, "data")
        assertEquals(emptyList(), data.rawBytesHex)
        assertEquals("61.25", data.rawText)
    }

    @Test fun saltedAliasesDifferFromOrdinalAliases() = runTest {
        val fs = fakeFs()
        val out = pk(fs).export(source(fs, withPhoto = false), "/out/s.metrologie".toPath(), ExportOptions(ExportProfile.SHARE, salt = "per-export-salt"))
        assertTrue(out.redaction!!.salted)
        val r = pk(fs).import(out.archive, "/recipient".toPath(), ::ids) as ImportOutcome.Imported
        val serial = ProjectStore.open(fs, r.dir, testConfig(), readOnly = true).fold().state.measurements.first().instrument!!.serial!!
        assertTrue(serial.startsWith("instrument-") && serial != "instrument-1")
    }

    @Test fun exportRefusesAProjectWithIntegrityErrors() = runTest {
        val fs = fakeFs()
        val store = source(fs, withPhoto = false)
        fs.write(src / "templates" / fs.list(src / "templates").first().name) { writeUtf8("tampered") }
        val e = kotlin.runCatching { pk(fs).export(store, "/out/x.metrologie".toPath()) }.exceptionOrNull()
        assertIs<ProjectException>(e)
        assertTrue(!fs.exists("/out/x.metrologie".toPath()))
    }
}
