package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.export.CaseCutout
import io.github.bearyjd.metrologie.export.CaseSketch
import io.github.bearyjd.metrologie.export.CutoutRole
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Sketch -> session -> export, end to end on the JVM: the saved (ESTIMATED, PROPOSED) sketch reaches the case files. */
class SketchExportTest {
    private val cam = CaseCutout(CutoutRole.CAMERA, -70.0, -30.0, -45.0, -8.0)

    private suspend fun Rig.measuredPhone(): String {
        val id = (ok(UserEvent.CreateProject(NewProjectRequest("Phone case", "block"))) as CommandResult.Done).message!!
        connect()
        var guard = 0
        while (state.guidance!!.status == io.github.bearyjd.metrologie.core.model.ModelStatus.UNDER_CONSTRAINED && guard++ < 20) {
            val item = assertNotNull(guidance.active)
            if (state.instruments.first { it.id == SIM }.declaredJaw != item.jaw) ok(UserEvent.DeclareJawMode(SIM, item.jaw))
            press(when { item.label.startsWith("length") -> 150.0; item.label.startsWith("width") -> 72.0; else -> 8.0 })
            ok(UserEvent.ConfirmCapture(pending.single { it.planItemId == item.id }.id))
        }
        return id
    }

    private fun Rig.exportFile(id: String, suffix: String): ByteArray {
        val last = assertNotNull(state.export.last)
        val path = last.files.single { it.path.endsWith(suffix) }.path
        return reopen(id).readBlob("${last.directory}/$path")
    }

    @Test fun savedSketchReachesTheOpenScadAndTheStl() = runTest {
        val rig = Rig(this)
        val id = rig.measuredPhone()
        rig.ok(UserEvent.Export())
        val plainScad = rig.exportFile(id, "_phone_case.scad").decodeToString()
        val plainStl = rig.exportFile(id, "_phone_case.stl")
        assertTrue(plainScad.contains("corner = 8;") && plainScad.contains("NOT included"), "no sketch: plain case")

        rig.ok(UserEvent.SaveSketch(CaseSketch(11.0, listOf(cam))))
        rig.ok(UserEvent.Export())
        val scad = rig.exportFile(id, "_phone_case.scad").decodeToString()
        assertTrue(scad.contains("corner = 11;") && scad.contains("ESTIMATED"), scad.take(600))
        assertFalse(scad.contains("NOT included"))
        assertFalse(plainStl.contentEquals(rig.exportFile(id, "_phone_case.stl")), "cut-out and radius change the mesh")
        // Status stays honest: the sketch adds no uncertainty and the export is still labelled placeholder.
        assertTrue(assertNotNull(rig.state.export.last).placeholderLabelled)
    }

    /** The stored export.json of the last export, as the set of (path, sha256) it lists. */
    private fun listedInHeader(header: String): Set<Pair<String, String>> =
        Regex(""""path": "([^"]+)",\s*"size": \d+,\s*"sha256": "([0-9a-f]{64})"""").findAll(header).map { it.groupValues[1] to it.groupValues[2] }.toSet()

    @Test fun theStoredHeaderListsEveryFileInItsFolderAlsoAfterASecondExport() = runTest {
        val rig = Rig(this)
        val id = rig.measuredPhone()
        suspend fun check(round: String) {
            rig.ok(UserEvent.Export())
            val last = assertNotNull(rig.state.export.last)
            val store = rig.reopen(id)
            val stored = store.blobs("export").filter { it.path.startsWith(last.directory + "/") }
            val others = stored.filter { !it.path.endsWith("/export.json") }.map { it.path.removePrefix(last.directory + "/") to it.sha256 }.toSet()
            assertTrue(others.any { it.first.endsWith("_phone_case.3mf") } && others.any { it.first.endsWith("_phone_case.stl") }, "$round: $others")
            // every file in the folder is in the stored header with the hash of the stored bytes, and the header lists nothing else
            assertEquals(others, listedInHeader(store.readBlob("${last.directory}/export.json").decodeToString()), round)
            // the result card names the stored files: the hash it shows for each one, export.json included, is the hash on disk
            assertEquals(stored.map { it.path.removePrefix(last.directory + "/") to it.sha256 }.toSet(), last.files.map { it.path to it.sha256 }.toSet(), round)
            assertEquals(stored.map { it.size }.sorted(), last.files.map { it.sizeBytes.toLong() }.sorted(), round)
        }
        check("first export")
        // Nothing changed: the same id and folder. The stored files are kept (export.json would differ: it holds the manifest hash).
        check("second export")
    }

    @Test fun aFolderIsReusedOnlyWhenItHoldsExactlyThisExport() {
        val dir = "exports/ex-0"
        val new = mapOf("p.scad" to "a", "p_phone_case.stl" to "b", "p_phone_case.3mf" to "c", "export.json" to "new")
        val whole = new.mapKeys { "$dir/${it.key}" }
        fun header(manifest: Char, extra: String = "") = "{\n  \"manifestSha256\": \"${manifest.toString().repeat(64)}\"$extra\n}"
        fun differ(stored: Map<String, String>, old: String = header('1')) = foldersDiffer(stored, dir, new, { old }, { header('2') })

        assertFalse(differ(emptyMap()), "nothing stored")
        assertFalse(differ(mapOf("exports/ex-1/export.json" to "x", "exports/ex-01/p.scad" to "x")), "another folder")
        assertFalse(differ(whole + ("$dir/export.json" to "old")), "the header differs in the manifest hash only")
        assertFalse(differ(whole - "$dir/export.json" - "$dir/p_phone_case.stl"), "a store that stopped before its last file is completed")
        assertTrue(differ(whole, header('1', ",\n  \"warning\": null")), "the header says something else")
        assertTrue(differ(whole, ""), "the header cannot be read")
        // a bundle from before the case 3MF: the 3MF would not be in the stored export.json
        assertTrue(differ(whole - "$dir/p_phone_case.3mf"))
        assertTrue(differ(whole + ("$dir/p.scad" to "planted")))
        assertTrue(differ(whole + ("$dir/extra.py" to "planted")))
        assertTrue(differ(mapOf("$dir/p.scad" to "planted")), "also without a header")
        assertTrue(differ(mapOf("exports/EX-0/p.scad" to "a")), "a folder that differs in case only")
        assertTrue(differ(mapOf(dir to "a file where the folder belongs")))
    }

    @Test fun aSketchThatDoesNotFitIsLeftOutWithAWarningAndEverythingElseIsExported() = runTest {
        val rig = Rig(this)
        val id = rig.measuredPhone()
        // Passes the dimension-free check at save time, but is outside a 150 x 72 mm phone.
        rig.ok(UserEvent.SaveSketch(CaseSketch(8.0, listOf(CaseCutout(CutoutRole.PORT, 300.0, 0.0, 310.0, 10.0)))))
        val r = rig.send(UserEvent.Export())
        assertTrue(r is CommandResult.Done, r.toString())
        val last = assertNotNull(rig.state.export.last)
        assertTrue(last.statement.contains("photo sketch not applied") && last.statement.contains("outside the phone"), last.statement)
        assertTrue(last.files.any { it.path.endsWith("_phone_case.stl") } && last.files.any { it.path.endsWith(".3mf") } && last.files.any { it.path == "export.json" })
        assertTrue(rig.exportFile(id, "_phone_case.scad").decodeToString().contains("NOT included"))
    }

    @Test fun aTappedShapeReachesTheScriptTheStlAndThe3mfAfterReopening() = runTest {
        val rig = Rig(this)
        val id = rig.measuredPhone()
        val shape = CaseCutout.polygon(CutoutRole.CAMERA, listOf(-70.0 to -30.0, -45.0 to -30.0, -45.0 to -20.0, -58.0 to -20.0, -58.0 to -8.0, -70.0 to -8.0).map { io.github.bearyjd.metrologie.export.OutlinePointMm(it.first, it.second) })
        rig.ok(UserEvent.SaveSketch(CaseSketch(11.0, listOf(cam))))
        rig.ok(UserEvent.Export())
        val boxStl = rig.exportFile(id, "_phone_case.stl")
        rig.ok(UserEvent.SaveSketch(CaseSketch(11.0, listOf(shape))))
        rig.ok(UserEvent.CloseProject)
        rig.ok(UserEvent.OpenProject(id))
        rig.ok(UserEvent.Export())
        assertFalse(assertNotNull(rig.state.export.last).statement.contains("not applied"))
        assertTrue(rig.exportFile(id, "_phone_case.scad").decodeToString().contains("[cx - (-58), cy - (-20)]"))
        val stl = rig.exportFile(id, "_phone_case.stl")
        assertFalse(boxStl.contentEquals(stl), "the shape is not cut as its bounding box")
        assertTrue(io.github.bearyjd.metrologie.export.Stl.parseBinary(stl)!!.validate().valid)
        assertTrue(rig.exportFile(id, "_phone_case.3mf").isNotEmpty())
    }

    @Test fun sketchSavedBeforeMeasuringSurvivesIntoTheExport() = runTest {
        val rig = Rig(this)
        val id = (rig.ok(UserEvent.CreateProject(NewProjectRequest("Phone case", "block"))) as CommandResult.Done).message!!
        rig.ok(UserEvent.SaveSketch(CaseSketch(9.0, listOf(cam))))
        assertEquals(CaseSketch(9.0, listOf(cam)), rig.state.sketch)
        rig.ok(UserEvent.CloseProject)
        rig.ok(UserEvent.OpenProject(id))
        assertEquals(CaseSketch(9.0, listOf(cam)), rig.state.sketch)
    }
}
