package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.Sha256
import io.github.bearyjd.metrologie.engine.constraints.Templates
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.ForwardingFileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem

private val blockTruth = mapOf("L" to 60.0, "W" to 40.0, "T" to 20.0)

/** A block project measured with the simulated caliper until nothing is left to read. */
private suspend fun Rig.measuredBlock(): String {
    val pid = (ok(UserEvent.CreateProject(NewProjectRequest("Block", "block", emptyMap()))) as CommandResult.Done).message!!
    connect()
    repeat(12) {
        val item = guidance.active ?: return pid
        if (state.instruments.first { it.id == SIM }.declaredJaw != item.jaw) ok(UserEvent.DeclareJawMode(SIM, item.jaw))
        press(Templates.byId("block")!!.technique(item.techniqueId)!!.expr.eval { blockTruth.getValue(it) })
        ok(UserEvent.ConfirmCapture(pending.single { it.planItemId == item.id }.id))
    }
    return pid
}

/** Writes [bytes] at [path] of a closed project and makes the manifest agree, as a crafted package would. */
private fun Rig.plant(pid: String, path: String, bytes: ByteArray) {
    val dir = root / pid
    fs.createDirectories((dir / path).parent!!)
    fs.write(dir / path) { write(bytes) }
    val manifest = Json.parseToJsonElement(fs.read(dir / "manifest.json") { readUtf8() }).jsonObject
    val files = manifest.getValue("files").jsonArray.map { it.jsonObject }
    val template = files.firstOrNull { it.getValue("path").jsonPrimitive.content == path }
        ?: files.first { it.getValue("path").jsonPrimitive.content.startsWith("exports/") }
    val entry = JsonObject(template + mapOf<String, JsonElement>("path" to JsonPrimitive(path), "size" to JsonPrimitive(bytes.size), "sha256" to JsonPrimitive(Sha256.hex(bytes))))
    val next = files.filter { it.getValue("path").jsonPrimitive.content != path } + entry
    val text = JsonObject(manifest + ("files" to JsonArray(next))).toString().encodeToByteArray()
    fs.write(dir / "manifest.json") { write(text) }
    fs.write(dir / "manifest.sha256") { writeUtf8(Sha256.hex(text) + "\n") }
}

private fun Rig.text(path: Path): String = fs.read(path) { readUtf8() }

private suspend fun Rig.export(): ExportSummary {
    ok(UserEvent.Export(ExportRequest()))
    return assertNotNull(state.export.last)
}

/** Runs blocks in place and says whether one of them is running: the session's worker, made visible. */
private class MarkingWorker : CoroutineDispatcher() {
    var inside = false
    override fun dispatch(context: CoroutineContext, block: Runnable) {
        inside = true
        try { block.run() } finally { inside = false }
    }
}

class AuditFixTest {
    @Test
    fun exportWritesOnTheWorkerAndNotOnTheCaller() = runTest {
        val worker = MarkingWorker()
        val disk = FakeFileSystem().also { it.createDirectories("/".toPath()) }
        val writes = ArrayList<Boolean>()
        val watched = object : ForwardingFileSystem(disk) {
            override fun onPathParameter(path: Path, functionName: String, parameterName: String): Path {
                if ("/exports/" in path.toString()) writes += worker.inside
                return path
            }
        }
        val rig = Rig(this, fs = disk, sessionFs = watched, worker = worker)
        rig.measuredBlock()
        rig.export()
        assertTrue(writes.isNotEmpty() && writes.all { it })
    }

    @Test
    fun aModelSnapshotFromDiskIsNeverExported() = runTest {
        val rig = Rig(this)
        val pid = rig.measuredBlock()
        val first = rig.export()
        rig.ok(UserEvent.CloseProject)

        val snapshots = rig.root / pid / "snapshots/model"
        val last = rig.fs.list(snapshots).maxBy { it.name }
        val original = rig.text(last)
        val id = last.name.removeSuffix(".json")
        val tampered = original
            .replace("\"id\":\"$id\"", "\"id\":\"zz coding=raw_unicode_escape\"")
            .replace("\"estimatorVersion\":\"", "\"estimatorVersion\":\"\\\\u000aimport os #")
            .replace("60.0", "61.5")
        assertTrue("raw_unicode_escape" in tampered && "import os" in tampered, original)
        rig.plant(pid, "snapshots/model/${last.name}", tampered.encodeToByteArray())

        rig.ok(UserEvent.OpenProject(pid))
        val second = rig.export()
        val dir = rig.root / pid / second.directory
        for (f in second.files) {
            val body = rig.text(dir / f.path)
            assertFalse("raw_unicode_escape" in body, f.path)
            assertFalse("import os" in body, f.path)
            assertFalse("61.5" in body && f.path.endsWith(".py"), f.path)
        }
        assertTrue(first.files.isNotEmpty())
    }

    @Test
    fun anExportOverwritesWhateverWasListedInItsFolder() = runTest {
        val rig = Rig(this)
        val pid = rig.measuredBlock()
        val first = rig.export()
        rig.ok(UserEvent.CloseProject)

        val script = first.files.first { it.path.endsWith("_build123d.py") }
        // Files on disk that the manifest does not list, one of them a directory where a file belongs.
        rig.fs.write(rig.root / pid / first.directory / "unlisted.py") { writeUtf8("print('PLANTED')") }
        rig.fs.delete(rig.root / pid / first.directory / "readings.csv")
        rig.plant(pid, "${first.directory}/${script.path}", "print('PLANTED')\n".encodeToByteArray())
        rig.plant(pid, "${first.directory}/extra.py", "print('PLANTED')\n".encodeToByteArray())

        rig.ok(UserEvent.OpenProject(pid))
        rig.fs.createDirectories(rig.root / pid / first.directory / "readings.csv" / "x")
        val second = rig.export()
        assertEquals(first.exportId, second.exportId)
        assertFalse(rig.fs.exists(rig.root / pid / second.directory / "unlisted.py"))
        for (f in second.files) assertEquals(f.sha256, Sha256.hex(rig.fs.read(rig.root / pid / second.directory / f.path) { readByteArray() }), f.path)
        assertFalse(rig.fs.exists(rig.root / pid / second.directory / "extra.py"))
        rig.ok(UserEvent.CloseProject)
        assertNoProblemsExceptHistoricSnapshots(rig.problems(pid))
    }

    @Test
    fun correctingEverySimulatedReadingKeepsTheSyntheticLabel() = runTest {
        val rig = Rig(this)
        val pid = rig.measuredBlock()
        for (c in rig.state.captures) rig.ok(UserEvent.CorrectCapture(c.id, c.valueText))
        assertTrue(rig.state.captures.all { it.method.name == "MANUAL_ENTRY" })
        val ex = rig.export()
        val dir = rig.root / pid / ex.directory
        assertTrue("\"synthetic\": true" in rig.text(dir / "export.json"))
        assertTrue("\"synthetic\": true" in rig.text(dir / "readings.json"))
        assertTrue("# SYNTHETIC" in rig.text(dir / "readings.csv"))
        for (f in ex.files.filter { it.path.endsWith(".py") || it.path.endsWith(".scad") }) assertTrue("SYNTHETIC" in rig.text(dir / f.path), f.path)
    }

    @Test
    fun snapshotsAreNumberedPastFilesACrashLeftUnlisted() = runTest {
        val rig = Rig(this)
        val pid = rig.createPlate()
        rig.connect()
        rig.measureAndConfirm()
        rig.ok(UserEvent.CloseProject)

        val listed = rig.reopen(pid).blobs().mapNotNull { Regex("snapshots/(?:plan/ps|model/ir)-([0-9]+)\\.json").matchEntire(it.path)?.groupValues?.get(1)?.toInt() }
        assertTrue(listed.isNotEmpty())
        val n = listed.max() + 1
        // The app died after the snapshot files were renamed into place and before the manifest was checkpointed.
        rig.fs.write(rig.root / pid / "snapshots/plan/ps-${n.toString().padStart(4, '0')}.json") { writeUtf8("{\"crashed\":true}") }
        rig.fs.write(rig.root / pid / "snapshots/model/ir-${n.toString().padStart(4, '0')}.json") { writeUtf8("{\"crashed\":true}") }

        rig.ok(UserEvent.OpenProject(pid))
        rig.connect()
        rig.measureAndConfirm()
        assertEquals(emptyList(), rig.problems(pid).map { it.message })
    }
}
