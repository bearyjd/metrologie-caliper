package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.engine.constraints.Templates
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/** Slot plate, L-bracket and other hole plates from readings to the export, with the engine's own parameter names. Sizes are made up. */
class ExtrudedPartSessionTest {
    private val slot = mapOf("L" to 72.4, "W" to 38.6, "T" to 4.2, "sw" to 6.8, "sl" to 31.4, "ex" to 14.6, "ey" to 15.9)
    private val bracket = mapOf("A" to 52.4, "B" to 37.9, "Wd" to 24.6, "t1" to 3.2, "t2" to 4.1)

    /** Measures [sizes] and exports. [relax] are assumptions turned off first. */
    private suspend fun TestScope.export(request: NewProjectRequest, templateId: String, sizes: Map<String, Double>, relax: List<String> = emptyList()): Pair<Rig, CommandResult> {
        val rig = Rig(this)
        rig.ok(UserEvent.CreateProject(request))
        rig.connect()
        for (a in relax) rig.ok(UserEvent.ToggleAssumption(a, false))
        val template = Templates.byId(templateId)!!
        var guard = 0
        while (rig.guidance.active != null && guard++ < 60) {
            val item = rig.guidance.active!!
            if (rig.state.instruments.first { it.id == SIM }.declaredJaw != item.jaw) rig.ok(UserEvent.DeclareJawMode(SIM, item.jaw))
            rig.press(template.technique(item.techniqueId)!!.expr.eval { sizes.getValue(it) })
            rig.ok(UserEvent.ConfirmCapture(rig.pending.single { it.planItemId == item.id }.id))
        }
        return rig to rig.send(UserEvent.Export())
    }

    @Test fun slotPlateAndBracketAreExported() = runTest {
        for ((id, sizes) in listOf("slot_plate" to slot, "l_bracket" to bracket)) {
            val (rig, result) = export(NewProjectRequest(id, id), id, sizes)
            assertTrue(result.ok, "$id: $result")
            assertEquals(emptyList(), rig.state.export.refusal)
            assertEquals(10, rig.state.export.last!!.files.size, id)
        }
    }

    /** 2 x 2 holes without the shared diameter are not the four-hole plate, and every diameter is in the file. */
    @Test fun aFourHolePlateWithUnequalHolesIsExported() = runTest {
        val sizes = buildMap {
            put("L", 84.6); put("W", 46.2); put("T", 3.4); put("ex", 10.3); put("ey", 9.1); put("sx", 31.5); put("sy", 25.0)
            for (j in 0..1) for (i in 0..1) { put("x_${i}_$j", 10.3 + i * 31.5); put("y_${i}_$j", 9.1 + j * 25.0); put("d_${i}_$j", 4.0 + i + 2 * j) }
        }
        val (rig, result) = export(NewProjectRequest("p", "plate_rect_holes", mapOf("nx" to 2, "ny" to 2)), "plate_rect_holes_2x2", sizes, listOf("equal_diameter"))
        assertTrue(result.ok, "$result")
        val last = rig.state.export.last!!
        val script = rig.reopen(rig.state.project!!.id).readBlob("${last.directory}/${last.files.single { it.path.endsWith(".scad") && "case" !in it.path }.path}").decodeToString()
        assertTrue("[ex + px, ey + py, d_1_1]" in script && Regex("(?m)^d_1_1 = 7;").containsMatchIn(script), script)
    }

    @Test fun readingsThatMakeNoPartAreRefusedWithTheReason() = runTest {
        for ((id, sizes, reason) in listOf(
            Triple("slot_plate", slot + ("sl" to 6.0), "not longer than it is wide"),
            Triple("l_bracket", bracket + ("t2" to 52.4), "does not reach past leg 2"),
        )) {
            val (rig, result) = export(NewProjectRequest(id, id), id, sizes)
            assertFalse(result.ok, id)
            assertTrue(reason in rig.state.export.refusal.single(), "${rig.state.export.refusal}")
        }
    }
}
