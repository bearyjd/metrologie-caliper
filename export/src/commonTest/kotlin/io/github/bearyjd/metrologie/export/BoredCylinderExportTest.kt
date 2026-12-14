package io.github.bearyjd.metrologie.export

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

private const val HOLLOW = "cylinder_hollow"
private const val BLIND = "cylinder_hollow_blind"

/** Invented sizes, every one distinct. */
internal val TUBE: Map<String, Double> = mapOf("D" to 31.6, "L" to 47.2, "Di" to 18.4)
internal val CUP: Map<String, Double> = TUBE + ("Hb" to 29.8)

class BoredCylinderExportTest {
    private val context = ExportContext("foss", null, "0.1.0", createdWall = "2026-01-01T00:00:00Z")

    private fun tube(values: Map<String, Double> = TUBE) = syntheticModel(HOLLOW, values)
    private fun cup(values: Map<String, Double> = CUP) = syntheticModel(BLIND, values)
    private fun refused(m: ExportModel): String = assertFailsWith<ExportRefused> { PartGeometry.from(m) }.reasons.joinToString()

    @Test fun everyParameterReachesTheGeometry() {
        assertEquals(PartGeometry.BoredCylinder(31.6, 47.2, 18.4), PartGeometry.from(tube()))
        assertEquals(PartGeometry.BoredCylinder(31.6, 47.2, 18.4, 29.8), PartGeometry.from(cup()))
    }

    @Test fun volumeAndBoxAreThoseOfThePart() {
        val tube = PartGeometry.from(tube())
        val cup = PartGeometry.from(cup())
        assertEquals(PI / 4 * (31.6 * 31.6 - 18.4 * 18.4) * 47.2, tube.analyticVolume(), 1e-9)
        assertEquals(PI / 4 * (31.6 * 31.6 * 47.2 - 18.4 * 18.4 * 29.8), cup.analyticVolume(), 1e-9)
        for (part in listOf(tube, cup)) {
            assertEquals(Triple(31.6, 31.6, 47.2), part.boundingSize())
            val mesh = part.mesh()
            assertTrue(mesh.validate().valid, "${mesh.validate().problems}")
            assertTrue(abs(mesh.signedVolume() - part.analyticVolume()) / part.analyticVolume() < 1e-3)
        }
        // The floor of the blind bore is at L - Hb.
        val mesh = cup.mesh()
        assertTrue((0 until mesh.vertexCount).map { mesh.vertex(it) }.any { abs(it.z - 17.4) < 1e-9 && abs(hypot(it.x, it.y) - 9.2) < 1e-9 })
    }

    @Test fun aMissingParameterRefuses() {
        for (name in TUBE.keys) assertTrue("'$name'" in refused(tube(TUBE - name)), name)
        assertTrue("'Hb'" in refused(cup(CUP - "Hb")))
    }

    @Test fun aParameterThatWouldNotReachTheGeometryRefuses() {
        assertTrue("Hb" in refused(tube(CUP)))
        assertTrue("Di2" in refused(cup(CUP + ("Di2" to 4.0))))
        assertTrue("Di" in refused(syntheticModel(PartGeometry.CYLINDER, TUBE)))
    }

    @Test fun impossibleSizesRefuse() {
        assertTrue("wall" in refused(tube(TUBE + ("Di" to 31.6))))
        assertTrue("wall" in refused(tube(TUBE + ("Di" to 31.5999))))
        assertTrue("floor" in refused(cup(CUP + ("Hb" to 47.2))))
        assertTrue("positive" in refused(tube(TUBE + ("Di" to -1.0))))
        assertTrue("positive" in refused(cup(CUP + ("Hb" to 0.0))))
    }

    @Test fun theBundleHoldsABuild123dScriptAndMeshesAndSaysWhatItLeftOut() {
        for (model in listOf(tube(), cup())) {
            val bundle = ExportSuite.generate(model, context, options = ExportOptions(freeCadMacro = true))
            assertEquals(
                listOf("ir-0001_build123d.py", "ir-0001.stl", "ir-0001.3mf", "export.json"),
                bundle.files.map { it.path },
            )
            assertEquals(
                listOf(
                    "there is no OpenSCAD or CadQuery script for this bored cylinder, only a build123d script",
                    "there is no FreeCAD macro for this bored cylinder",
                    "there is no drawing for this bored cylinder",
                ),
                bundle.omissions,
            )
        }
    }

    @Test fun theOtherWritersRefuse() {
        for (model in listOf(tube(), cup())) {
            assertFailsWith<ExportRefused> { Scripts.openScad(model) }
            assertFailsWith<ExportRefused> { Scripts.cadQuery(model) }
            assertFailsWith<ExportRefused> { Scripts.freeCadMacro(model) }
            assertFailsWith<ExportRefused> { Drawings.of(model) }
        }
    }

    @Test fun theAssumedShapeOfTheBoreIsStated() {
        val through = "ASSUMED geometry: the bore is coaxial with the outside and goes through (neither was measured)."
        val blind = "ASSUMED geometry: the bore is coaxial with the outside, has a flat floor and opens at the top face z = L " +
            "(none of these was measured)."
        assertTrue(through in tube().bannerLines())
        assertTrue(blind in cup().bannerLines())
        assertTrue("# $blind" in Scripts.build123d(cup()))
    }

    @Test fun aBoreOrDepthBelowTheDesignLimitRefuses() {
        // Either would round away in a script or collapse in a 32-bit mesh, so the parameter would not reach the file.
        assertTrue("bore" in refused(tube(TUBE + ("Di" to 4e-7))))
        assertTrue("bore" in refused(cup(CUP + ("Di" to 0.0009))))
        assertTrue("depth" in refused(cup(CUP + ("Hb" to 4e-7))))
        PartGeometry.from(cup(CUP + ("Hb" to 0.001) + ("Di" to 0.001)))
    }

    @Test fun theDesignLimitItselfIsAccepted() {
        // 30 - 29.998 and 40 - 39.999 come out a hair under the limit in binary; the decimal sizes are on it.
        PartGeometry.from(cup(mapOf("D" to 30.0, "L" to 40.0, "Di" to 29.998, "Hb" to 39.999)))
        assertTrue("length" in refused(tube(TUBE + ("L" to 4e-7))))
    }

    @Test fun exportJsonAndTheStlHeaderStateTheAssumedBore() {
        for ((model, sentence) in listOf(
            tube() to "the bore is coaxial with the outside and goes through (neither was measured).",
            cup() to "the bore is coaxial with the outside, has a flat floor and opens at the top face z = L (none of these was measured).",
        )) {
            val bundle = ExportSuite.generate(model, context)
            val json = bundle.file("export.json").bytes.decodeToString()
            assertTrue("\"geometryAssumptions\": [\n      \"ASSUMED geometry: $sentence\"\n    ]" in json, json)
            val header = bundle.file("ir-0001.stl").bytes.copyOf(80).decodeToString().trimEnd()
            assertTrue(header.startsWith("bin SYNTHETIC ") && header.endsWith("bore ASSUMED"), header)
        }
        val solid = syntheticModel(PartGeometry.CYLINDER, mapOf("D" to 31.6, "L" to 47.2))
        assertTrue("geometryAssumptions" !in ExportSuite.generate(solid, context).file("export.json").bytes.decodeToString())
    }

    @Test fun theScriptsNameEveryParameterInTheSolid() {
        val outside = "    Cylinder(D / 2, L, align=(Align.CENTER, Align.CENTER, Align.MIN))\n"
        val cut = "align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)\n"
        assertTrue("$outside    with Locations((0, 0, -1)):\n        Cylinder(Di / 2, L + 2, $cut" in Scripts.build123d(tube()))
        assertTrue("$outside    with Locations((0, 0, L - Hb)):\n        Cylinder(Di / 2, Hb + 1, $cut" in Scripts.build123d(cup()))
        for ((name, value) in CUP) assertTrue("\n$name = $value  # MEASURED" in Scripts.build123d(cup()), name)
    }
}
