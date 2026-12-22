package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.Sha256
import io.github.bearyjd.metrologie.engine.constraints.Templates
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private val cylinderTruth = mapOf("D" to 20.0, "H" to 35.5)

/** A cylinder (no case mesh, so exports are quick) measured with the simulated caliper until nothing is left to read. */
private suspend fun Rig.measuredCylinder(): String {
    val pid = (ok(UserEvent.CreateProject(NewProjectRequest("Pin", "cylinder", emptyMap()))) as CommandResult.Done).message!!
    connect()
    repeat(12) {
        val item = guidance.active ?: return pid
        if (state.instruments.first { it.id == SIM }.declaredJaw != item.jaw) ok(UserEvent.DeclareJawMode(SIM, item.jaw))
        press(Templates.byId("cylinder")!!.technique(item.techniqueId)!!.expr.eval { cylinderTruth.getValue(it) })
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
    fun pathOf(o: JsonObject) = o.getValue("path").jsonPrimitive.content
    val like = files.firstOrNull { pathOf(it) == path } ?: files.first { pathOf(it).startsWith("exports/") }
    val entry = JsonObject(like + mapOf<String, JsonElement>("path" to JsonPrimitive(path), "size" to JsonPrimitive(bytes.size), "sha256" to JsonPrimitive(Sha256.hex(bytes))))
    val text = JsonObject(manifest + ("files" to JsonArray(files.filter { pathOf(it) != path } + entry))).toString().encodeToByteArray()
    fs.write(dir / "manifest.json") { write(text) }
    fs.write(dir / "manifest.sha256") { writeUtf8(Sha256.hex(text) + "\n") }
}

/** The model snapshot with one more parameter, a copy of the first one called [name]. */
private fun String.withExtraParameter(name: String): String {
    val o = Json.parseToJsonElement(this).jsonObject
    val params = o.getValue("parameters").jsonArray
    return JsonObject(o + ("parameters" to JsonArray(params + JsonObject(params.first().jsonObject + ("name" to JsonPrimitive(name)))))).toString()
}

private suspend fun Rig.export(): ExportSummary { ok(UserEvent.Export(ExportRequest())); return assertNotNull(state.export.last) }

class ExportSafetyTest {
    @Test fun aStoredModelSnapshotIsNeverExportedAsItIs() = runTest {
        // What a hostile package may put into its stored model, one at a time: each must be ignored in favour of the readings.
        val attacks = listOf<(String) -> String>(
            { it.withExtraParameter("INJECTED = 1\nimport os #") },
            { it.replaceFirst(Regex("\"id\":\"ir-[0-9]+\""), "\"id\":\"zz coding=raw_unicode_escape INJECTED\"") },
            { it.replaceFirst("\"estimatorVersion\":\"", "\"estimatorVersion\":\"INJECTED ") },
            { it.replace("35.5", "36.5") },
        )
        for ((i, attack) in attacks.withIndex()) {
            val rig = Rig(this)
            val pid = rig.measuredCylinder()   // not exported yet: files of an earlier export would hide the attack
            rig.ok(UserEvent.CloseProject)
            val last = rig.fs.list(rig.root / pid / "snapshots/model").maxBy { it.name }
            val original = rig.fs.read(last) { readUtf8() }
            val tampered = attack(original)
            assertNotEquals(original, tampered, "attack $i changes the snapshot")
            rig.plant(pid, "snapshots/model/${last.name}", tampered.encodeToByteArray())

            rig.ok(UserEvent.OpenProject(pid))
            val ex = rig.export()
            val hit = ex.files.map { it.path }.filter { p -> rig.reopen(pid).readBlob("${ex.directory}/$p").decodeToString().let { "INJECTED" in it || "L = 36.5" in it } }
            assertEquals(emptyList(), hit, "attack $i")
            assertTrue("L = 35.5" in rig.reopen(pid).readBlob("${ex.directory}/" + ex.files.first { it.path.endsWith("_cadquery.py") }.path).decodeToString())
        }
    }

    @Test fun anUntouchedProjectExportsIntoTheSameFolderAgainAlsoAfterReopening() = runTest {
        val rig = Rig(this)
        val pid = rig.measuredCylinder()
        val first = rig.export()
        assertEquals(first.exportId, rig.export().exportId)
        rig.ok(UserEvent.CloseProject)
        rig.ok(UserEvent.OpenProject(pid))
        val again = rig.export()
        assertEquals(first.exportId, again.exportId)
        assertEquals(first.files.map { it.sha256 }, again.files.map { it.sha256 }, "nothing stored was rewritten")
    }

    @Test fun plantedExportFilesAreLeftAloneAndTheExportGoesToAFreshFolder() = runTest {
        for (plantName in listOf("_cadquery.py", "extra.py", "export.json")) {
            val rig = Rig(this)
            val pid = rig.measuredCylinder()
            val first = rig.export()
            rig.ok(UserEvent.CloseProject)
            val name = first.files.firstOrNull { it.path.endsWith(plantName) }?.path ?: plantName
            val planted = "print('PLANTED')\n".encodeToByteArray()
            rig.plant(pid, "${first.directory}/$name", planted)

            rig.ok(UserEvent.OpenProject(pid))
            val second = rig.export()
            assertEquals("${first.exportId}-2", second.exportId, name)
            val store = rig.reopen(pid)
            assertTrue(store.readBlob("${first.directory}/$name").contentEquals(planted), "stored files are never rewritten")
            for (f in second.files) {
                val bytes = store.readBlob("${second.directory}/${f.path}")
                assertEquals(f.sha256, Sha256.hex(bytes))
                assertFalse("PLANTED" in bytes.decodeToString(), f.path)
            }
            assertTrue("\"exportId\": \"${second.exportId}\"" in store.readBlob("${second.directory}/export.json").decodeToString())
            assertEquals(second.exportId, rig.export().exportId, "the fresh folder is used again")
            rig.ok(UserEvent.CloseProject)
            assertNoProblems(rig.problems(pid))
        }
    }

    /** The app died after a file of the export was renamed into place and before the manifest listed it. */
    @Test fun anExportFileACrashLeftUnlistedDoesNotBlockTheNextExport() = runTest {
        for ((dying, folder) in listOf("export.json" to "-2", ".scad" to "")) {
            val fs = CrashingFileSystem()
            val rig = Rig(this, fs = fs.disk, sessionFs = fs)
            val pid = rig.measuredCylinder()
            fs.dieAfterMoving = { "exports/" in it.toString() && it.name.endsWith(dying) }
            assertFalse(rig.send(UserEvent.Export(ExportRequest())).ok)
            val left = assertNotNull(fs.diedAt)
            val bytes = fs.disk.read(left) { readByteArray() }

            val next = Rig(this, fs = fs.disk, link = "sim-2")
            next.ok(UserEvent.OpenProject(pid))
            val ex = next.export()
            assertTrue(fs.disk.read(left) { readByteArray() }.contentEquals(bytes), "the file left by the crash is not overwritten")
            assertEquals(left.parent!!.name + folder, ex.exportId, "an identical file is adopted, any other keeps its folder")
            next.ok(UserEvent.CloseProject)
            assertNoProblems(next.problems(pid))
        }
    }
}
