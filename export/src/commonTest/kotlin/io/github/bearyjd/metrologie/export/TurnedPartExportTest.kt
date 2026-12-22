package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects
import kotlin.math.PI
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Hollow cylinder, cylinder with a blind bore and stepped shaft. All sizes are made up. */
class TurnedPartExportTest {
    private val tube = mapOf("D" to 31.6, "L" to 47.2, "Di" to 18.4)
    private val cup = tube + ("Hb" to 29.8)
    private val shaft = mapOf("D_1" to 18.6, "l_1" to 14.3, "D_2" to 27.4, "l_2" to 9.7, "D_3" to 12.2, "l_3" to 21.6)
    private val context = ExportContext("FULL", null, "0.0.0", createdWall = "2026-01-01T00:00:00Z")
    private val project = GoldenProjects.block()

    /** The block fixture's model with another template and other values: placeholder uncertainty, like every reading today. */
    private fun model(templateId: String, values: Map<String, Double>): ExportModel {
        val ir = project.state.modelIRs.single(); val p = ir.parameters.first()
        val params = values.map { (n, v) -> p.copy(name = n, posterior = p.posterior.copy(mean = v)) }
        return ExportModel.from(ir.copy(templateId = templateId, parameters = params), null, project.state.measurements)
    }
    private fun tube(v: Map<String, Double> = tube) = model("cylinder_hollow", v)
    private fun cup(v: Map<String, Double> = cup) = model("cylinder_hollow_blind", v)
    private fun shaft(v: Map<String, Double> = shaft) = model("stepped_shaft_${v.size / 2}", v)
    private fun refused(m: ExportModel): String {
        // The whole export is refused, not only one file of it.
        assertFailsWith<ExportRefused> { ExportSuite.generate(m, context) }
        return assertFailsWith<ExportRefused> { PartGeometry.from(m) }.reasons.single()
    }

    @Test fun volumeBoxAndClosedMesh() {
        val quarter = PI / 4
        for ((m, volume, box) in listOf(
            Triple(tube(), quarter * (31.6 * 31.6 - 18.4 * 18.4) * 47.2, Triple(31.6, 31.6, 47.2)),
            Triple(cup(), quarter * (31.6 * 31.6 * 47.2 - 18.4 * 18.4 * 29.8), Triple(31.6, 31.6, 47.2)),
            Triple(shaft(), quarter * (18.6 * 18.6 * 14.3 + 27.4 * 27.4 * 9.7 + 12.2 * 12.2 * 21.6), Triple(27.4, 27.4, 45.6)),
        )) {
            val g = PartGeometry.from(m)
            assertEquals(volume, g.analyticVolume(), 1e-9)
            assertClosedAndRight(g)
            val size = g.boundingSize()
            for ((a, b) in listOf(box.first to size.first, box.second to size.second, box.third to size.third)) assertEquals(a, b, 1e-9)
        }
    }

    private fun assertClosedAndRight(g: PartGeometry) {
        val mesh = g.mesh(); val report = mesh.validate()
        assertTrue(report.valid, "$g: ${report.problems}")
        assertTrue(abs(report.volume / g.analyticVolume() - 1) < 6e-4, "$g: ${report.volume}")
        val size = mesh.bounds().size; val (x, y, z) = g.boundingSize()
        assertTrue(abs(size.x - x) < 1e-9 && abs(size.y - y) < 1e-9 && abs(size.z - z) < 1e-9, "$g: $size")
    }

    /** One number of corners for every circle: with one tolerance per circle a thin wall lost far more than 0.1 % of its volume. */
    @Test fun thinWallsAndRandomSizesStayWithinTheLimits() {
        for (wall in listOf(0.01, 0.1, 1.0)) for (d in listOf(3.0, 6.0, 30.0, 150.0)) assertClosedAndRight(PartGeometry.BoredCylinder(d, 20.0, d - 2 * wall))
        val r = Random(7)
        repeat(60) {
            val d = r.nextDouble(1.0, 150.0); val len = r.nextDouble(1.0, 200.0); val bore = d * r.nextDouble(0.05, 0.98)
            assertClosedAndRight(PartGeometry.BoredCylinder(d, len, bore, if (it % 2 == 0) len * r.nextDouble(0.05, 0.95) else null))
            val k = 2 + it % 7
            assertClosedAndRight(PartGeometry.SteppedShaft(List(k) { r.nextDouble(1.0, 80.0) }, List(k) { r.nextDouble(0.5, 60.0) }))
        }
    }

    @Test fun degenerateWallsFloorsAndStepsAreRefusedWithAMessage() {
        for (di in listOf(31.6, 31.59, 40.0)) assertTrue("no wall" in refused(tube(tube + ("Di" to di))), "$di")
        for (hb in listOf(47.2, 47.195, 60.0)) assertTrue("no floor" in refused(cup(cup + ("Hb" to hb))), "$hb")
        for (d in listOf(18.6, 18.61)) refused(shaft(shaft + ("D_2" to d))).let { assertTrue("steps 1 and 2 have no shoulder" in it, it) }
        assertTrue("step 2 is smaller" in refused(shaft(shaft + ("l_2" to 0.001))))
        for ((m, name) in listOf(tube(tube + ("Di" to -1.0)) to "hollow", cup(cup + ("Hb" to 0.0)) to "hollow", shaft(shaft + ("l_3" to 0.0)) to "stepped")) assertTrue("$name" in refused(m) && "positive" in refused(m))
        // On the limit, and steps of one diameter that are not neighbours, are parts like any other.
        for (m in listOf(tube(tube + ("Di" to 31.58)), cup(cup + ("Hb" to 47.19)), shaft(shaft + ("D_2" to 18.62)), shaft(shaft + ("D_3" to 18.6)))) assertClosedAndRight(PartGeometry.from(m))
    }

    @Test fun aMissingOrUnknownParameterRefuses() {
        for (n in tube.keys) assertTrue("'$n'" in refused(tube(tube - n)))
        assertTrue("'Hb'" in refused(cup(tube)))
        assertTrue("Hb" in refused(tube(cup)))
        assertTrue("d" in refused(shaft(shaft - "l_3" + ("d" to 4.0))))
        for (id in listOf("stepped_shaft", "stepped_shaft_1", "stepped_shaft_9")) assertFailsWith<ExportRefused> { model(id, shaft) }
    }

    @Test fun everyFormatOfThePlainCylinderIsWritten() {
        val options = ExportOptions(freeCadMacro = true)
        val plain = ExportSuite.generate(modelOf(GoldenProjects.cylinder()), context, options = options).files.map { it.path.substringAfter("ir-0001") }.map { it.replace(Regex("^.*(?=[._](scad|cadquery|build123d|FCMacro|svg|dxf|stl|3mf))"), "") }
        for (m in listOf(tube(), cup(), shaft())) {
            val b = ExportSuite.generate(m, context, options = options)
            assertEquals(plain, b.files.map { it.path.removePrefix(m.stem) }, m.templateId)
            // 80 bytes of STL header hold the whole label.
            assertTrue(b.file("${m.stem}.stl").bytes.copyOf(80).decodeToString().trimEnd('\u0000', ' ').endsWith("UNVERIFIED"))
        }
    }

    /** Coaxial, flat floor, square shoulders: nothing was measured, so every file with room for a sentence says so. */
    @Test fun theAssumedShapeIsStatedAndOldPartsSayNothingNew() {
        for ((m, words) in listOf(tube() to "go straight through", cup() to "flat floor", shaft() to "square shoulders")) {
            val b = ExportSuite.generate(m, context, options = ExportOptions(freeCadMacro = true))
            for (f in b.files) if (!f.path.endsWith(".stl")) assertTrue(words in f.bytes.decodeToString(), "${m.templateId} ${f.path}")
        }
        for (p in listOf(GoldenProjects.fourHolePlate(), GoldenProjects.block(), GoldenProjects.cylinder())) {
            val b = ExportSuite.generate(modelOf(p), context)
            assertTrue(b.files.none { f -> "assumedShape" in f.bytes.decodeToString() || "ASSUMED shape" in f.bytes.decodeToString() })
        }
    }

    @Test fun scriptBodiesUseTheParameters() {
        val align = "align=(Align.CENTER, Align.CENTER, Align.MIN)"
        assertTrue("    cylinder(d = D, h = L);\n    translate([0, 0, -1]) cylinder(d = Di, h = L + 2);\n" in Scripts.openScad(tube()))
        assertTrue("    translate([0, 0, L - Hb]) cylinder(d = Di, h = Hb + 1);\n" in Scripts.openScad(cup()))
        assertTrue("    [D_3 / 2, l_1 + l_2],\n    [D_3 / 2, l_1 + l_2 + l_3],\n    [0, l_1 + l_2 + l_3]\n]);" in Scripts.openScad(shaft()))
        assertTrue(".hole(Di)" in Scripts.cadQuery(tube()) && ".circle(Di / 2).cutBlind(-Hb)" in Scripts.cadQuery(cup()) && ".circle(D_3 / 2).extrude(l_3)" in Scripts.cadQuery(shaft()))
        assertTrue("Locations((0, 0, L - Hb)):\n        Cylinder(Di / 2, Hb + 1, $align, mode=Mode.SUBTRACT)" in Scripts.build123d(cup()))
        assertTrue("Locations((0, 0, l_1 + l_2)):\n        Cylinder(D_3 / 2, l_3, $align)" in Scripts.build123d(shaft()))
    }

    /** The macro has not been run in FreeCAD. This counts: N axis-parallel lines have N free coordinates and need N constraints beyond closing and direction. */
    @Test fun freeCadSketchHasOneConstraintPerFreeCoordinate() {
        for ((m, corners) in listOf(tube() to 4, cup() to 6, shaft() to 8)) {
            val s = Scripts.freeCadMacro(m)
            assertEquals(corners, Regex("(?m)^    \\(.*\\),$").findAll(s).count())
            val named = Regex("(?m)^named\\(").findAll(s).count()
            assertEquals(m.params.size, named)
            assertEquals(corners, named + if ("\"PointOnObject\", 0, 1, -1" in s) 1 else 2)
            assertTrue("XZ_Plane" in s && "PartDesign::Revolution" in s && "PAD_LENGTH" !in s && "assert sk.DoF == 0" in s)
        }
    }

    @Test fun drawingsShowTheBoreAndEveryDimension() {
        fun outline(d: Drawing) = d.entities.filterIsInstance<DrawEntity.Line>().filter { it.layer == DrawLayer.OUTLINE }
        val c = Drawings.of(cup())
        assertTrue(DrawEntity.Line(47.2 - 29.8, 6.6, 47.2 - 29.8, 25.0, DrawLayer.OUTLINE).let { w -> outline(c).any { abs(it.x1 - w.x1) + abs(it.y1 - w.y1) + abs(it.x2 - w.x2) + abs(it.y2 - w.y2) < 1e-9 } })
        assertEquals(listOf(15.8, 9.2), c.entities.filterIsInstance<DrawEntity.Circle>().map { it.r })
        assertEquals(6, outline(Drawings.of(tube())).size)
        for ((m, d) in listOf(tube(), cup(), shaft()).map { it to Drawings.of(it) }) {
            val texts = d.entities.filterIsInstance<DrawEntity.Text>().map { it.text }
            for (p in m.params) assertTrue(texts.any { it.removePrefix("DIA ").startsWith("${p.name} ${Fmt.num(p.valueMm)} mm MEASURED") }, "${m.templateId} ${p.name}")
        }
        // No two texts of the shaft share a place (text width as in Drawing.bounds).
        val t = Drawings.of(shaft()).entities.filterIsInstance<DrawEntity.Text>()
        for (i in t.indices) for (j in 0 until i) {
            val apart = abs(t[i].y - t[j].y) >= 3.0 || t[i].x >= t[j].x + t[j].text.length * 3 * 0.62 || t[j].x >= t[i].x + t[i].text.length * 3 * 0.62
            assertTrue(apart, "${t[i]} and ${t[j]}")
        }
    }
}
