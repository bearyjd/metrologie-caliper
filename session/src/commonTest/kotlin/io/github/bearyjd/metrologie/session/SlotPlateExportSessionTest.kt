package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.engine.constraints.Templates
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** A guided slot plate through to the exported files, against the real engine's parameter names. */
class SlotPlateExportSessionTest {
    /** Invented part: values the fake caliper reads. The slot is centred across the width, as the template assumes. */
    private val truth = mapOf("L" to 72.40, "W" to 38.60, "T" to 4.20, "sw" to 6.80, "sl" to 31.40, "ex" to 14.60, "ey" to 15.90)

    @Test fun aSlotPlateExports() = runTest {
        val template = Templates.byId("slot_plate")!!
        assertEquals(truth.keys, template.params.mapTo(HashSet()) { it.name })
        assertTrue(TemplateCatalogue.default().templates.single { it.id == "slot_plate" }.exportable)
        val rig = Rig(this)
        val pid = (rig.ok(UserEvent.CreateProject(NewProjectRequest("Guide plate", "slot_plate", emptyMap()))) as CommandResult.Done).message!!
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
        assertTrue("\"templateId\": \"slot_plate\"" in header, header)
        assertTrue(files.keys.none { it.endsWith(".scad") || it.endsWith("_cadquery.py") || it.endsWith(".svg") || it.endsWith(".dxf") })
        val values = rig.guidance.parameters.associate { it.name to it.valueMm }
        assertEquals(truth.keys, values.keys)
        for ((name, value) in truth) assertTrue(abs(values.getValue(name) - value) < 0.02, "$name $values")
        val script = ending("_build123d.py")
        assertTrue("SlotOverall(sl, sw)" in script, script)
    }
}
