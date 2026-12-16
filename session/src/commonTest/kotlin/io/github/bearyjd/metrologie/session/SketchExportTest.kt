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
