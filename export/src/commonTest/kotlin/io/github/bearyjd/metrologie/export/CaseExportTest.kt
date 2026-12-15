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
) + cut("BUTTON", "-1, cy - 0 - cut_margin, wall", "(wall + max(fit + 1, lip + 0.5)) + 1, (cy - -12 + cut_margin) - (cy - 0 - cut_margin), total_h") +
    cut(
        "BUTTON", "cav_l + 2 * wall - (wall + max(fit + 1, lip + 0.5)), cy - 6 - cut_margin, wall",
        "(wall + max(fit + 1, lip + 0.5)) + 1, (cy - -6 + cut_margin) - (cy - 6 - cut_margin), total_h",
    ) + cut("PORT", "cx - 5 - cut_margin, -1, wall", "(cx - -5 + cut_margin) - (cx - 5 - cut_margin), (wall + max(fit + 1, lip + 0.5)) + 1, total_h") +
    cut(
        "SPEAKER", "cx - 20 - cut_margin, cav_w + 2 * wall - (wall + max(fit + 1, lip + 0.5)), wall",
        "(cx - 10 + cut_margin) - (cx - 20 - cut_margin), (wall + max(fit + 1, lip + 0.5)) + 1, total_h",
    )

private val ctx = ExportContext("foss", null, "test", createdWall = "2026-12-14T00:00:00Z")

class CaseExportTest {
    private val golden = GoldenProjects.block()
    private val block: ExportModel = hardwareModel(golden)

    private fun bundle(sketch: CaseSketch? = null, model: ExportModel = block): ExportBundle =
        ExportSuite.generate(model, ctx, fromHardware(golden), options = ExportOptions(caseSketch = sketch, caseThreeMf = true))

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
        val synthetic = ExportSuite.generate(modelOf(golden), ctx, golden.state.measurements, options = ExportOptions(caseThreeMf = true))
        val stl = synthetic.file("${stem}_phone_case.stl").bytes.copyOf(80).decodeToString()
        assertTrue("SYNTHETIC" in stl && NONE in stl, stl)
    }

    @Test fun exportJsonListsEveryCutOutWithItsValuesAsEstimatedAndConfirmed() {
        val header = bundle(FIVE_WAYS).text("export.json")
        assertEquals(FIVE_WAYS.cutouts.size, Regex("\"valueClass\": \"ESTIMATED\",\\s*\"confirmedByUser\": true").findAll(header).count())
        assertTrue(Regex("\"role\": \"CAMERA\",\\s*\"x0Mm\": -35,\\s*\"y0Mm\": -20,\\s*\"x1Mm\": -15,\\s*\"y1Mm\": -5").containsMatchIn(header), header)
        assertTrue("\"cutouts\"" !in bundle(null).text("export.json") && "\"cutouts\"" !in bundle(CaseSketch(9.0, emptyList())).text("export.json"))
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

    @Test fun aRadiusThatWasNotFittedFromThePhotoIsExportedAsAssumedNotEstimated() {
        val unfitted = CaseSketch(8.0, FIVE_WAYS.cutouts, cornerRadiusFitted = false)
        val b = bundle(unfitted)
        val header = b.text("export.json")
        assertTrue("\"cornerRadiusClass\": \"ASSUMED\"" in header && "\"cornerRadiusClass\": \"ESTIMATED\"" !in header, header)
        assertTrue("\"name\": \"corner\"" in header, "listed among the assumed constants")
        assertTrue("\"cut_margin\"" in header)
        for (ext in listOf("scad", "_build123d.py")) {
            val script = b.files.single { it.path.endsWith("_phone_case.$ext") || it.path.endsWith("_phone_case$ext") }.bytes.decodeToString()
            assertTrue(script.lines().single { it.startsWith("corner = ") }.contains("ASSUMED"), script)
            assertFalse("ESTIMATED from a photo (not measured)" in script.lines().single { it.startsWith("corner = ") })
        }
        assertEquals(FIVE_WAYS.cutouts.size, Regex("\"valueClass\": \"ESTIMATED\",\\s*\"confirmedByUser\": true").findAll(header).count(), "cut-outs stay ESTIMATED")
    }

    @Test fun aFittedSketchStaysEstimatedByDefault() {
        assertTrue(FIVE_WAYS.cornerRadiusFitted)
        assertTrue(CaseDesign.assumed(FIVE_WAYS).none { it.name == "corner" })
        assertEquals(1, CaseDesign.assumed(CaseSketch(8.0, emptyList(), cornerRadiusFitted = false)).count { it.name == "corner" })
    }

    @Test fun byDefaultAnExportHasNoCaseThreeMf() {
        val stem = block.stem
        val b = ExportSuite.generate(block, ctx, fromHardware(golden))
        val paths = b.files.map { it.path }
        assertTrue("${stem}_phone_case.3mf" !in paths, paths.toString())
        for (name in listOf("_phone_case.scad", "_phone_case_build123d.py", "_phone_case.stl")) assertTrue(stem + name in paths, name)
        assertTrue("_phone_case.3mf" !in b.text("export.json"))
        assertTrue(b.exportId != bundle().exportId, "the option is part of the export id")
    }

    /** A hardware-read block of the given size. */
    private fun sized(l: Double, w: Double, h: Double): ExportModel {
        val ir = golden.state.modelIRs.single()
        val sizes = mapOf("L" to l, "W" to w, "H" to h)
        return ExportModel.from(
            ir.copy(parameters = ir.parameters.map { p -> p.copy(posterior = p.posterior.copy(mean = sizes.getValue(p.name))) }),
            golden.state.templateInstances.firstOrNull(), golden.state.measurements,
        )
    }

    @Test fun roundBlockSizesGetACaseMesh() {
        for ((l, w, h) in listOf(Triple(10.0, 10.0, 10.0), Triple(20.0, 10.0, 5.0), Triple(15.0, 10.0, 3.0))) {
            val model = sized(l, w, h)
            val report = CaseMesh.build(l, w, h).validate()
            assertTrue(report.valid, "$l x $w x $h: ${report.problems}")
            val b = ExportSuite.generate(model, ctx, options = ExportOptions(caseThreeMf = true))
            for (name in listOf(".stl", "_phone_case.stl", "_phone_case.3mf")) assertTrue(b.files.any { it.path == model.stem + name }, "$l x $w x $h $name")
            assertTrue(b.omissions.isEmpty() && "meshOmitted" !in b.text("export.json"))
        }
    }

    @Test fun aCaseMeshThatDoesNotValidateIsLeftOutAndSaidSo() {
        val small = sized(60.0, 40.0, 8.0)
        // Two camera holes whose margins meet at a corner: the surface nets give a non-manifold edge there.
        val pinch = CaseSketch(8.0, listOf(CaseCutout(CutoutRole.CAMERA, -15.0, -10.0, -5.0, 0.0), CaseCutout(CutoutRole.CAMERA, -3.0, 2.0, 8.0, 10.0)))
        assertFalse(CaseMesh.build(60.0, 40.0, 8.0, pinch).validate().valid, "the input must make a bad mesh")
        val b = bundle(pinch, small)
        val paths = b.files.map { it.path }
        assertTrue("${small.stem}_phone_case.stl" !in paths && "${small.stem}_phone_case.3mf" !in paths, paths.toString())
        for (name in listOf(".stl", ".3mf", ".scad", "_phone_case.scad", "_phone_case_build123d.py")) assertTrue(small.stem + name in paths, name)
        val reason = b.omissions.single()
        assertTrue("phone case mesh" in reason && "failed validation" in reason, reason)
        assertTrue("\"meshOmitted\": \"$reason\"" in b.text("export.json"))
    }

    @Test fun aBlockTooNarrowForTheScreenOpeningGetsNoCaseFiles() {
        // open = size + 2 * fit - 2 * lip = size - 1 mm, and the 0.3 mm mesh grid cannot resolve an opening under three steps.
        for ((l, w) in listOf(60.0 to 0.8, 60.0 to 1.0, 60.0 to 1.2, 60.0 to 1.9, 0.9 to 8.0)) {
            val model = sized(l, w, 8.0)
            assertEquals(null, Scripts.phoneCaseOpenScad(model))
            assertEquals(null, Scripts.phoneCaseBuild123d(model))
            val b = ExportSuite.generate(model, ctx, options = ExportOptions(caseThreeMf = true))
            assertTrue(b.files.none { "_phone_case" in it.path }, "$l x $w")
            assertTrue(b.files.any { it.path == model.stem + ".stl" })
            assertTrue("no phone case" in b.omissions.single())
            val header = b.text("export.json")
            assertTrue("\"assumed\": []" in header && "\"omitted\": \"${b.omissions.single()}\"" in header, header)
        }
        assertTrue(Scripts.phoneCaseBuild123d(sized(60.0, 2.0, 8.0)) != null)
    }

    @Test fun theCaseNotesDoNotSayWhereTheSizesCameFrom() {
        // A typed value is not a caliper reading; each parameter line already names its own source.
        for (s in listOf(Scripts.phoneCaseOpenScad(block)!!, Scripts.phoneCaseBuild123d(block)!!)) assertFalse("from the caliper)" in s, s)
    }

    @Test fun anExportWithoutScriptsOrMeshesBuildsNoGeometry() {
        // Holes wider than their pitch: the part cannot be built, the readings can still be written.
        val plate = GoldenProjects.fourHolePlate()
        val ir = plate.state.modelIRs.single()
        val overlapping = ExportModel.from(
            ir.copy(parameters = ir.parameters.map { p -> if (p.name == "d") p.copy(posterior = p.posterior.copy(mean = 25.0)) else p }),
            plate.state.templateInstances.firstOrNull(), plate.state.measurements,
        )
        assertFailsWith<ExportRefused> { PartGeometry.from(overlapping) }
        val b = ExportSuite.generate(overlapping, ctx, plate.state.measurements, options = ExportOptions(scripts = false, meshes = false, drawings = false))
        assertTrue(b.files.any { it.path == "readings.csv" })
    }

    @Test fun theCaseStlHeaderSaysPlaceholder() {
        for (sketch in listOf(null, FIVE_WAYS)) for (model in listOf(modelOf(golden), hardwareModel(golden))) {
            assertTrue(model.hasPlaceholder, "the fixture rests on PLACEHOLDER uncertainty")
            val b = ExportSuite.generate(model, ctx, options = ExportOptions(caseSketch = sketch))
            val header = b.file("${model.stem}_phone_case.stl").bytes.copyOf(80).decodeToString()
            assertTrue("PLACEHOLDER" in header && "ASSUMED" in header, header)
            assertEquals(model.synthetic, "SYNTHETIC" in header, header)
            if (sketch == null) assertTrue(NONE in header, header)
        }
    }

    @Test fun thePartMeshGoesThroughTheSameGate() {
        val open = Mesh(doubleArrayOf(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0), intArrayOf(0, 1, 2))
        val refused = assertFailsWith<ExportRefused> { ExportSuite.validated(open, "part") }
        assertTrue("part mesh" in refused.reasons.single() && "not closed" in refused.reasons.single())
    }
}
