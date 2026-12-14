package io.github.bearyjd.metrologie.session

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** Guided 2x2 plate through to the exported files: every measured layout value must reach the geometry. */
class PlateExportTest {
    @Test fun exportedHolesFollowTheMeasuredLayoutNotAnAssumedOne() = runTest {
        val rig = Rig(this)
        val pid = rig.createPlate()
        rig.connect()
        var guard = 0
        while (rig.guidance.active != null && guard++ < 40) rig.measureAndConfirm()
        val v = rig.guidance.parameters.associate { it.name to it.valueMm }
        val ex = v.getValue("ex"); val ey = v.getValue("ey"); val sy = v.getValue("sy"); val d = v.getValue("d")
        assertTrue(abs(ex - ey) > 0.1, "the fixture must tell ex ($ex) from ey ($ey)")
        rig.ok(UserEvent.Export())

        val exports = rig.root / pid / "exports"
        val files = rig.fs.listRecursively(exports).toList()
        fun text(suffix: String) = rig.fs.read(files.single { it.name.endsWith(suffix) }) { readByteArray() }.decodeToString()

        val ys = Regex("<vertex x=\"[^\"]*\" y=\"([^\"]*)\"").findAll(text(".3mf")).map { it.groupValues[1].toDouble() }
            .filter { it > 0.5 && it < v.getValue("W") - 0.5 }.toList()
        assertTrue(abs(ys.min() - (ey - d / 2)) < 0.01, "first row: ${ys.min()} vs ${ey - d / 2}")
        assertTrue(abs(ys.max() - (ey + sy + d / 2)) < 0.01, "second row: ${ys.max()} vs ${ey + sy + d / 2}")

        val script = text("_build123d.py")
        assertFalse(script.lines().any { it.startsWith("ey = ex") }, "a measured ey must not be overwritten")
        assertTrue("ey + py" in script, "second row is placed by the measured pitch")
        assertFalse("ASSUMED (layout convention)" in script)
    }
}
