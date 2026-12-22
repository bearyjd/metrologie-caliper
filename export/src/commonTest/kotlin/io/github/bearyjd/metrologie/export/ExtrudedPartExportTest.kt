package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.DiscreteChoice
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.geometry.HoleSpec
import io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.round
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Plates with any hole pattern, the slot plate and the L-bracket. All sizes are made up. */
class ExtrudedPartExportTest {
    private val slot = mapOf("L" to 72.4, "W" to 38.6, "T" to 4.2, "sw" to 6.8, "sl" to 31.4, "ex" to 14.6, "ey" to 11.3)
    private val bracket = mapOf("A" to 52.4, "B" to 37.9, "Wd" to 24.6, "t1" to 3.2, "t2" to 4.1)
    private val free = mapOf(
        "L" to 70.0, "W" to 50.0, "T" to 3.0, "x_0_0" to 9.0, "y_0_0" to 8.0, "d_0_0" to 4.0, "x_1_0" to 57.0, "y_1_0" to 9.5, "d_1_0" to 6.0,
        "x_0_1" to 11.0, "y_0_1" to 31.0, "d_0_1" to 5.0, "x_1_1" to 55.0, "y_1_1" to 33.0, "d_1_1" to 7.0,
    )
    private val context = ExportContext("FULL", null, "0.0.0", createdWall = "2026-01-01T00:00:00Z")
    private val project = GoldenProjects.block()

    /** The block fixture's model with another template and other values: placeholder uncertainty, like every reading today. */
    private fun model(templateId: String, values: Map<String, Double>, discrete: Map<String, String> = emptyMap()): ExportModel {
        val ir = project.state.modelIRs.single(); val p = ir.parameters.first()
        val params = values.map { (n, v) -> p.copy(name = n, posterior = p.posterior.copy(mean = v)) }
        val instance = project.state.templateInstances.first().copy(discrete = discrete.mapValues { DiscreteChoice(it.value, Confirmation.CONFIRMED_BY_USER, ValueSource.USER_ASSUMPTION) })
        return ExportModel.from(ir.copy(templateId = templateId, parameters = params), instance, project.state.measurements)
    }
    private fun slot(v: Map<String, Double> = slot) = model("slot_plate", v)
    private fun bracket(v: Map<String, Double> = bracket) = model("l_bracket", v)
    private fun grid(nx: Int, ny: Int, v: Map<String, Double>) = model("rect_plate_hole_grid", v, mapOf("nx" to "$nx", "ny" to "$ny"))

    /** A regular grid as the engine lists it: the shared sizes, and every hole that follows from them. */
    private fun regular(nx: Int, ny: Int, l: Double = 100.0, w: Double = 90.0, d: Double = 6.0, ex: Double = 8.0, ey: Double = 7.0, px: Double = 14.0, py: Double = 13.0) = buildMap {
        put("L", l); put("W", w); put("T", 3.4); put("ex", ex); put("ey", ey)
        if (nx * ny > 1) put("d", d)
        if (nx > 1) put("px", px)
        if (ny > 1) put("py", py)
        for (j in 0 until ny) for (i in 0 until nx) { put("x_${i}_$j", ex + i * px); put("y_${i}_$j", ey + j * py); put("d_${i}_$j", d) }
    }
    private fun refused(m: ExportModel): String {
        // The whole export is refused, not only one file of it.
        assertFailsWith<ExportRefused> { ExportSuite.generate(m, context) }
        return assertFailsWith<ExportRefused> { PartGeometry.from(m) }.reasons.single()
    }

    private fun assertClosedAndRight(g: PartGeometry) {
        val mesh = g.mesh(); val report = mesh.validate()
        assertTrue(report.valid, "$g: ${report.problems}")
        assertTrue(abs(report.volume / g.analyticVolume() - 1) < 6e-4, "$g: ${report.volume}")
        val size = mesh.bounds().size; val (x, y, z) = g.boundingSize()
        assertTrue(abs(size.x - x) < 1e-9 && abs(size.y - y) < 1e-9 && abs(size.z - z) < 1e-9, "$g: $size")
    }

    @Test fun volumeBoxAndClosedMesh() {
        for ((m, volume, box) in listOf(
            Triple(slot(), (72.4 * 38.6 - 24.6 * 6.8 - PI * 3.4 * 3.4) * 4.2, Triple(72.4, 38.6, 4.2)),
            Triple(bracket(), (52.4 * 3.2 + 34.7 * 4.1) * 24.6, Triple(52.4, 37.9, 24.6)),
            Triple(grid(2, 2, free), (70.0 * 50.0 - PI / 4 * (16 + 36 + 25 + 49)) * 3, Triple(70.0, 50.0, 3.0)),
        )) {
            val g = PartGeometry.from(m)
            assertEquals(volume, g.analyticVolume(), 1e-9)
            assertEquals(box, g.boundingSize())
            assertClosedAndRight(g)
        }
    }

    @Test fun everyGridOfTheTemplateIsBuilt() {
        for (nx in 1..6) for (ny in 1..6) {
            val g = PartGeometry.from(grid(nx, ny, regular(nx, ny))) as PartGeometry.PlateGrid
            assertEquals((100.0 * 90.0 - nx * ny * PI * 9) * 3.4, g.analyticVolume(), 1e-9)
            assertEquals(List(nx * ny) { 8.0 + it % nx * 14.0 to 7.0 + it / nx * 13.0 }, g.holes.map { it.cx to it.cy })
            assertClosedAndRight(g)
        }
    }

    /** Free centres, unequal diameters or both, for every number of holes. Such plates made the triangulation fail (review of #155). */
    @Test fun randomHolePatternsOfEveryGridAreBuilt() {
        val r = Random(155)
        fun size(from: Double, to: Double) = round(r.nextDouble(from, to) * 100) / 100
        for (nx in 1..6) for (ny in 1..6) for ((free, unequal) in listOf(true to true, true to false, false to true)) repeat(6) {
            // Pitch at least 12, centres off by at most 2, diameters at most 7: never closer than 1 mm.
            val px = size(12.0, 25.0); val py = size(12.0, 25.0); val shared = size(2.0, 7.0)
            fun off() = if (free) size(-2.0, 2.0) else 0.0
            val holes = List(nx * ny) { HoleSpec(8 + it % nx * px + off(), 8 + it / nx * py + off(), if (unequal) size(2.0, 7.0) else shared) }
            assertClosedAndRight(PartGeometry.PlateGrid(16 + (nx - 1) * px, 16 + (ny - 1) * py, 3.0, nx, ny, holes, !free, !unequal))
        }
    }

    /** With a fixed chord tolerance a large opening in a small plate cost more than 0.1 % of the material that is left. */
    @Test fun thinRimsAndRandomSizesStayWithinTheLimits() {
        for (rim in listOf(0.01, 0.1, 1.0)) for (s in listOf(3.0, 12.0, 60.0)) {
            assertClosedAndRight(PartGeometry.from(grid(1, 1, mapOf("L" to s, "W" to s, "T" to 2.0, "ex" to s / 2, "ey" to s / 2, "d_0_0" to s - 2 * rim))))
            assertClosedAndRight(PartGeometry.SlotPlate(3 * s, s, 2.0, s - 2 * rim, 3 * s - 2 * rim, rim, rim))
            assertClosedAndRight(PartGeometry.from(grid(3, 2, regular(3, 2, l = 3 * s + rim, w = 2 * s + rim, d = s - rim, ex = (s + rim) / 2, ey = (s + rim) / 2, px = s, py = s))))
        }
        val r = Random(11)
        repeat(60) {
            val sw = r.nextDouble(0.5, 30.0); val sl = sw + r.nextDouble(0.01, 80.0)
            val (a, b, c, d) = List(4) { r.nextDouble(0.01, 20.0) }
            assertClosedAndRight(PartGeometry.SlotPlate(a + sl + b, c + sw + d, r.nextDouble(0.5, 20.0), sw, sl, a, c))
            assertClosedAndRight(PartGeometry.LBracket(sl + a, sl + b, c, sw, sl))
        }
    }

    @Test fun overlapsAndFeaturesOutsideThePartAreRefusedWithAMessage() {
        assertTrue("holes 1 and 2 overlap" in refused(grid(3, 2, regular(3, 2, px = 6.0))))
        assertTrue("holes 1 and 4 overlap" in refused(grid(3, 2, regular(3, 2, py = 6.005))))
        assertTrue("holes 1 and 2 overlap" in refused(grid(2, 2, free + mapOf("x_1_0" to 12.0))))
        assertTrue("hole 3 does not lie inside" in refused(grid(3, 1, regular(3, 1, l = 39.0))))
        assertTrue("hole 1 does not lie inside" in refused(grid(1, 1, regular(1, 1, ey = 3.0))))
        for ((n, v) in listOf("ex" to 41.0, "ex" to 0.005, "ey" to 31.8, "L" to 46.0)) assertTrue("slot does not lie inside" in refused(slot(slot + (n to v))), "$n = $v")
        for (v in listOf(6.8, 5.0)) assertTrue("not longer than it is wide" in refused(slot(slot + ("sl" to v))))
        for (v in listOf(52.4, 52.395, 60.0)) assertTrue("leg 1 (52.4 mm long) does not reach past leg 2" in refused(bracket(bracket + ("t2" to v))))
        assertTrue("leg 2 (37.9 mm long) does not reach past leg 1" in refused(bracket(bracket + ("t1" to 37.9))))
        for ((m, name) in listOf(slot(slot + ("T" to 0.0)) to "slot plate", bracket(bracket + ("Wd" to -1.0)) to "L-bracket", grid(2, 2, free + ("d_1_0" to 0.0)) to "plate")) assertTrue("$name parameters must be positive" == refused(m))
        for (m in listOf(slot(slot + ("sw" to 0.001)), bracket(bracket + ("t1" to 0.001)), grid(2, 2, free + ("d_1_0" to 0.001)))) assertTrue("is below 0.01 mm" in refused(m))
        // On the limit they are parts like any other.
        for (m in listOf(slot(slot + ("ex" to 0.01)), slot(slot + ("sl" to 6.81)), bracket(bracket + ("t2" to 52.39)), grid(3, 1, regular(3, 1, px = 6.01)))) assertClosedAndRight(PartGeometry.from(m))
    }

    @Test fun aMissingUnknownOrContradictingParameterRefuses() {
        for (n in slot.keys) assertTrue("'$n'" in refused(slot(slot - n)))
        for (n in bracket.keys) assertTrue("'$n'" in refused(bracket(bracket - n)))
        for (n in free.keys) assertTrue("'$n'" in refused(grid(2, 2, free - n)))
        for (n in listOf("L", "ex", "ey", "px", "py")) assertTrue("'$n'" in refused(grid(3, 2, regular(3, 2) - n)))
        for (m in listOf(slot(slot + ("zz" to 4.0)), bracket(bracket + ("zz" to 4.0)), grid(3, 2, regular(3, 2) + ("zz" to 4.0)))) assertTrue("no place for zz" in refused(m))
        assertTrue("no place for px" in refused(grid(2, 2, free + ("px" to 48.0))))
        assertTrue("no place for px" in refused(grid(1, 2, regular(1, 2) + ("px" to 14.0))))
        for (n in listOf("x_2_1", "y_0_1", "d_1_1")) assertTrue("$n disagree" in refused(grid(3, 2, regular(3, 2).let { it + (n to it.getValue(n) + 0.01) })))
        for (d in listOf(emptyMap(), mapOf("nx" to "3"), mapOf("nx" to "7", "ny" to "2"), mapOf("nx" to "a", "ny" to "2"))) assertTrue("number of holes" in refused(model("rect_plate_hole_grid", regular(3, 2), d)))
    }

    @Test fun everyFormatOfTheFourHolePlateIsWritten() {
        val options = ExportOptions(freeCadMacro = true)
        fun names(m: ExportModel) = ExportSuite.generate(m, context, options = options).files.map { it.path.removePrefix(m.stem) }
        val plate = names(modelOf(GoldenProjects.fourHolePlate()))
        for (m in listOf(slot(), bracket(), grid(3, 2, regular(3, 2)), grid(2, 2, free))) {
            assertEquals(plate, names(m), m.templateId)
            // 80 bytes of STL header hold the whole label.
            assertTrue(ExportSuite.stl(m).copyOf(80).decodeToString().trimEnd('\u0000', ' ').endsWith("UNVERIFIED"))
        }
        for ((m, words) in listOf(slot() to "semicircular ends", bracket() to "square to each other"))
            for (f in ExportSuite.generate(m, context, options = options).files) if (!f.path.endsWith(".stl")) assertTrue(words in f.bytes.decodeToString(), "${m.templateId} ${f.path}")
    }

    /** What the scripts build is checked by the export check with the real programs; this only shows that they use the parameters. */
    @Test fun scriptBodiesUseTheParameters() {
        for (s in listOf(Scripts.openScad(grid(3, 2, regular(3, 2))), Scripts.cadQuery(grid(3, 2, regular(3, 2))), Scripts.build123d(grid(3, 2, regular(3, 2))))) assertTrue("ex + 2 * px, ey + py, d" in s, s)
        for (s in listOf(Scripts.openScad(grid(2, 2, free)), Scripts.cadQuery(grid(2, 2, free)), Scripts.build123d(grid(2, 2, free)))) assertTrue("x_1_0, y_1_0, d_1_0" in s, s)
        assertTrue("ex, ey, d_0_0" in Scripts.openScad(grid(1, 1, regular(1, 1))))
        assertTrue(".slot2D(sl, sw)" in Scripts.cadQuery(slot()) && "SlotOverall(sl, sw)" in Scripts.build123d(slot()))
        assertTrue("polygon([[0, 0], [A, 0], [A, t1], [t2, t1], [t2, B], [0, B]]);" in Scripts.openScad(bracket()))
    }

    /** The macro has not been run in FreeCAD. This counts the constraints; the numbers are worked out in the comments of [Scripts]. */
    @Test fun freeCadSketchesHaveOneConstraintPerFreeNumber() {
        fun count(m: ExportModel, word: String) = Regex(word).findAll(Scripts.freeCadMacro(m)).count()
        val holes = grid(3, 2, regular(3, 2))
        assertEquals(6, count(holes, "(?m)^    \\(\"\\d_\\d\", "))
        assertEquals(3, count(holes, "(?m)^    named\\("))
        // L and W of the plate, then sw, sl, ex and ey
        assertEquals(2 + 4, count(slot(), "(?m)^named\\("))
        assertEquals(4, count(bracket(), "(?m)^named\\("))
        for (m in listOf(holes, slot(), bracket())) assertTrue("PAD_LENGTH = ${if (m.templateId == "l_bracket") "Wd" else "T"}\n" in Scripts.freeCadMacro(m))
    }

    @Test fun drawingsShowEveryDimensionOnce() {
        val slotDrawing = Drawings.of(slot())
        val arcs = slotDrawing.entities.filterIsInstance<DrawEntity.Arc>()
        assertEquals(listOf(270.0 to 90.0, 90.0 to 270.0), arcs.map { it.startDeg to it.endDeg })
        assertTrue(arcs.all { it.r == 3.4 && abs(it.cy - 14.7) < 1e-9 })
        assertEquals(2, Regex("<path d=\"M \\S+ \\S+ A 3.4 3.4 0 0 0 ").findAll(Svg.write(slotDrawing)).count())
        assertEquals(2, Regex("\nARC\n").findAll(Dxf.write(slotDrawing)).count())
        val shared = listOf("L", "W", "T", "d", "ex", "ey", "px", "py")
        for ((m, names) in listOf(
            slot() to slot.keys, bracket() to bracket.keys, grid(2, 2, free) to free.keys, grid(3, 2, regular(3, 2)) to shared,
            grid(1, 1, regular(1, 1)) to listOf("L", "W", "T", "ex", "ey", "d_0_0"),
        )) {
            val texts = Drawings.of(m).entities.filterIsInstance<DrawEntity.Text>()
            val dims = texts.map { it.text.removePrefix("DIA ") }.filter { " mm MEASURED s=" in it }
            assertEquals(names.sorted(), dims.map { it.substringBefore(' ') }.sorted(), m.templateId)
            // No two texts share a place (text width as in Drawing.bounds).
            for (i in texts.indices) for (j in 0 until i) {
                val (p, q) = texts[i] to texts[j]
                assertTrue(abs(p.y - q.y) >= 3.0 || p.x >= q.x + q.text.length * 3 * 0.62 || q.x >= p.x + p.text.length * 3 * 0.62, "$p and $q")
            }
        }
    }
}
