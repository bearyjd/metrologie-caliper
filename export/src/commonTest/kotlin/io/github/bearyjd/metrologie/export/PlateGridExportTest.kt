package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.DiscreteChoice
import io.github.bearyjd.metrologie.core.model.EvidenceKind
import io.github.bearyjd.metrologie.core.model.EvidenceRef
import io.github.bearyjd.metrologie.core.model.ModelIR
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.TemplateInstance
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.geometry.HoleSpec
import io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** A hole-grid model with invented sizes, see [syntheticModel]. */
internal fun gridModel(
    nx: Int, ny: Int, values: Map<String, Double>,
    discrete: Map<String, String> = mapOf("nx" to "$nx", "ny" to "$ny"),
): ExportModel = syntheticModel(PartGeometry.PLATE_GRID, values, discrete)

/**
 * A model with invented sizes, resolved the way an export resolves one: the readings it cites are simulated, so it is
 * labelled SYNTHETIC.
 */
internal fun syntheticIr(templateId: String, values: Map<String, Double>): ModelIR {
    val block = GoldenProjects.block()
    val base = block.state.modelIRs.single()
    val state = base.parameters.first()
    val cited = block.state.measurements.first()
    return base.copy(
        id = "ir-0001", templateId = templateId, status = ModelStatus.DETERMINED_UNVERIFIED, assumptions = emptyList(),
        parameters = values.map { (name, v) ->
            state.copy(
                name = name, posterior = state.posterior.copy(mean = v, sigma = 0.02), valueClass = ValueClass.MEASURED,
                evidence = listOf(EvidenceRef(EvidenceKind.MEASUREMENT, cited.id.v)),
            )
        },
    )
}

internal fun syntheticModel(templateId: String, values: Map<String, Double>, discrete: Map<String, String> = emptyMap()): ExportModel {
    val block = GoldenProjects.block()
    val ir = syntheticIr(templateId, values)
    val instance = TemplateInstance(
        "ti-0001", 1, templateId, ir.templateHash,
        discrete.mapValues { DiscreteChoice(it.value, Confirmation.CONFIRMED_BY_USER, ValueSource.USER_ASSUMPTION) },
    )
    return ExportModel.from(ir, instance, listOf(block.state.measurements.first()))
}

/** A regular grid as the engine lists it: the grid parameters and every hole tied to them. */
internal fun tiedValues(
    nx: Int, ny: Int, l: Double = 84.6, w: Double = 46.2, t: Double = 3.4, d: Double = 4.7,
    ex: Double = 8.3, ey: Double = 7.1, sx: Double = 31.5, sy: Double = 29.0,
): Map<String, Double> = buildMap {
    put("L", l); put("W", w); put("T", t)
    if (nx * ny > 1) put("d", d)
    put("ex", ex); put("ey", ey)
    if (nx > 1) put("sx", sx)
    if (ny > 1) put("sy", sy)
    for (j in 0 until ny) for (i in 0 until nx) {
        put("x_${i}_$j", ex + i * sx); put("y_${i}_$j", ey + j * sy); put("d_${i}_$j", d)
    }
}

/** 2 x 3 holes with both assumptions relaxed: every centre and diameter is its own value. */
internal val FREE_2X3: Map<String, Double> = buildMap {
    put("L", 70.0); put("W", 66.0); put("T", 3.0)
    val holes = listOf(
        Triple(9.0, 8.0, 4.0), Triple(57.0, 9.5, 6.0),
        Triple(11.0, 31.0, 5.0), Triple(55.0, 33.0, 7.0),
        Triple(10.0, 56.0, 3.0), Triple(58.5, 54.0, 8.0),
    )
    holes.forEachIndexed { k, (x, y, d) ->
        val id = "${k % 2}_${k / 2}"
        put("x_$id", x); put("y_$id", y); put("d_$id", d)
    }
}

private fun round3(v: Double) = kotlin.math.round(v * 1000) / 1000

class PlateGridExportTest {
    private fun grid(m: ExportModel) = PartGeometry.from(m) as PartGeometry.PlateGrid

    private fun refused(m: ExportModel): String = assertFailsWith<ExportRefused> { PartGeometry.from(m) }.reasons.joinToString()

    /** Every ring of hole (x, y, d) is in the mesh: vertices at that radius, on the top and the bottom face. */
    private fun assertHolesInMesh(g: PartGeometry.PlateGrid) {
        val mesh = g.mesh()
        assertTrue(mesh.validate().valid, "${g.nx}x${g.ny}: ${mesh.validate().problems}")
        for (h in g.holes) {
            val rim = (0 until mesh.vertexCount).map { mesh.vertex(it) }
                .filter { abs(hypot(it.x - h.cx, it.y - h.cy) - h.diameter / 2) < 1e-9 }
            assertTrue(rim.size >= 16 && rim.any { it.z == 0.0 } && rim.any { it.z == g.t }, "no rim for $h: ${rim.size}")
        }
        assertEquals(g.analyticVolume(), mesh.signedVolume(), g.analyticVolume() * 2e-3)
        val size = mesh.bounds()
        assertEquals(listOf(g.l, g.w, g.t), listOf(size.max.x - size.min.x, size.max.y - size.min.y, size.max.z - size.min.z))
    }

    @Test fun everyGridSizeOfTheCatalogueBuildsAValidMesh() {
        for (nx in 1..6) for (ny in 1..6) {
            val values = tiedValues(nx, ny, l = 100.0, w = 90.0, d = 6.0, ex = 8.0, ey = 7.0, sx = 14.0, sy = 13.0)
            val g = grid(gridModel(nx, ny, values))
            assertEquals(nx * ny, g.holes.size)
            assertEquals((100.0 * 90.0 - nx * ny * PI * 9.0) * 3.4, g.analyticVolume(), 1e-9)
            assertHolesInMesh(g)
        }
    }

    @Test fun aTiedGridPutsEveryParameterIntoTheGeometry() {
        val g = grid(gridModel(3, 2, tiedValues(3, 2)))
        assertEquals(Triple(84.6, 46.2, 3.4), g.boundingSize())
        assertEquals(
            listOf(8.3 to 7.1, 39.8 to 7.1, 71.3 to 7.1, 8.3 to 36.1, 39.8 to 36.1, 71.3 to 36.1).map { (x, y) -> round3(x) to round3(y) },
            g.holes.map { round3(it.cx) to round3(it.cy) },
        )
        assertTrue(g.holes.all { it.diameter == 4.7 })
        assertHolesInMesh(g)
    }

    @Test fun relaxedHolesKeepTheirOwnCentreAndDiameter() {
        val g = grid(gridModel(2, 3, FREE_2X3))
        assertEquals(HoleSpec(57.0, 9.5, 6.0), g.holes[1])
        assertEquals(HoleSpec(10.0, 56.0, 3.0), g.holes[4])
        assertHolesInMesh(g)
        val script = Scripts.build123d(gridModel(2, 3, FREE_2X3))
        for (k in 0 until 6) {
            val id = "${k % 2}_${k / 2}"
            assertTrue("with Locations((x_$id, y_$id, -1)):\n        Cylinder(d_$id / 2, T + 2," in script, script)
        }
    }

    @Test fun aPlateWithOneLargerHoleIsExported() {
        val values = tiedValues(2, 3, l = 26.0, w = 34.0, d = 3.2, ex = 8.0, ey = 7.0, sx = 10.0, sy = 10.0) - "d" + ("d_1_1" to 8.0)
        val m = gridModel(2, 3, values)
        assertHolesInMesh(grid(m))
        val bundle = ExportSuite.generate(m, ExportContext("foss", null, "test", createdWall = "2026-12-14T00:00:00Z"))
        assertTrue(bundle.files.any { it.path == "ir-0001.stl" })
    }

    /** A hole too small to have a polygon: the grid rules allow it, the mesh cannot be built. */
    @Test fun aMeshThatCannotBeBuiltRefusesTheExportWithAReason() {
        val m = gridModel(2, 3, FREE_2X3 + ("d_1_0" to 1e-18))
        val refusal = assertFailsWith<ExportRefused> {
            ExportSuite.generate(m, ExportContext("foss", null, "test", createdWall = "2026-12-14T00:00:00Z"))
        }
        assertTrue("part mesh could not be built" in refusal.reasons.joinToString(), refusal.reasons.joinToString())
    }

    @Test fun aTiedScriptPlacesHolesByTheGridParameters() {
        val script = Scripts.build123d(gridModel(3, 2, tiedValues(3, 2)))
        for (at in listOf("ex, ey", "ex + sx, ey", "ex + 2 * sx, ey", "ex, ey + sy", "ex + sx, ey + sy", "ex + 2 * sx, ey + sy"))
            assertTrue("with Locations(($at, -1)):\n        Cylinder(d / 2, T + 2," in script, script)
        assertTrue("ASSUMED (layout convention)" !in script)
    }

    @Test fun aGridValueThatDisagreesWithTheHolesIsRefused() {
        val values = tiedValues(3, 2)
        for (name in values.keys - setOf("L", "W", "T")) {
            val reason = refused(gridModel(3, 2, values + (name to values.getValue(name) + 0.01)))
            assertTrue("disagree" in reason, "$name: $reason")
        }
    }

    @Test fun aParameterThatWouldNotReachTheGeometryIsRefused() {
        for (stray in listOf("x_3_0", "d_0_2", "px", "r"))
            assertTrue(stray in refused(gridModel(3, 2, tiedValues(3, 2) + (stray to 5.0))))
        assertTrue("sx" in refused(gridModel(1, 2, tiedValues(1, 2) + ("sx" to 5.0))))
        assertTrue("sx" in refused(gridModel(2, 3, FREE_2X3 + ("sx" to 5.0))))
    }

    @Test fun aMissingParameterIsRefused() {
        for (name in listOf("L", "x_1_0", "y_2_1", "d_0_1", "sx", "sy"))
            assertTrue(name in refused(gridModel(3, 2, tiedValues(3, 2) - name)), name)
    }

    @Test fun holesThatLeaveThePlateOrTouchAreRefused() {
        assertTrue("inside" in refused(gridModel(3, 2, tiedValues(3, 2, l = 73.0))))
        assertTrue("overlap" in refused(gridModel(3, 2, tiedValues(3, 2, sx = 4.7))))
        assertTrue("overlap" in refused(gridModel(2, 3, FREE_2X3 + ("x_1_0" to 10.0))))
        assertTrue("positive" in refused(gridModel(2, 3, FREE_2X3 + ("d_1_0" to -1.0))))
    }

    @Test fun aGridSizeOutsideTheCatalogueIsRefused() {
        for (discrete in listOf(emptyMap(), mapOf("nx" to "7", "ny" to "1"), mapOf("nx" to "two", "ny" to "1")))
            assertTrue("grid size" in refused(gridModel(1, 1, tiedValues(1, 1), discrete)))
    }

    @Test fun theBundleHasABuild123dScriptAndMeshesAndSaysWhatItLeavesOut() {
        val m = gridModel(3, 2, tiedValues(3, 2))
        val bundle = ExportSuite.generate(m, ExportContext("foss", null, "test", createdWall = "2026-12-14T00:00:00Z"), options = ExportOptions(freeCadMacro = true))
        assertEquals(listOf("ir-0001_build123d.py", "ir-0001.stl", "ir-0001.3mf", "export.json"), bundle.files.map { it.path })
        val omissions = bundle.omissions.joinToString()
        for (what in listOf("OpenSCAD", "CadQuery", "FreeCAD", "drawing")) assertTrue(what in omissions, omissions)
        val header = bundle.file("export.json").bytes.decodeToString()
        assertTrue("\"nx\"" in header && "rect_plate_hole_grid" in header)
        assertTrue("SYNTHETIC" in bundle.file("ir-0001.stl").bytes.copyOf(80).decodeToString())
        for (writer in listOf<(ExportModel) -> Any>(Scripts::openScad, Scripts::cadQuery, Scripts::freeCadMacro, Drawings::of))
            assertFailsWith<ExportRefused> { writer(m) }
    }

    @Test fun theLargestScriptFitsTheAtelierLimit() {
        val values = tiedValues(6, 6, l = 200.0, w = 150.0, ex = 8.0, ey = 7.0, sx = 14.0, sy = 13.0)
        // Half of tools/atelier bundle.MAX_GRID_SCRIPT_BYTES: the evidence ids of a real session make each comment longer than here.
        assertTrue(Scripts.build123d(gridModel(6, 6, values)).encodeToByteArray().size < 32 * 1024)
    }
}
