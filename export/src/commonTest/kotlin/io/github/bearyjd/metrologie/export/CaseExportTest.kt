package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.geometry.Mesh
import io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val NONE = "no camera, button or port openings"

/** Picture right (+x) is the case's low-x side and picture bottom (+y) its low-y side. */
internal val FIVE_WAYS = CaseSketch(
    9.5,
    listOf(
        CaseCutout(CutoutRole.CAMERA, -35.0, -20.0, -15.0, -5.0),
        CaseCutout(CutoutRole.BUTTON, 38.0, -12.0, 40.0, 0.0), // picture right -> wall at x = 0
        CaseCutout(CutoutRole.BUTTON, -40.0, -6.0, -38.0, 6.0), // picture left -> wall at high x
        CaseCutout(CutoutRole.PORT, -5.0, 23.0, 5.0, 25.0), // picture bottom -> wall at y = 0
        CaseCutout(CutoutRole.SPEAKER, 10.0, -25.0, 20.0, -23.0), // picture top -> wall at high y
    ),
)

/** Written by hand from the OpenSCAD placement rules. */
private val PLAIN_BODY = """
with BuildPart() as part:
    with BuildSketch():
        with Locations((cx, cy)):
            RectangleRounded(out_l, out_w, outer_r)
    extrude(amount=total_h)
    # pocket for the phone
    with BuildSketch(Plane.XY.offset(wall)):
        with Locations((cx, cy)):
            RectangleRounded(cav_l, cav_w, pocket_r)
    extrude(amount=H + 2 * fit, mode=Mode.SUBTRACT)
    # screen opening, smaller than the pocket by the lip
    with BuildSketch(Plane.XY.offset(wall - 0.01)):
        with Locations((cx, cy)):
            RectangleRounded(open_l, open_w, open_r)
    extrude(amount=total_h + 1, mode=Mode.SUBTRACT)
""".trimStart('\n')

private const val BOX_END = "align=(Align.MIN, Align.MIN, Align.MIN), mode=Mode.SUBTRACT)\n"

private fun cut(role: String, at: String, size: String): String = "    # $role\n    with Locations(($at)):\n        Box($size, $BOX_END"

private val SKETCH_CUTS: String = cut(
    "CAMERA", "cx - -15 - cut_margin, cy - -5 - cut_margin, -1",
    "(cx - -35 + cut_margin) - (cx - -15 - cut_margin), (cy - -20 + cut_margin) - (cy - -5 - cut_margin), wall + 2",
) + cut("BUTTON", "-1, cy - 0 - cut_margin, wall", "(wall + fit + 1) + 1, (cy - -12 + cut_margin) - (cy - 0 - cut_margin), total_h") +
    cut(
        "BUTTON", "cav_l + 2 * wall - (wall + fit + 1), cy - 6 - cut_margin, wall",
        "(wall + fit + 1) + 1, (cy - -6 + cut_margin) - (cy - 6 - cut_margin), total_h",
    ) + cut("PORT", "cx - 5 - cut_margin, -1, wall", "(cx - -5 + cut_margin) - (cx - 5 - cut_margin), (wall + fit + 1) + 1, total_h") +
    cut(
        "SPEAKER", "cx - 20 - cut_margin, cav_w + 2 * wall - (wall + fit + 1), wall",
        "(cx - 10 + cut_margin) - (cx - 20 - cut_margin), (wall + fit + 1) + 1, total_h",
    )

private val ctx = ExportContext("foss", null, "test", createdWall = "2026-12-14T00:00:00Z")

class CaseExportTest {
    private val golden = GoldenProjects.block()
    private val block: ExportModel = hardwareModel(golden)

    private fun bundle(sketch: CaseSketch? = null, model: ExportModel = block): ExportBundle =
        ExportSuite.generate(model, ctx, fromHardware(golden), options = ExportOptions(caseSketch = sketch))

    private fun ExportBundle.text(path: String) = file(path).bytes.decodeToString()

    @Test fun theAssumedConstantsAreUnchanged() {
        assertEquals(
            listOf("fit" to 0.3, "wall" to 1.6, "lip" to 0.8, "lip_t" to 1.2, "corner" to 8.0),
            CaseDesign.assumed(null).map { it.name to it.value },
        )
        assertEquals(
            listOf("fit" to 0.3, "wall" to 1.6, "lip" to 0.8, "lip_t" to 1.2, "cut_margin" to 1.0),
            CaseDesign.assumed(FIVE_WAYS).map { it.name to it.value },
        )
        assertTrue(CaseDesign.assumed(FIVE_WAYS).all { it.unit == "mm" })
    }

    @Test fun everyScriptTakesItsConstantsFromCaseDesign() {
        for (sketch in listOf(null, FIVE_WAYS)) {
            val scripts = listOf(Scripts.phoneCaseOpenScad(block, sketch)!!, Scripts.phoneCaseBuild123d(block, sketch)!!)
            for (s in scripts) for (c in CaseDesign.assumed(sketch))
                assertTrue(Regex("(?m)^${c.name} = ${CaseDesign.literal(c)};? +(//|#) ASSUMED").containsMatchIn(s), "${c.name} missing in:\n$s")
        }
    }

    @Test fun goldenBuild123dPlainCase() {
        val s = Scripts.phoneCaseBuild123d(block)!!
        assertEquals(PLAIN_BODY + "result = part.part\n", s.substring(s.indexOf("with BuildPart()")))
        assertTrue("from build123d import *\n" in s)
        assertTrue("corner = 8  # ASSUMED" in s && "cut_margin" !in s && NONE in s)
        assertEquals(null, Scripts.phoneCaseBuild123d(hardwareModel(GoldenProjects.cylinder())))
    }

    @Test fun goldenBuild123dSketchedCaseKeepsThePlacementRules() {
        val s = Scripts.phoneCaseBuild123d(block, FIVE_WAYS)!!
        assertEquals(PLAIN_BODY + SKETCH_CUTS + "result = part.part\n", s.substring(s.indexOf("with BuildPart()")))
        assertTrue("corner = 9.5  # ESTIMATED from a photo" in s && NONE !in s)
    }

    @Test fun openScadAndBuild123dPlaceEveryCutOutTheSame() {
        val scad = Regex("translate\\(\\[(.*)]\\) cube\\(\\[(.*)]\\);").findAll(Scripts.phoneCaseOpenScad(block, FIVE_WAYS)!!)
            .map { it.groupValues[1] to it.groupValues[2] }.toList().takeLast(FIVE_WAYS.cutouts.size)
        val brep = Regex("Locations\\(\\((.*)\\)\\):\n +Box\\((.*), align=").findAll(Scripts.phoneCaseBuild123d(block, FIVE_WAYS)!!)
            .map { it.groupValues[1] to it.groupValues[2] }.toList()
        assertEquals(FIVE_WAYS.cutouts.size, brep.size)
        assertEquals(scad, brep)
    }

    @Test fun badSketchesAreRefusedByBuild123dToo() {
        assertFailsWith<ExportRefused> { Scripts.phoneCaseBuild123d(block, CaseSketch(60.0, emptyList())) }
    }

    @Test fun aBlockBundleHoldsTheCaseScriptMeshAnd3mf() {
        val b = bundle()
        val stem = block.stem
        for (name in listOf("_phone_case.scad", "_phone_case_build123d.py", "_phone_case.stl", "_phone_case.3mf"))
            assertTrue(b.files.any { it.path == stem + name }, name)
        // Stored zip: the model XML is readable in place.
        val threeMf = b.text("${stem}_phone_case.3mf")
        assertTrue("unit=\"millimeter\"" in threeMf && "ASSUMED" in threeMf && "PLACEHOLDER" in threeMf)
        val mesh = CaseMesh.build(80.12, 50.02, 25.4)
        assertEquals(mesh.triangleCount, Regex("<triangle ").findAll(threeMf).count())
        assertEquals(mesh.vertexCount, Regex("<vertex ").findAll(threeMf).count())
        assertContentEquals(ThreeMf.package3mf(mesh, listOf("Title" to "x")).copyOf(64), b.file("${stem}_phone_case.3mf").bytes.copyOf(64))
    }

    @Test fun exportJsonNamesEveryAssumedConstantWithValueAndUnit() {
        val header = bundle().text("export.json")
        for (c in CaseDesign.assumed(null))
            assertTrue(Regex("\"name\": \"${c.name}\",\\s*\"value\": ${Fmt.num(c.value)},\\s*\"unit\": \"mm\"").containsMatchIn(header), c.name)
        assertTrue("\"openings\": \"$NONE\"" in header)
        assertTrue("\"cornerRadiusClass\": \"ASSUMED\"" in header)
        val cylinder = GoldenProjects.cylinder()
        val other = ExportSuite.generate(hardwareModel(cylinder), ctx, fromHardware(cylinder)).text("export.json")
        assertTrue("\"assumed\": []" in other && "phoneCase" !in other)
        val noCaseFiles = ExportSuite.generate(block, ctx, options = ExportOptions(scripts = false, meshes = false)).text("export.json")
        assertTrue("\"assumed\": []" in noCaseFiles && "phoneCase" !in noCaseFiles)
    }

    @Test fun withoutASketchEveryCaseOutputSaysThereAreNoOpenings() {
        val stem = block.stem
        for (sketch in listOf(null, CaseSketch(9.0, emptyList()))) {
            val b = bundle(sketch)
            for (name in listOf("${stem}_phone_case.scad", "${stem}_phone_case_build123d.py", "${stem}_phone_case.3mf", "export.json"))
                assertTrue(NONE in b.text(name), name)
            assertTrue(NONE in b.file("${stem}_phone_case.stl").bytes.copyOf(80).decodeToString())
        }
        val synthetic = ExportSuite.generate(modelOf(golden), ctx, golden.state.measurements)
        val stl = synthetic.file("${stem}_phone_case.stl").bytes.copyOf(80).decodeToString()
        assertTrue("SYNTHETIC" in stl && NONE in stl, stl)
    }

    @Test fun withCutOutsNoOutputClaimsThereAreNone() {
        val stem = block.stem
        val b = bundle(FIVE_WAYS)
        for (f in b.files.filter { "_phone_case" in it.path } + b.file("export.json")) assertFalse(NONE in f.bytes.decodeToString(), f.path)
        val header = b.text("export.json")
        assertTrue("\"cornerRadiusClass\": \"ESTIMATED\"" in header && "\"cornerRadiusMm\": 9.5" in header)
        assertTrue("\"name\": \"corner\"" !in header, "an ESTIMATED radius is not listed as ASSUMED")
        assertTrue("\"name\": \"cut_margin\"" in header)
        assertTrue("${stem}_phone_case.3mf" in header)
    }

    @Test fun aMeshThatDoesNotValidateRefusesTheExport() {
        val ir = golden.state.modelIRs.single()
        val sizes = mapOf("L" to 60.0, "W" to 40.0, "H" to 8.0)
        val small = ExportModel.from(
            ir.copy(parameters = ir.parameters.map { p -> p.copy(posterior = p.posterior.copy(mean = sizes.getValue(p.name))) }),
            golden.state.templateInstances.firstOrNull(), golden.state.measurements,
        )
        // Two camera holes whose margins meet at a corner: the surface nets give a non-manifold edge there.
        val pinch = CaseSketch(8.0, listOf(CaseCutout(CutoutRole.CAMERA, -15.0, -10.0, -5.0, 0.0), CaseCutout(CutoutRole.CAMERA, -3.0, 2.0, 8.0, 10.0)))
        assertFalse(CaseMesh.build(60.0, 40.0, 8.0, pinch).validate().valid, "the input must make a bad mesh")
        val refused = assertFailsWith<ExportRefused> { bundle(pinch, small) }
        assertTrue("phone case mesh" in refused.reasons.single(), refused.reasons.single())
        // Without meshes there is nothing to validate.
        ExportSuite.generate(small, ctx, options = ExportOptions(meshes = false, caseSketch = pinch))
    }

    @Test fun thePartMeshGoesThroughTheSameGate() {
        val open = Mesh(doubleArrayOf(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0), intArrayOf(0, 1, 2))
        val refused = assertFailsWith<ExportRefused> { ExportSuite.validated(open, "part") }
        assertTrue("part mesh" in refused.reasons.single() && "not closed" in refused.reasons.single())
    }
}
