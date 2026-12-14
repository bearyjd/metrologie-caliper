package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.engine.constraints.Templates
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/** Guided plates other than the plain 2x2 through to the exported files, against the real engine's parameter names. */
class PlateGridExportSessionTest {
    /** Invented plate: values the fake caliper reads, whatever the technique the planner asks for. */
    private fun truth(nx: Int, ny: Int, diameter: (Int, Int) -> Double): Map<String, Double> = buildMap {
        put("L", 84.60); put("W", 46.20); put("T", 3.40); put("d", diameter(0, 0))
        put("ex", 8.30); put("ey", 7.10); put("sx", 31.50); put("sy", 29.00)
        for (i in 0 until nx) for (j in 0 until ny) {
            put("x_${i}_$j", 8.30 + i * 31.50); put("y_${i}_$j", 7.10 + j * 29.00); put("d_${i}_$j", diameter(i, j))
        }
    }

    private suspend fun TestScope.exported(nx: Int, ny: Int, truth: Map<String, Double>, relax: List<String> = emptyList()): Pair<Rig, Map<String, String>> {
        val rig = Rig(this)
        val pid = rig.createPlate(nx, ny)
        rig.connect()
        relax.forEach { rig.ok(UserEvent.ToggleAssumption(it, false)) }
        val template = Templates.byId("plate_rect_holes_${nx}x$ny")!!
        var guard = 0
        while (rig.guidance.active != null && guard++ < 80) {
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

    /** y of every mesh vertex strictly inside the plate: only hole rims are there. */
    private fun rimYs(files: Map<String, String>, width: Double) = Regex("<vertex x=\"[^\"]*\" y=\"([^\"]*)\"")
        .findAll(files.ending(".3mf")).map { it.groupValues[1].toDouble() }.filter { it > 0.5 && it < width - 0.5 }.toList()

    @Test fun aThreeByTwoPlateExportsItsGrid() = runTest {
        val (rig, files) = exported(3, 2, truth(3, 2) { _, _ -> 4.70 })
        assertEquals(emptyList(), rig.state.export.refusal)
        val header = files.ending("export.json")
        assertTrue("rect_plate_hole_grid" in header, header)
        val script = files.ending("_build123d.py")
        assertTrue("with Locations((ex + 2 * sx, ey + sy, -1)):" in script, script)
        assertTrue(files.keys.none { it.endsWith(".scad") || it.endsWith("_cadquery.py") })
        val v = rig.guidance.parameters.associate { it.name to it.valueMm }
        val ys = rimYs(files, v.getValue("W"))
        assertTrue(abs(ys.max() - (v.getValue("ey") + v.getValue("sy") + v.getValue("d") / 2)) < 0.01)
    }

    @Test fun aSingleHolePlateExports() = runTest {
        val (rig, files) = exported(1, 1, truth(1, 1) { _, _ -> 4.70 })
        assertEquals(emptyList(), rig.state.export.refusal)
        assertTrue("with Locations((ex, ey, -1)):\n        Cylinder(d_0_0 / 2," in files.ending("_build123d.py"))
    }

    @Test fun aTwoByTwoPlateWithUnequalHolesExportsEveryDiameter() = runTest {
        val truth = truth(2, 2) { i, j -> 4.00 + i + 2 * j }
        val (rig, files) = exported(2, 2, truth, relax = listOf("equal_diameter"))
        assertEquals(emptyList(), rig.state.export.refusal)
        val script = files.ending("_build123d.py")
        for (id in listOf("0_0", "1_0", "0_1", "1_1")) assertTrue("Cylinder(d_$id / 2," in script, script)
        val diameters = rig.guidance.parameters.filter { it.name.matches(Regex("d_._.")) }.map { it.valueMm }
        assertEquals(4, diameters.map { (it * 10).toInt() }.distinct().size, "$diameters")
    }
}
