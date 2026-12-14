package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.geometry.Profiles
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

private const val SLOTTED = "slot_plate"

/** Invented sizes, every one distinct, the slot deliberately off centre. */
internal val SLOT: Map<String, Double> =
    mapOf("L" to 72.4, "W" to 38.6, "T" to 4.2, "sw" to 6.8, "sl" to 31.4, "ex" to 14.6, "ey" to 11.3)

class SlotPlateExportTest {
    private val context = ExportContext("foss", null, "0.1.0", createdWall = "2026-01-01T00:00:00Z")

    private fun slot(values: Map<String, Double> = SLOT) = syntheticModel(SLOTTED, values)
    private fun refused(m: ExportModel): String = assertFailsWith<ExportRefused> { PartGeometry.from(m) }.reasons.joinToString()

    @Test fun everyParameterReachesTheGeometry() {
        assertEquals(PartGeometry.SlotPlate(72.4, 38.6, 4.2, 6.8, 31.4, 14.6, 11.3), PartGeometry.from(slot()))
    }

    @Test fun volumeAndBoxAreThoseOfThePart() {
        val part = PartGeometry.from(slot())
        val mouth = (31.4 - 6.8) * 6.8 + PI * 3.4 * 3.4
        assertEquals((72.4 * 38.6 - mouth) * 4.2, part.analyticVolume(), 1e-9)
        assertEquals(Triple(72.4, 38.6, 4.2), part.boundingSize())
        val mesh = part.mesh()
        assertTrue(mesh.validate().valid, "${mesh.validate().problems}")
        assertTrue(abs(mesh.signedVolume() - part.analyticVolume()) / part.analyticVolume() < 1e-4)
    }

    /** Every vertex inside the outline is on the obround from x = ex to ex + sl and y = ey to ey + sw. */
    @Test fun theSlotIsAnObroundWhereTheParametersPutIt() {
        val mesh = PartGeometry.from(slot()).mesh()
        val rim = (0 until mesh.vertexCount).map { mesh.vertex(it) }
            .filter { it.x > 1e-9 && it.x < 72.4 - 1e-9 && it.y > 1e-9 && it.y < 38.6 - 1e-9 }
        assertTrue(rim.isNotEmpty())
        val first = 14.6 + 3.4
        val last = 14.6 + 31.4 - 3.4
        for (p in rim) assertEquals(3.4, hypot(p.x - p.x.coerceIn(first, last), p.y - (11.3 + 3.4)), 1e-9)
        assertEquals(14.6, rim.minOf { it.x }, 1e-9)
        assertEquals(14.6 + 31.4, rim.maxOf { it.x }, 1e-9)
        assertEquals(11.3, rim.minOf { it.y }, 1e-9)
        assertEquals(11.3 + 6.8, rim.maxOf { it.y }, 1e-9)
    }

    @Test fun thinWebsStillMeshAsAClosedSolid() {
        val thin = listOf(
            "ex" to 0.001, "ey" to 0.001, "ex" to 72.4 - 31.4 - 0.001, "ey" to 38.6 - 6.8 - 0.001, "sl" to 6.801,
        )
        for ((name, value) in thin) {
            val mesh = PartGeometry.from(slot(SLOT + (name to value))).mesh()
            assertTrue(mesh.validate().valid, "$name = $value: ${mesh.validate().problems}")
        }
        // Every web at the limit at once, and a slot far narrower than the chord tolerance.
        for (values in listOf(
            mapOf("L" to 40.0, "W" to 10.0, "T" to 3.0, "sw" to 9.998, "sl" to 39.998, "ex" to 0.001, "ey" to 0.001),
            SLOT + ("sw" to 0.002),
        )) {
            val mesh = PartGeometry.from(slot(values)).mesh()
            assertTrue(mesh.validate().valid, "$values: ${mesh.validate().problems}")
        }
    }

    @Test fun aMissingParameterRefuses() {
        for (name in SLOT.keys) assertTrue("'$name'" in refused(slot(SLOT - name)), name)
    }

    @Test fun aParameterThatWouldNotReachTheGeometryRefuses() {
        assertTrue("d" in refused(slot(SLOT + ("d" to 4.0))))
    }

    @Test fun impossibleSizesRefuse() {
        assertTrue("longer" in refused(slot(SLOT + ("sl" to 6.8))))
        assertTrue("longer" in refused(slot(SLOT + ("sl" to 5.0))))
        assertTrue("inside" in refused(slot(SLOT + ("ex" to 41.0))))
        assertTrue("inside" in refused(slot(SLOT + ("ey" to 31.8))))
        assertTrue("inside" in refused(slot(SLOT + ("ex" to 0.0009))))
        assertTrue("narrower" in refused(slot(SLOT + ("sw" to 0.0009))))
        assertTrue("positive" in refused(slot(SLOT + ("ey" to -1.0))))
        assertTrue("positive" in refused(slot(SLOT + ("T" to 0.0))))
    }

    /** The six-decimal writers would round such a thickness to nothing, so it would not reach the geometry. */
    @Test fun aThicknessUnderTheDesignLimitRefuses() {
        for (t in listOf(0.0000004, 0.0009)) assertTrue("design limit" in refused(slot(SLOT + ("T" to t))), "T = $t")
        assertTrue(PartGeometry.from(slot(SLOT + ("T" to 0.001))).mesh().validate().valid)
    }

    /** Single precision is coarser than such a feature this far from the origin, so the STL could not hold it. */
    @Test fun aPartTooLargeForItsThinnestFeatureInAnStlRefuses() {
        for (values in listOf(
            SLOT + ("L" to 9000.0) + ("ey" to 0.001),
            SLOT + ("W" to 8193.0) + ("sw" to 0.0016) + ("ey" to 8192.00053),
        )) assertTrue("single-precision" in refused(slot(values)), "$values")
        PartGeometry.from(slot(SLOT + ("L" to 2000.0) + ("ey" to 0.001)))
        PartGeometry.from(slot(SLOT + ("L" to 9000.0)))
    }

    @Test fun theBundleHoldsABuild123dScriptAndMeshesAndSaysWhatItLeftOut() {
        val bundle = ExportSuite.generate(slot(), context, options = ExportOptions(freeCadMacro = true))
        assertEquals(listOf("ir-0001_build123d.py", "ir-0001.stl", "ir-0001.3mf", "export.json"), bundle.files.map { it.path })
        assertEquals(
            listOf(
                "there is no OpenSCAD or CadQuery script for this slotted plate, only a build123d script",
                "there is no FreeCAD macro for this slotted plate",
                "there is no drawing for this slotted plate",
            ),
            bundle.omissions,
        )
    }

    @Test fun theOtherWritersRefuse() {
        assertFailsWith<ExportRefused> { Scripts.openScad(slot()) }
        assertFailsWith<ExportRefused> { Scripts.cadQuery(slot()) }
        assertFailsWith<ExportRefused> { Scripts.freeCadMacro(slot()) }
        assertFailsWith<ExportRefused> { Drawings.of(slot()) }
    }

    @Test fun theAssumedShapeOfTheSlotIsStated() {
        val sentence = "ASSUMED geometry: the slot has semicircular ends, runs straight along x and goes through the plate " +
            "(none of these was measured)."
        assertTrue(sentence in slot().bannerLines())
        assertTrue("# $sentence" in Scripts.build123d(slot()))
        val bundle = ExportSuite.generate(slot(), context)
        val json = bundle.file("export.json").bytes.decodeToString()
        assertTrue("\"geometryAssumptions\": [\n      \"$sentence\"\n    ]" in json, json)
        val header = bundle.file("ir-0001.stl").bytes.copyOf(80).decodeToString().trimEnd()
        assertTrue(header.startsWith("bin SYNTHETIC ") && header.endsWith("ends ASSUMED"), header)
    }

    @Test fun theScriptNamesEveryParameterInTheSolid() {
        val script = Scripts.build123d(slot())
        val solid = "with BuildPart() as part:\n" +
            "    Box(L, W, T, align=(Align.MIN, Align.MIN, Align.MIN))\n" +
            "    with BuildSketch(Plane.XY.offset(-1)):\n" +
            "        with Locations((ex + sl / 2, ey + sw / 2)):\n" +
            "            SlotOverall(sl, sw)\n" +
            "    extrude(amount=T + 2, mode=Mode.SUBTRACT)\n" +
            "\nresult = part.part\n"
        assertTrue(solid in script, script)
        for ((name, value) in SLOT) assertTrue("\n$name = $value  # MEASURED" in script, name)
    }

    /** The chord tolerance of the ends is the one every round feature has. */
    @Test fun theEndsAreTessellatedToTheChordTolerance() {
        val mesh = PartGeometry.from(slot()).mesh()
        val onEnd = (0 until mesh.vertexCount).map { mesh.vertex(it) }.count { abs(it.z) < 1e-9 && it.x > 14.6 + 31.4 - 3.4 + 1e-6 && it.x < 72.4 - 1e-6 }
        assertEquals(Profiles.circleSegments(3.4, 0.005) / 2 - 1, onEnd)
    }
}
