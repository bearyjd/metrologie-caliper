package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.engine.constraints.Templates
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/** Guided bored cylinders through to the exported files, against the real engine's parameter names. */
class BoredCylinderExportSessionTest {
    /** Invented part: values the fake caliper reads, whatever the technique the planner asks for. */
    private val truth = mapOf("D" to 31.60, "H" to 47.20, "Di" to 18.40, "Hb" to 29.80)

    private suspend fun TestScope.exported(templateId: String): Pair<Rig, Map<String, String>> {
        val rig = Rig(this)
        val pid = (rig.ok(UserEvent.CreateProject(NewProjectRequest("Spacer", templateId, emptyMap()))) as CommandResult.Done).message!!
        rig.connect()
        val template = Templates.byId(templateId)!!
        var guard = 0
        while (rig.guidance.active != null && guard++ < 30) {
            val item = rig.guidance.active!!
            rig.ok(UserEvent.DeclareJawMode(SIM, item.jaw))
            rig.press(template.technique(item.techniqueId)!!.expr.eval { truth.getValue(it) })
            rig.ok(UserEvent.ConfirmCapture(rig.pending.single { it.planItemId == item.id }.id))
        }
        rig.ok(UserEvent.Export())
        val files = rig.fs.listRecursively(rig.root / pid / "exports").toList().filter { rig.fs.metadata(it).isRegularFile }
        return rig to files.associate { it.name to rig.fs.read(it) { readByteArray() }.decodeToString() }
    }

    private fun Map<String, String>.ending(suffix: String) = entries.single { it.key.endsWith(suffix) }.value

    private fun check(rig: Rig, files: Map<String, String>, templateId: String) {
        assertEquals(emptyList(), rig.state.export.refusal)
        val header = files.ending("export.json")
        assertTrue("\"$templateId\"" in header, header)
        assertTrue(files.keys.none { it.endsWith(".scad") || it.endsWith("_cadquery.py") || it.endsWith(".svg") || it.endsWith(".dxf") })
        val values = rig.guidance.parameters.associate { it.name to it.valueMm }
        for ((name, value) in truth) if (name in values) assertTrue(abs(values.getValue(name) - value) < 0.02, "$name $values")
    }

    @Test fun aHollowCylinderExports() = runTest {
        val (rig, files) = exported("cylinder_hollow")
        check(rig, files, "cylinder_hollow")
        assertTrue("Cylinder(Di / 2, L + 2," in files.ending("_build123d.py"))
    }

    @Test fun aCylinderWithABlindBoreExports() = runTest {
        val (rig, files) = exported("cylinder_hollow_blind")
        check(rig, files, "cylinder_hollow_blind")
        val script = files.ending("_build123d.py")
        assertTrue("with Locations((0, 0, L - Hb)):\n        Cylinder(Di / 2, Hb + 1," in script, script)
        assertTrue("\nHb = 29.8" in script, script)
    }
}
