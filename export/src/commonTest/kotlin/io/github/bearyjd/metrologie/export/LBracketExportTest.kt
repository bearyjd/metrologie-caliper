package io.github.bearyjd.metrologie.export

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

private const val L_BRACKET = "l_bracket"

/** Invented sizes, every one distinct, the two thicknesses unequal so that a swap of the legs shows. */
internal val BRACKET: Map<String, Double> = mapOf("A" to 52.4, "B" to 37.9, "Wd" to 24.6, "t1" to 3.2, "t2" to 4.1)

/** Both legs and both projections past the other leg at the design limit. */
internal val THIN_BRACKET: Map<String, Double> = mapOf("A" to 8.001, "B" to 6.001, "Wd" to 5.0, "t1" to 0.001, "t2" to 8.0)

class LBracketExportTest {
    private val context = ExportContext("foss", null, "0.1.0", createdWall = "2026-01-01T00:00:00Z")

    private fun bracket(values: Map<String, Double> = BRACKET) = syntheticModel(L_BRACKET, values)
    private fun refused(m: ExportModel): String = assertFailsWith<ExportRefused> { PartGeometry.from(m) }.reasons.joinToString()

    @Test fun everyParameterReachesTheGeometry() {
        assertEquals(PartGeometry.LBracket(a = 52.4, b = 37.9, width = 24.6, t1 = 3.2, t2 = 4.1), PartGeometry.from(bracket()))
        assertTrue(L_BRACKET in PartGeometry.supportedTemplates)
    }

    @Test fun volumeAndBoxAreThoseOfThePart() {
        val part = PartGeometry.from(bracket())
        assertEquals((52.4 * 3.2 + (37.9 - 3.2) * 4.1) * 24.6, part.analyticVolume(), 1e-9)
        assertEquals(Triple(52.4, 37.9, 24.6), part.boundingSize())
        val mesh = part.mesh()
        assertTrue(mesh.validate().valid, "${mesh.validate().problems}")
        assertTrue(abs(mesh.signedVolume() - part.analyticVolume()) < 1e-9)
    }

    /** t1 is the leg along x (its outer face is y = 0), t2 the leg along y (its outer face is x = 0). */
    @Test fun theMeshHasTheSixCornersOfTheOutlineAtBothSideFaces() {
        val corners = listOf(0.0 to 0.0, 52.4 to 0.0, 52.4 to 3.2, 4.1 to 3.2, 4.1 to 37.9, 0.0 to 37.9)
        val v = PartGeometry.from(bracket()).mesh().vertices
        val got = (v.indices step 3).map { Triple(v[it], v[it + 1], v[it + 2]) }.toSet()
        assertEquals(listOf(0.0, 24.6).flatMap { z -> corners.map { Triple(it.first, it.second, z) } }.toSet(), got)
    }

    @Test fun aMissingParameterRefuses() {
        for (name in BRACKET.keys) assertTrue("'$name'" in refused(bracket(BRACKET - name)), name)
    }

    @Test fun aParameterThatWouldNotReachTheGeometryRefuses() {
        assertTrue("inner_A" in refused(bracket(BRACKET + ("inner_A" to 48.3))))
        assertTrue("d" in refused(bracket(BRACKET + ("d" to 4.0))))
    }

    @Test fun impossibleSizesRefuse() {
        for (name in BRACKET.keys) {
            assertTrue("positive" in refused(bracket(BRACKET + (name to 0.0))), name)
            assertTrue("design limit" in refused(bracket(BRACKET + (name to 0.0009))), name)
            assertTrue("design maximum" in refused(bracket(BRACKET + (name to 10000.001))), name)
        }
        // A leg no longer than the other leg is thick is a plain block: one length and one thickness would be lost.
        assertTrue("leg 1 does not reach past leg 2" in refused(bracket(BRACKET + ("t2" to 52.4))))
        assertTrue("leg 2 does not reach past leg 1" in refused(bracket(BRACKET + ("t1" to 37.8995))))
        assertTrue(PartGeometry.from(bracket(THIN_BRACKET)).mesh().validate().valid)
    }

    /** Single precision is coarser than such a leg this far from the origin, so the STL could not hold it. */
    @Test fun aPartTooLargeForItsThinnestFeatureInAnStlRefuses() {
        assertTrue("single-precision" in refused(bracket(BRACKET + ("A" to 9000.0) + ("t1" to 0.001))))
        PartGeometry.from(bracket(BRACKET + ("A" to 2000.0) + ("t1" to 0.001)))
        PartGeometry.from(bracket(BRACKET + ("A" to 9000.0)))
    }

    @Test fun theBundleHoldsABuild123dScriptAndMeshesAndSaysWhatItLeftOut() {
        val bundle = ExportSuite.generate(bracket(), context, options = ExportOptions(freeCadMacro = true))
        assertEquals(listOf("ir-0001_build123d.py", "ir-0001.stl", "ir-0001.3mf", "export.json"), bundle.files.map { it.path })
        assertEquals(
            listOf(
                "there is no OpenSCAD or CadQuery script for this L-bracket, only a build123d script",
                "there is no FreeCAD macro for this L-bracket",
                "there is no drawing for this L-bracket",
            ),
            bundle.omissions,
        )
    }

    @Test fun theOtherWritersRefuse() {
        assertFailsWith<ExportRefused> { Scripts.openScad(bracket()) }
        assertFailsWith<ExportRefused> { Scripts.cadQuery(bracket()) }
        assertFailsWith<ExportRefused> { Scripts.freeCadMacro(bracket()) }
        assertFailsWith<ExportRefused> { Drawings.of(bracket()) }
    }

    @Test fun theAssumedShapeIsStated() {
        val sentence = "ASSUMED geometry: the two legs are flat, meet at a right angle in sharp corners, are both Wd wide " +
            "and have no fillet, chamfer, gusset or hole (none of this was measured)."
        assertTrue(sentence in bracket().bannerLines())
        assertTrue("# $sentence" in Scripts.build123d(bracket()))
        val bundle = ExportSuite.generate(bracket(), context)
        val json = bundle.file("export.json").bytes.decodeToString()
        assertTrue("\"geometryAssumptions\": [\n      \"$sentence\"\n    ]" in json, json)
        val header = bundle.file("ir-0001.stl").bytes.copyOf(80).decodeToString().trimEnd()
        assertTrue(header.startsWith("bin SYNTHETIC ") && header.endsWith("square ASSUMED"), header)
    }

    @Test fun theScriptExtrudesTheOutlineNamingEveryParameter() {
        val script = Scripts.build123d(bracket())
        val solid = "with BuildPart() as part:\n" +
            "    with BuildSketch():\n" +
            "        Polygon((0, 0), (A, 0), (A, t1), (t2, t1), (t2, B), (0, B), align=(Align.NONE, Align.NONE))\n" +
            "    extrude(amount=Wd)\n" +
            "\nresult = part.part\n"
        assertTrue(solid in script, script)
        for ((name, value) in BRACKET) assertTrue("\n$name = ${Fmt.num(value)}  # MEASURED" in script, name)
    }
}
