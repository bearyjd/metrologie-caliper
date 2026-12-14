package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.engine.constraints.Templates
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** A guided stepped shaft through to the exported files, against the real engine's parameter names. */
class SteppedShaftExportSessionTest {
    /** Invented part: values the fake caliper reads. */
    private val truth = mapOf("D_1" to 17.40, "l_1" to 14.30, "D_2" to 24.80, "l_2" to 22.70, "D_3" to 14.60, "l_3" to 16.10)

    @Test fun aSteppedShaftExports() = runTest {
        val template = Templates.byId("stepped_shaft_3")!!
        assertEquals(truth.keys, template.params.mapTo(HashSet()) { it.name })
        assertTrue(TemplateCatalogue.default().templates.single { it.id == "stepped_shaft" }.exportable)
        val rig = Rig(this)
        val pid = (rig.ok(UserEvent.CreateProject(NewProjectRequest("Pin", "stepped_shaft", mapOf("steps" to 3)))) as CommandResult.Done).message!!
        rig.connect()
        var guard = 0
        while (rig.guidance.active != null && guard++ < 30) {
            val item = rig.guidance.active!!
            rig.ok(UserEvent.DeclareJawMode(SIM, item.jaw))
            rig.press(template.technique(item.techniqueId)!!.expr.eval { truth.getValue(it) })
            rig.ok(UserEvent.ConfirmCapture(rig.pending.single { it.planItemId == item.id }.id))
        }
        rig.ok(UserEvent.Export())
        assertEquals(emptyList(), rig.state.export.refusal)
        val files = rig.fs.listRecursively(rig.root / pid / "exports").toList().filter { rig.fs.metadata(it).isRegularFile }
            .associate { it.name to rig.fs.read(it) { readByteArray() }.decodeToString() }
        fun ending(suffix: String) = files.entries.single { it.key.endsWith(suffix) }.value

        val header = ending("export.json")
        assertTrue("\"templateId\": \"stepped_shaft_3\"" in header, header)
        assertTrue(files.keys.none { it.endsWith(".scad") || it.endsWith("_cadquery.py") || it.endsWith(".svg") || it.endsWith(".dxf") })
        val values = rig.guidance.parameters.associate { it.name to it.valueMm }
        assertEquals(truth.keys, values.keys)
        for ((name, value) in truth) assertTrue(abs(values.getValue(name) - value) < 0.05, "$name $values")
        val script = ending("_build123d.py")
        assertTrue("Cylinder(D_3 / 2, l_3" in script, script)
    }
}
