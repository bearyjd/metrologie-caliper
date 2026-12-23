package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.ExportProfile
import io.github.bearyjd.metrologie.export.Stl
import io.github.bearyjd.metrologie.project.ImportLimits
import io.github.bearyjd.metrologie.project.ZipArchiveCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.Path
import okio.Path.Companion.toPath

/** Sharing one exported file (every share button of the Export and result screens sends [UserEvent.ShareExportFile]). */
class ShareExportFileTest {
    private fun Rig.exportsOnDisk(pid: String) = fs.listRecursively(root / pid / "exports").filter { fs.metadata(it).isRegularFile }.associateWith { fs.read(it) { readByteString() } }

    private suspend fun Rig.shareFile(f: ExportFileView): Path {
        val dest = "/cache/shares/${f.path}".toPath()
        ok(UserEvent.ShareExportFile(state.export.last!!.exportId, f.path, dest))
        return dest
    }

    private suspend fun Rig.exported(block: Boolean): String {
        val pid = if (block) (ok(UserEvent.CreateProject(NewProjectRequest("Block", "block"))) as CommandResult.Done).message!! else createPlate()
        connect()
        if (block) for ((jaw, mm) in generateSequence { guidance.active?.let { it.jaw to it.techniqueId } }.take(12)) {
            ok(UserEvent.DeclareJawMode(SIM, jaw))
            press(when { "L" in mm -> 60.0; "W" in mm -> 40.0; else -> 10.0 })
            pending.lastOrNull()?.let { ok(UserEvent.ConfirmCapture(it.id)) }
        } else while (guidance.active != null) measureAndConfirm()
        ok(UserEvent.Export(ExportRequest()))
        return pid
    }

    /** One serial per way it can be written; all made up. The last ones are too short or too plain to be looked for on their own. */
    private val serials = listOf("SN-12345", "12345678", "AB 12/34\"5", "A<1>&'2'", "7Q4", "60", "PORT")

    @Test
    fun everyFileOfAnExportIsSharedWithoutTheSerialAndTheStoredFilesStay() = runTest {
        for (serial in serials) {
            val a = Rig(this, codec = ZipArchiveCodec, serial = serial)
            val pid = a.exported(block = false)
            val before = a.exportsOnDisk(pid)
            val files = a.state.export.last!!.files
            // The list of kinds a share button exists for: the Export screen offers every file of the bundle.
            assertEquals(setOf("3mf", "csv", "dxf", "json", "py", "scad", "stl", "svg"), files.map { it.path.substringAfterLast('.') }.toSet())
            val named = "(" + serial + ")"
            var storedWithSerial = 0
            for (f in files) {
                val stored = before.getValue(a.root / pid / "exports" / a.state.export.last!!.exportId / f.path)
                val copy = a.fs.read(a.shareFile(f)) { readByteString() }
                val text = unescape(f.path, copy.utf8())
                assertFalse(named in text, "$serial in ${f.path}")
                if (named in unescape(f.path, stored.utf8())) {
                    storedWithSerial++
                    assertTrue("(instrument-1)" in text, "$serial in ${f.path}: ${text.lines().first { "instrument" in it }}")
                } else assertEquals(stored, copy, "${f.path} has nothing to replace")
            }
            assertTrue(storedWithSerial >= 5, "the stored files name the serial $serial ($storedWithSerial)")
            assertEquals(before, a.exportsOnDisk(pid))
            assertNoProblems(a.problems(pid))
        }
    }

    /** What the file says once its own escapes are undone. */
    private fun unescape(path: String, t: String): String = when (path.substringAfterLast('.')) {
        "json" -> t.replace("\\\"", "\"").replace("\\\\", "\\")
        "csv" -> t.replace("\"\"", "\"")
        "svg", "3mf" -> t.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
        else -> t
    }

    @Test
    fun thePhoneCaseFilesAreCoveredToo() = runTest {
        val a = Rig(this, codec = ZipArchiveCodec, serial = "SN-12345")
        val pid = a.exported(block = true)
        val before = a.exportsOnDisk(pid)
        val case = a.state.export.last!!.files.filter { "_phone_case." in it.path }
        assertEquals(setOf("3mf", "scad", "stl"), case.map { it.path.substringAfterLast('.') }.toSet())
        for (f in case) assertFalse("SN-12345" in a.fs.read(a.shareFile(f)) { readByteString() }.utf8(), f.path)
        assertTrue(before.any { (p, b) -> p.name.endsWith("_phone_case.scad") && "SN-12345" in b.utf8() })
        assertNotNull(Stl.parseBinary(a.fs.read(a.shareFile(case.first { it.path.endsWith(".stl") })) { readByteArray() }))
        assertEquals(before, a.exportsOnDisk(pid))
    }

    @Test
    fun onlyTheIdentifierChangesInADataFile() = runTest {
        val a = Rig(this, codec = ZipArchiveCodec, serial = "SN-12345")
        a.exported(block = false)
        for (f in a.state.export.last!!.files.filter { it.path.endsWith(".json") || it.path.endsWith(".csv") || it.path.endsWith(".scad") }) {
            val stored = a.fs.read("/projects/${a.state.project!!.id}/exports/${a.state.export.last!!.exportId}/${f.path}".toPath()) { readUtf8() }
            val copy = a.fs.read(a.shareFile(f)) { readUtf8() }
            assertEquals(stored.replace("SN-12345", "instrument-1").replace("\"redactions\": []", "\"redactions\": [\"instrument.serial\", \"ble.mac\"]"), copy, f.path)
            if (f.path == "export.json") assertEquals(2, Json.parseToJsonElement(copy).jsonObject["redactions"]!!.jsonArray.size)
            if (f.path == "readings.json") assertTrue(Json.parseToJsonElement(copy).jsonObject["measurements"]!!.jsonArray.all { "SN-12345" !in it.jsonObject["instrument"]!!.jsonPrimitive.content })
        }
    }

    @Test
    fun theAliasIsTheOneASharePackageUses() = runTest {
        val a = Rig(this, codec = ZipArchiveCodec, serial = "SN-12345")
        a.exported(block = false)
        val scad = a.state.export.last!!.files.first { it.path.endsWith(".scad") }
        val inFile = Regex("\\((instrument-[0-9]+)\\)").find(a.fs.read(a.shareFile(scad)) { readUtf8() })!!.groupValues[1]
        val archive = "/out/s.zip".toPath()
        a.fs.createDirectories(archive.parent!!)
        a.ok(UserEvent.SharePackage(ExportProfile.SHARE, archive))
        val out = "/unzipped".toPath(); a.fs.createDirectories(out)
        val names = ZipArchiveCodec.extract(a.fs, archive, out, ImportLimits())
        assertTrue(names.any { "\"serial\":\"$inFile\"" in a.fs.read(out / it) { readUtf8() } })
    }

    @Test
    fun aFullPackageKeepsTheOriginalFiles() = runTest {
        val a = Rig(this, codec = ZipArchiveCodec, serial = "SN-12345")
        val pid = a.exported(block = false)
        a.state.export.last!!.files.forEach { a.shareFile(it) }
        val archive = "/out/full.zip".toPath()
        a.fs.createDirectories(archive.parent!!)
        a.ok(UserEvent.SharePackage(ExportProfile.FULL, archive))
        val out = "/unzipped".toPath(); a.fs.createDirectories(out)
        ZipArchiveCodec.extract(a.fs, archive, out, ImportLimits())
        val stored = a.exportsOnDisk(pid)
        assertTrue(stored.values.any { "SN-12345" in it.utf8() })
        for ((p, b) in stored) assertEquals(b, a.fs.read(out / p.relativeTo(a.root / pid)) { readByteString() })
    }

    @Test
    fun whatIsNotAnExportFileIsRefusedAndNothingIsWritten() = runTest {
        val a = Rig(this, codec = ZipArchiveCodec)
        a.exported(block = false)
        val dest = "/cache/shares/x".toPath()
        for (path in listOf("missing.scad", "../../manifest.json", "")) {
            assertIs<CommandResult.Rejected>(a.send(UserEvent.ShareExportFile(a.state.export.last!!.exportId, path, dest)), path)
            assertFalse(a.fs.exists(dest))
        }
    }
}
