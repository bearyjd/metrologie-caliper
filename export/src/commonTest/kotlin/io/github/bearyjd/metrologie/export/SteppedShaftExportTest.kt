package io.github.bearyjd.metrologie.export

import kotlin.math.PI
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

private const val THREE = "stepped_shaft_3"

/** Invented sizes, every one distinct, the widest step in the middle so that the order of the steps shows. */
internal val SHAFT: Map<String, Double> =
    mapOf("D_1" to 18.6, "l_1" to 14.3, "D_2" to 27.4, "l_2" to 9.7, "D_3" to 12.2, "l_3" to 21.6)

/** Eight steps with every shoulder and length at the design limit where it can be. */
internal val THIN_SHAFT: Map<String, Double> = buildMap {
    for (k in 1..8) {
        put("D_$k", if (k % 2 == 1) 12.0 else 11.998)
        put("l_$k", if (k == 1 || k == 8) 2.5 else 0.001)
    }
}

class SteppedShaftExportTest {
    private val context = ExportContext("foss", null, "0.1.0", createdWall = "2026-01-01T00:00:00Z")

    private fun shaft(values: Map<String, Double> = SHAFT, id: String = THREE) = syntheticModel(id, values)
    private fun refused(m: ExportModel): String = assertFailsWith<ExportRefused> { PartGeometry.from(m) }.reasons.joinToString()

    @Test fun everyParameterReachesTheGeometry() {
        assertEquals(PartGeometry.SteppedShaft(listOf(18.6, 27.4, 12.2), listOf(14.3, 9.7, 21.6)), PartGeometry.from(shaft()))
    }

    @Test fun everyStepCountTheTemplateHasIsSupported() {
        for (n in 2..8) {
            val values = (1..n).flatMap { listOf("D_$it" to 10.0 + it, "l_$it" to 3.0 + it) }.toMap()
            val part = PartGeometry.from(shaft(values, "stepped_shaft_$n"))
            assertEquals(Triple(10.0 + n, 10.0 + n, (1..n).sumOf { 3.0 + it }), part.boundingSize())
            assertTrue(part.mesh().validate().valid, "$n")
        }
        for (id in listOf("stepped_shaft_1", "stepped_shaft_9", "stepped_shaft")) {
            assertFailsWith<ExportRefused> { shaft(SHAFT, id) }
        }
    }

    @Test fun volumeAndBoxAreThoseOfThePart() {
        val part = PartGeometry.from(shaft())
        assertEquals(PI / 4 * (18.6 * 18.6 * 14.3 + 27.4 * 27.4 * 9.7 + 12.2 * 12.2 * 21.6), part.analyticVolume(), 1e-9)
        assertEquals(Triple(27.4, 27.4, 14.3 + 9.7 + 21.6), part.boundingSize())
        val mesh = part.mesh()
        assertTrue(mesh.validate().valid, "${mesh.validate().problems}")
        assertTrue(abs(mesh.signedVolume() - part.analyticVolume()) / part.analyticVolume() < 1e-3)
    }

    @Test fun aMissingParameterRefuses() {
        for (name in SHAFT.keys) assertTrue("'$name'" in refused(shaft(SHAFT - name)), name)
    }

    @Test fun aParameterThatWouldNotReachTheGeometryRefuses() {
        assertTrue("D_4" in refused(shaft(SHAFT + ("D_4" to 4.0))))
        assertTrue("d" in refused(shaft(SHAFT + ("d" to 4.0))))
    }

    /** Without a shoulder between them only the sum of two lengths would be in the part. */
    @Test fun neighboursOfOneDiameterRefuse() {
        for (d in listOf(18.6, 18.6015)) assertTrue("shoulder" in refused(shaft(SHAFT + ("D_2" to d))), "$d")
        PartGeometry.from(shaft(SHAFT + ("D_2" to 18.602)))
        PartGeometry.from(shaft(SHAFT + ("D_3" to 18.6))) // not neighbours
    }

    @Test fun impossibleSizesRefuse() {
        assertTrue("positive" in refused(shaft(SHAFT + ("D_1" to -1.0))))
        assertTrue("positive" in refused(shaft(SHAFT + ("l_2" to 0.0))))
        assertTrue("design limit" in refused(shaft(SHAFT + ("l_2" to 0.0009))))
        assertTrue("design limit" in refused(shaft(SHAFT + ("D_3" to 0.0009))))
        assertTrue(PartGeometry.from(shaft(SHAFT + ("l_2" to 0.001))).mesh().validate().valid)
        assertTrue(PartGeometry.from(shaft(THIN_SHAFT, "stepped_shaft_8")).mesh().validate().valid)
    }

    /** atelier's script allow-list holds no number above this, so such a bundle could never be checked. */
    @Test fun aSizeAboveTheDesignMaximumRefuses() {
        for (name in listOf("D_2", "l_1")) assertTrue("design maximum" in refused(shaft(SHAFT + (name to 10000.001))), name)
        PartGeometry.from(shaft(SHAFT + ("D_2" to 10000.0)))
    }

    /** Single precision is coarser than such a step this far from the origin, so the STL could not hold it. */
    @Test fun aPartTooLongForItsThinnestFeatureInAnStlRefuses() {
        assertTrue("single-precision" in refused(shaft(SHAFT + ("l_1" to 9000.0) + ("l_2" to 0.001))))
        PartGeometry.from(shaft(SHAFT + ("l_1" to 2000.0) + ("l_2" to 0.001)))
        PartGeometry.from(shaft(SHAFT + ("l_1" to 9000.0)))
    }

    @Test fun theBundleHoldsABuild123dScriptAndMeshesAndSaysWhatItLeftOut() {
        val bundle = ExportSuite.generate(shaft(), context, options = ExportOptions(freeCadMacro = true))
        assertEquals(listOf("ir-0001_build123d.py", "ir-0001.stl", "ir-0001.3mf", "export.json"), bundle.files.map { it.path })
        assertEquals(
            listOf(
                "there is no OpenSCAD or CadQuery script for this stepped shaft, only a build123d script",
                "there is no FreeCAD macro for this stepped shaft",
                "there is no drawing for this stepped shaft",
            ),
            bundle.omissions,
        )
    }

    @Test fun theOtherWritersRefuse() {
        assertFailsWith<ExportRefused> { Scripts.openScad(shaft()) }
        assertFailsWith<ExportRefused> { Scripts.cadQuery(shaft()) }
        assertFailsWith<ExportRefused> { Scripts.freeCadMacro(shaft()) }
        assertFailsWith<ExportRefused> { Drawings.of(shaft()) }
    }

    @Test fun theAssumedShapeIsStated() {
        val sentence = "ASSUMED geometry: the steps are round and coaxial and meet at flat square shoulders with no chamfer, " +
            "fillet or groove (none of this was measured)."
        assertTrue(sentence in shaft().bannerLines())
        assertTrue("# $sentence" in Scripts.build123d(shaft()))
        val bundle = ExportSuite.generate(shaft(), context)
        val json = bundle.file("export.json").bytes.decodeToString()
        assertTrue("\"geometryAssumptions\": [\n      \"$sentence\"\n    ]" in json, json)
        val header = bundle.file("ir-0001.stl").bytes.copyOf(80).decodeToString().trimEnd()
        assertTrue(header.startsWith("bin SYNTHETIC ") && header.endsWith("coaxial ASSUMED"), header)
    }

    @Test fun theScriptNamesEveryParameterInTheSolid() {
        val script = Scripts.build123d(shaft())
        val align = "align=(Align.CENTER, Align.CENTER, Align.MIN)"
        val solid = "with BuildPart() as part:\n" +
            "    Cylinder(D_1 / 2, l_1, $align)\n" +
            "    with Locations((0, 0, l_1)):\n" +
            "        Cylinder(D_2 / 2, l_2, $align)\n" +
            "    with Locations((0, 0, l_1 + l_2)):\n" +
            "        Cylinder(D_3 / 2, l_3, $align)\n" +
            "\nresult = part.part\n"
        assertTrue(solid in script, script)
        for ((name, value) in SHAFT) assertTrue("\n$name = $value  # MEASURED" in script, name)
    }
}
