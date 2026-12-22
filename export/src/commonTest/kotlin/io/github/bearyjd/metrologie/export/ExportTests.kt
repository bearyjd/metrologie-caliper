package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.Measurement
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.testing.fixtures.GoldenProject
import io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects
import kotlin.math.PI
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The readings of a golden project as a real instrument would have left them. The projects were written by the simulator, and an export of
 * simulated readings says so in every file ([SyntheticExportTest]); the tests of what an ordinary export looks like, the pinned bytes
 * among them, need readings that are not simulated. Nothing the exports print but the simulator's mark changes.
 */
internal fun hardwareReadings(p: GoldenProject): List<Measurement> = p.state.measurements.map { m ->
    m.copy(instrument = m.instrument?.copy(transport = TransportKind.BLE_GATT, driver = m.instrument!!.driver.copy(driverId = "sylvac")))
}

internal fun modelOf(p: GoldenProject, policy: PlaceholderPolicy = PlaceholderPolicy.LABEL): ExportModel {
    val ir = p.state.modelIRs.single()
    return ExportModel.from(ir, p.state.templateInstances.firstOrNull(), hardwareReadings(p), policy)
}

class ModelAndPolicyTest {
    @Test fun plateParametersAreCarriedWithProvenance() {
        val m = modelOf(GoldenProjects.fourHolePlate())
        assertEquals("rect_plate_4_holes", m.templateId)
        assertEquals(60.12, m.param("L").valueMm)
        assertEquals(ValueClass.MEASURED, m.param("L").valueClass)
        assertEquals(ValueClass.INFERRED, m.param("ex").valueClass)
        assertTrue(m.param("L").placeholder)
        assertTrue(m.param("L").instrument!!.contains("FIXTURE-0001"))
        assertTrue(m.hasPlaceholder)
        assertTrue(m.statusLine().contains("determined, unverified"))
        assertEquals("2 (CONFIRMED_BY_USER)", m.discrete["nx"])
    }

    @Test fun cylinderWithGaugeBlockCheckHasNoPlaceholder() {
        val m = modelOf(GoldenProjects.cylinder())
        assertTrue(!m.hasPlaceholder, "cylinder fixture cites a gauge-block-check budget")
        assertEquals(ModelStatus.VERIFIED, m.status)
        assertTrue(m.bannerLines().none { it.startsWith("WARNING") })
    }

    @Test fun refusePolicyRefusesPlaceholderModels() {
        val e = assertFailsWith<ExportRefused> { modelOf(GoldenProjects.fourHolePlate(), PlaceholderPolicy.REFUSE) }
        assertTrue(e.reasons.single().contains("PLACEHOLDER"))
        modelOf(GoldenProjects.cylinder(), PlaceholderPolicy.REFUSE) // no placeholder: allowed
    }

    @Test fun generateRefusesWhenOptionsDemandIt() {
        val p = GoldenProjects.block()
        val m = modelOf(p)
        val ctx = ExportContext("FULL", null, "0.0.0", createdWall = "2026-12-06T14:00:00Z")
        assertFailsWith<ExportRefused> { ExportSuite.generate(m, ctx, p.state.measurements, p.state.rawFrames, ExportOptions(policy = PlaceholderPolicy.REFUSE)) }
        assertFailsWith<ExportRefused> { MeasurementExport.json(p.state.measurements, p.state.rawFrames, PlaceholderPolicy.REFUSE) }
        assertFailsWith<ExportRefused> { MeasurementExport.csv(p.state.measurements, p.state.rawFrames, PlaceholderPolicy.REFUSE) }
    }

    @Test fun missingEvidenceMeasurementCountsAsPlaceholder() {
        val p = GoldenProjects.cylinder()
        val m = ExportModel.from(p.state.modelIRs.single(), null, emptyList())
        assertTrue(m.hasPlaceholder, "unresolvable evidence must fail safe")
    }

    @Test fun underConstrainedModelIsRefused() {
        val p = GoldenProjects.block()
        val ir = p.state.modelIRs.single()
        val bad = ir.copy(status = ModelStatus.UNDER_CONSTRAINED)
        assertFailsWith<ExportRefused> { ExportModel.from(bad, null, p.state.measurements) }
        val undetermined = ir.copy(parameters = ir.parameters.map { if (it.name == "H") it.copy(nullSpaceFraction = 0.4) else it })
        assertTrue(assertFailsWith<ExportRefused> { ExportModel.from(undetermined, null, p.state.measurements) }.reasons.any { it.contains("'H'") })
    }

    @Test fun unsupportedTemplateIsRefused() {
        val p = GoldenProjects.block()
        val ir = p.state.modelIRs.single().copy(templateId = "stepped_shaft")
        assertFailsWith<ExportRefused> { ExportModel.from(ir, null, p.state.measurements) }
    }
}

class ScriptTest {
    private val plate = modelOf(GoldenProjects.fourHolePlate())
    private val block = modelOf(GoldenProjects.block())
    private val cyl = modelOf(GoldenProjects.cylinder())

    @Test fun scriptsContainExactParameterValuesAndProvenance() {
        for (s in listOf(Scripts.openScad(plate), Scripts.cadQuery(plate), Scripts.build123d(plate), Scripts.freeCadMacro(plate))) {
            for ((n, v) in listOf("L" to "60.12", "W" to "40.05", "T" to "6", "d" to "8.01", "ex" to "10.985", "px" to "20.03"))
                assertTrue(Regex("(?m)^$n = $v[; ]").containsMatchIn(s), "parameter line $n = $v missing in:\n$s")
            assertTrue(s.contains("MEASURED, sigma 0.0231 mm, instrument Simulated fixture caliper 0.01 mm (FIXTURE-0001)"))
            assertTrue(s.contains("INFERRED, sigma 0.0327 mm"))
            assertTrue(s.contains("uncertainty PLACEHOLDER (unverified)"))
            assertTrue(s.contains("WARNING: PLACEHOLDER uncertainty"))
            assertTrue(s.contains("determined, unverified"))
            assertTrue(s.contains("ASSUMED"), "ey convention is labelled ASSUMED")
        }
    }

    @Test fun bannerAbsentWhenNoPlaceholder() {
        for (s in listOf(Scripts.openScad(cyl), Scripts.cadQuery(cyl), Scripts.build123d(cyl))) {
            assertTrue(!s.contains("WARNING: PLACEHOLDER"))
            assertTrue(s.contains("D = 30.01") && s.contains("L = 100.03"))
            assertTrue(s.contains("GAUGE_BLOCK_CHECK"))
        }
    }

    @Test fun goldenOpenScadPlate() = assertEquals(Golden.openScadPlate, Scripts.openScad(plate))
    @Test fun goldenCadQueryPlate() = assertEquals(Golden.cadQueryPlate, Scripts.cadQuery(plate))
    @Test fun goldenBuild123dPlate() = assertEquals(Golden.build123dPlate, Scripts.build123d(plate))
    @Test fun phoneCaseOnlyForBlocksAndLabelsAssumptions() {
        val scad = Scripts.phoneCaseOpenScad(block)!!
        assertTrue("L = 80.12;" in scad && "W = 50.02;" in scad && "H = 25.4;" in scad)
        assertTrue(scad.lines().filter { it.startsWith("fit =") || it.startsWith("wall =") || it.startsWith("lip") || it.startsWith("corner =") }.all { "ASSUMED" in it })
        assertTrue("NOT included" in scad)
        assertEquals(null, Scripts.phoneCaseOpenScad(cyl))
    }

    @Test fun sketchedCaseLabelsRadiusAndCutsTheRightWalls() {
        val sk = CaseSketch(9.5, listOf(
            CaseCutout(CutoutRole.CAMERA, -35.0, -20.0, -15.0, -5.0),
            CaseCutout(CutoutRole.BUTTON, 38.0, -12.0, 40.0, 0.0),
            CaseCutout(CutoutRole.PORT, -5.0, 24.0, 5.0, 26.0),
        ))
        val scad = Scripts.phoneCaseOpenScad(block, sk)!!
        assertTrue("corner = 9.5;    // ESTIMATED from a photo" in scad)
        assertTrue("cut_margin = 1.0;  // ASSUMED" in scad)
        assertTrue("// CAMERA\n    translate([cx - -15 - cut_margin, cy - -5 - cut_margin, -1])" in scad, scad)
        // button at the picture's right (x = +39) is the low-X wall in the case; port at the picture's bottom (y = +25) is the low-Y wall
        assertTrue("// BUTTON\n    translate([-1, " in scad && "// PORT\n    translate([cx - 5 - cut_margin, -1, wall])" in scad, scad)
        assertTrue("NOT included" !in scad)
        assertEquals(Scripts.phoneCaseOpenScad(block), Scripts.phoneCaseOpenScad(block, null))
    }

    @Test fun badSketchesAreRefused() {
        for (sk in listOf(
            CaseSketch(60.0, emptyList()),
            CaseSketch(8.0, listOf(CaseCutout(CutoutRole.CAMERA, 100.0, 0.0, 110.0, 5.0))),
            CaseSketch(8.0, listOf(CaseCutout(CutoutRole.BUTTON, 1.0, 1.0, 1.1, 1.1))),
            CaseSketch(8.0, listOf(CaseCutout(CutoutRole.PORT, Double.NaN, 0.0, 1.0, 1.0))),
            CaseSketch(8.0, List(13) { CaseCutout(CutoutRole.CAMERA, 0.0, 0.0, 2.0, 2.0) }),
        )) assertFailsWith<ExportRefused> { Scripts.phoneCaseOpenScad(block, sk) }
    }

    @Test fun goldenOpenScadBlock() = assertEquals(Golden.openScadBlock, Scripts.openScad(block))
    @Test fun goldenCadQueryCylinder() = assertEquals(Golden.cadQueryCylinder, Scripts.cadQuery(cyl))

    @Test fun bodiesUseNamedParametersOnly() {
        val b = Scripts.openScad(block)
        assertTrue(b.contains("cube([L, W, H]);"))
        assertTrue(Scripts.build123d(cyl).contains("Cylinder(D / 2, L,"))
        assertTrue(Scripts.cadQuery(cyl).contains("circle(D / 2).extrude(L)"))
    }

    @Test fun freeCadMacroAssertsFullyConstrained() {
        val s = Scripts.freeCadMacro(plate)
        assertTrue(s.contains("assert sk.DoF == 0"))
        assertTrue(s.contains("assert not sk.ConflictingConstraints"))
        assertTrue(s.contains("assert not sk.RedundantConstraints"))
        assertTrue(s.contains("named(Sketcher.Constraint(\"DistanceX\", 0, 1, 0, 2, L), \"L\")"))
        assertTrue(Scripts.freeCadMacro(cyl).contains("named(Sketcher.Constraint(\"Diameter\", 0, D), \"D\")"))
        // constraint count sanity: plate sketch has 4 lines + 4 circles
        assertEquals(1, Regex("PAD_LENGTH = T").findAll(s).count())
    }

    @Test fun deterministic() {
        assertEquals(Scripts.openScad(plate), Scripts.openScad(modelOf(GoldenProjects.fourHolePlate())))
        assertEquals(Scripts.freeCadMacro(block), Scripts.freeCadMacro(modelOf(GoldenProjects.block())))
    }
}

class DrawingTest {
    private val plate = modelOf(GoldenProjects.fourHolePlate())

    private fun dxfPairs(s: String): List<Pair<Int, String>> {
        val lines = s.split("\n").dropLast(1)
        assertEquals(0, lines.size % 2)
        return lines.chunked(2).map { it[0].trim().toInt() to it[1] }
    }

    @Test fun dxfStructureAndEntities() {
        val d = Drawings.of(plate)
        val pairs = dxfPairs(Dxf.write(d))
        assertEquals(0 to "EOF", pairs.last())
        val sections = pairs.withIndex().filter { it.value == 0 to "SECTION" }.size
        val endsecs = pairs.count { it == 0 to "ENDSEC" }
        assertEquals(3, sections); assertEquals(3, endsecs)
        val entStart = pairs.indexOf(2 to "ENTITIES")
        val ents = pairs.drop(entStart).filter { it.first == 0 }.map { it.second }
        assertEquals(d.entities.filterIsInstance<DrawEntity.Line>().size, ents.count { it == "LINE" })
        assertEquals(4, ents.count { it == "CIRCLE" })
        assertEquals(d.entities.filterIsInstance<DrawEntity.Text>().size, ents.count { it == "TEXT" })
        assertTrue(pairs.any { it.first == 1 && it.second.contains("L 60.12 mm MEASURED s=0.0231 *") })
        assertTrue(pairs.any { it.first == 1 && it.second.contains("ex 10.985 mm INFERRED") })
        assertTrue(pairs.any { it.first == 1 && it.second.contains("WARNING: PLACEHOLDER uncertainty") })
        assertTrue(pairs.any { it.first == 8 && it.second == "MEASURED" } && pairs.any { it.first == 8 && it.second == "INFERRED" } && pairs.any { it.first == 8 && it.second == "ASSUMED" })
        assertTrue(Dxf.write(d).all { it.code < 128 }, "ASCII only")
        assertTrue(pairs.none { it.second == "DIMENSION" }, "dimensions are explicit geometry")
    }

    @Test fun dxfCircleRadiusAndCentre() {
        val pairs = dxfPairs(Dxf.write(Drawings.of(plate)))
        val i = pairs.indexOf(0 to "CIRCLE")
        val rec = pairs.drop(i + 1).takeWhile { it.first != 0 }.toMap()
        assertEquals("4.005", rec[40]); assertEquals("10.985", rec[10]); assertEquals("10.985", rec[20])
    }

    @Test fun svgIsWellFormedAndLabelled() {
        val s = Svg.write(Drawings.of(plate))
        assertTrue(s.startsWith("<?xml") && s.trimEnd().endsWith("</svg>"))
        // tag balance: every <g ...> closed, every element self-closed or closed
        assertEquals(Regex("<g ").findAll(s).count(), Regex("</g>").findAll(s).count())
        assertEquals(Regex("<text ").findAll(s).count(), Regex("</text>").findAll(s).count())
        assertEquals(4 + 0, Regex("<circle ").findAll(s).count())
        assertTrue(s.contains("id=\"MEASURED\"") && s.contains("id=\"INFERRED\"") && s.contains("id=\"ASSUMED\""))
        assertTrue(s.contains("L 60.12 mm MEASURED s=0.0231 *"))
        assertTrue(s.contains("WARNING: PLACEHOLDER uncertainty"))
        assertTrue(s.contains("viewBox=\"0 0 "))
        assertTrue(!s.contains("NaN") && !s.contains("Infinity"))
    }

    @Test fun cylinderAndBlockDrawingsHaveTheirDimensions() {
        val c = Svg.write(Drawings.of(modelOf(GoldenProjects.cylinder())))
        assertTrue(c.contains("D 30.01 mm MEASURED") && c.contains("L 100.03 mm MEASURED") && !c.contains("PLACEHOLDER"))
        val b = Svg.write(Drawings.of(modelOf(GoldenProjects.block())))
        assertTrue(b.contains("H 25.4 mm MEASURED") && b.contains("W 50.02 mm MEASURED"))
    }

    @Test fun drawingsAreDeterministic() {
        assertEquals(Svg.write(Drawings.of(plate)), Svg.write(Drawings.of(modelOf(GoldenProjects.fourHolePlate()))))
        assertEquals(Dxf.write(Drawings.of(plate)), Dxf.write(Drawings.of(modelOf(GoldenProjects.fourHolePlate()))))
    }

    @Test fun goldenSvgBlock() = assertEquals(Golden.svgBlock, Svg.write(Drawings.of(modelOf(GoldenProjects.block()))))
}

class MeshExportTest {
    private val projects = listOf(GoldenProjects.fourHolePlate(), GoldenProjects.block(), GoldenProjects.cylinder())

    @Test fun meshesAreWatertightWithAnalyticVolumeAndBounds() {
        for (p in projects) {
            val m = modelOf(p)
            val g = PartGeometry.from(m)
            val mesh = g.mesh()
            val r = mesh.validate()
            assertTrue(r.valid, "${m.templateId}: ${r.problems}")
            val exact = g.analyticVolume()
            assertTrue(abs(r.volume - exact) / exact < 1e-3, "${m.templateId}: mesh ${r.volume} vs analytic $exact")
            val (sx, sy, sz) = g.boundingSize()
            val size = mesh.bounds().size
            assertTrue(abs(size.x - sx) < 1e-9 && abs(size.y - sy) < 1e-9 && abs(size.z - sz) < 1e-9, "${m.templateId} bounds $size")
        }
    }

    /** Found by the export check (E6-6): at a fixed 0.005 mm chord error a 6 mm cylinder lost 0.21 % of its volume; the limit is 0.1 %. */
    @Test fun aThinCylinderKeepsItsVolume() {
        for (d in listOf(1.0, 3.0, 6.02, 13.0, 30.0, 150.0)) {
            val g = PartGeometry.Cylinder(d, 20.0)
            assertTrue(abs(g.mesh().signedVolume() / g.analyticVolume() - 1) < 5e-4, "D = $d")
        }
    }

    @Test fun aPlateWithItsOwnRowsUsesThemAndOneWithoutKeepsTheAssumedLayout() {
        val own = PartGeometry.Plate(60.0, 40.0, 4.0, 5.0, 10.0, 38.0, eyMm = 8.0, pyMm = 19.0)
        assertEquals(listOf(10.0 to 8.0, 48.0 to 8.0, 10.0 to 27.0, 48.0 to 27.0), own.holeCentres())
        val assumed = PartGeometry.Plate(60.0, 40.0, 4.0, 5.0, 10.0, 38.0)
        assertEquals(listOf(10.0 to 10.0, 48.0 to 10.0, 10.0 to 30.0, 48.0 to 30.0), assumed.holeCentres())
        assertFailsWith<IllegalArgumentException> { PartGeometry.Plate(60.0, 40.0, 4.0, 5.0, 10.0, 38.0, eyMm = 8.0, pyMm = 30.0) }
        assertFailsWith<IllegalArgumentException> { PartGeometry.Plate(60.0, 40.0, 4.0, 5.0, 10.0, 38.0, eyMm = 8.0, pyMm = 4.0) }
    }

    /** A stored bundle is never rewritten, so an export whose shape was corrected needs another id; the others keep theirs. */
    @Test fun onlyExportsWhoseShapeWasCorrectedGetANewId() {
        val cylinder = modelOf(GoldenProjects.cylinder()); val plate = modelOf(GoldenProjects.fourHolePlate())
        for (m in listOf(cylinder, plate)) { assertEquals(emptyList(), ExportSuite.shapeMarks(m, ExportOptions(), null)); assertEquals(idBeforeCase3mf(m), ExportSuite.exportId(m)) }
        val ir = GoldenProjects.fourHolePlate().state.modelIRs.single()
        val rows = ExportModel.from(ir.copy(parameters = ir.parameters + ir.parameters.first { it.name == "ex" }.copy(name = "ey")), null, GoldenProjects.fourHolePlate().state.measurements)
        assertEquals(listOf("plate-rows-from-readings"), ExportSuite.shapeMarks(rows, ExportOptions(), null))
        assertTrue(ExportSuite.exportId(rows) != idBeforeCase3mf(rows))
        assertEquals(listOf("case-edges-kept"), ExportSuite.shapeMarks(modelOf(GoldenProjects.block()), ExportOptions(), null))
        assertEquals(emptyList(), ExportSuite.shapeMarks(modelOf(GoldenProjects.block()), ExportOptions(meshes = false), null))
        assertEquals(listOf("case-edges-kept", "sketch-labelled"), ExportSuite.shapeMarks(modelOf(GoldenProjects.block()), ExportOptions(caseSketch = CaseSketch(3.0, emptyList())), null))
    }

    @Test fun plateAnalyticVolumeMatchesFixtureNumbers() {
        val g = PartGeometry.from(modelOf(GoldenProjects.fourHolePlate())) as PartGeometry.Plate
        assertEquals((60.12 * 40.05 - 4 * PI * 8.01 * 8.01 / 4) * 6.0, g.analyticVolume(), 1e-9)
        assertEquals(4, g.holeCentres().size)
    }

    @Test fun binaryStlLayout() {
        val m = modelOf(GoldenProjects.block())
        val mesh = PartGeometry.from(m).mesh()
        val b = ExportSuite.stl(m)
        assertEquals(84 + 50 * 12, b.size)
        assertTrue(!b.copyOfRange(0, 5).decodeToString().startsWith("solid"))
        val count = (b[80].toInt() and 0xff) or ((b[81].toInt() and 0xff) shl 8) or ((b[82].toInt() and 0xff) shl 16) or ((b[83].toInt() and 0xff) shl 24)
        assertEquals(mesh.triangleCount, count)
        assertTrue(b.copyOfRange(0, 80).decodeToString().contains("PLACEHOLDER-UNCERTAINTY"))
        // first triangle's first vertex, float32 little endian
        fun f(o: Int): Float = Float.fromBits((b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8) or ((b[o + 2].toInt() and 0xff) shl 16) or ((b[o + 3].toInt() and 0xff) shl 24))
        val v0 = mesh.vertex(mesh.triangle(0).first)
        assertEquals(v0.x.toFloat(), f(84 + 12)); assertEquals(v0.y.toFloat(), f(84 + 16)); assertEquals(v0.z.toFloat(), f(84 + 20))
        assertEquals(0, b[84 + 48].toInt()); assertEquals(0, b[84 + 49].toInt())
    }

    @Test fun binaryStlNormalsAndVerticesMatchTheMeshOnACurvedSurface() {
        val mesh = CaseMesh.build(60.0, 40.0, 6.0, stepMm = 1.0)
        val b = Stl.binary(mesh)
        fun f(o: Int): Float = Float.fromBits((b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8) or ((b[o + 2].toInt() and 0xff) shl 16) or ((b[o + 3].toInt() and 0xff) shl 24))
        assertEquals(84 + 50 * mesh.triangleCount, b.size)
        for (t in 0 until mesh.triangleCount step 37) {
            val n = mesh.normal(t); val o = 84 + 50 * t
            assertEquals(n.x.toFloat(), f(o)); assertEquals(n.y.toFloat(), f(o + 4)); assertEquals(n.z.toFloat(), f(o + 8))
            val (ia, ib, ic) = mesh.triangle(t)
            for ((k, i) in listOf(ia, ib, ic).withIndex()) { val v = mesh.vertex(i); assertEquals(v.x.toFloat(), f(o + 12 + 12 * k)); assertEquals(v.z.toFloat(), f(o + 20 + 12 * k)) }
        }
    }

    @Test fun asciiStlParsesBackToTheSameVolume() {
        val m = modelOf(GoldenProjects.cylinder())
        val s = ExportSuite.stlAscii(m)
        assertTrue(s.startsWith("solid ") && s.trimEnd().lines().last().startsWith("endsolid"))
        val verts = Regex("vertex (\\S+) (\\S+) (\\S+)").findAll(s).map { Triple(it.groupValues[1].toDouble(), it.groupValues[2].toDouble(), it.groupValues[3].toDouble()) }.toList()
        assertEquals(PartGeometry.from(m).mesh().triangleCount * 3, verts.size)
        var vol = 0.0
        for (i in verts.indices step 3) {
            val (a, b, c) = Triple(verts[i], verts[i + 1], verts[i + 2])
            vol += a.first * (b.second * c.third - b.third * c.second) - a.second * (b.first * c.third - b.third * c.first) + a.third * (b.first * c.second - b.second * c.first)
        }
        val exact = PartGeometry.from(m).analyticVolume()
        assertTrue(abs(vol / 6 - exact) / exact < 1e-3)
    }

    @Test fun crc32KnownVector() {
        assertEquals(0xCBF43926L, Crc32.of("123456789".encodeToByteArray()))
        assertEquals(0L, Crc32.of(ByteArray(0)))
    }

    private class ZipEntry(val name: String, val crc: Long, val data: ByteArray, val method: Int)

    private fun u16(b: ByteArray, o: Int) = (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8)
    private fun u32(b: ByteArray, o: Int) = u16(b, o).toLong() or (u16(b, o + 2).toLong() shl 16)

    /** Reads the zip through its central directory and cross-checks every local header. */
    private fun readZip(b: ByteArray): List<ZipEntry> {
        val eocd = b.size - 22
        assertEquals(0x06054b50L, u32(b, eocd))
        val n = u16(b, eocd + 10)
        assertEquals(n, u16(b, eocd + 8))
        var p = u32(b, eocd + 16).toInt()
        assertEquals(eocd, p + u32(b, eocd + 12).toInt())
        val out = ArrayList<ZipEntry>()
        repeat(n) {
            assertEquals(0x02014b50L, u32(b, p))
            val method = u16(b, p + 10)
            val crc = u32(b, p + 16); val size = u32(b, p + 24).toInt(); assertEquals(size.toLong(), u32(b, p + 20))
            val nameLen = u16(b, p + 28); val extra = u16(b, p + 30); val comment = u16(b, p + 32)
            val lho = u32(b, p + 42).toInt()
            val name = b.copyOfRange(p + 46, p + 46 + nameLen).decodeToString()
            assertEquals(0x04034b50L, u32(b, lho))
            val lnl = u16(b, lho + 26); val lex = u16(b, lho + 28)
            assertEquals(name, b.copyOfRange(lho + 30, lho + 30 + lnl).decodeToString())
            assertEquals(crc, u32(b, lho + 14)); assertEquals(size.toLong(), u32(b, lho + 22))
            val start = lho + 30 + lnl + lex
            out += ZipEntry(name, crc, b.copyOfRange(start, start + size), method)
            p += 46 + nameLen + extra + comment
        }
        return out
    }

    @Test fun threeMfPackageStructure() {
        val m = modelOf(GoldenProjects.fourHolePlate())
        val zip = ExportSuite.threeMf(m)
        assertEquals(0x04034b50L, u32(zip, 0))
        val entries = readZip(zip)
        assertEquals(listOf("[Content_Types].xml", "_rels/.rels", "3D/3dmodel.model"), entries.map { it.name })
        for (e in entries) { assertEquals(0, e.method, "stored"); assertEquals(Crc32.of(e.data), e.crc, "CRC of ${e.name}") }
        val ct = entries[0].data.decodeToString()
        assertTrue(ct.contains("application/vnd.ms-package.3dmanufacturing-3dmodel+xml") && ct.contains("application/vnd.openxmlformats-package.relationships+xml"))
        assertTrue(entries[1].data.decodeToString().contains("Target=\"/3D/3dmodel.model\""))
        val model = entries[2].data.decodeToString()
        assertTrue(model.contains("unit=\"millimeter\""))
        assertTrue(model.contains("PLACEHOLDER uncertainty"))
        val mesh = PartGeometry.from(m).mesh()
        assertEquals(mesh.vertexCount, Regex("<vertex ").findAll(model).count())
        assertEquals(mesh.triangleCount, Regex("<triangle ").findAll(model).count())
        assertTrue(Regex("<triangle v1=\"(\\d+)\" v2=\"(\\d+)\" v3=\"(\\d+)\"/>").findAll(model).all { r -> r.groupValues.drop(1).all { it.toInt() < mesh.vertexCount } })
        // re-derive volume from the XML
        val vs = Regex("<vertex x=\"(\\S+)\" y=\"(\\S+)\" z=\"(\\S+)\"/>").findAll(model).map { Triple(it.groupValues[1].toDouble(), it.groupValues[2].toDouble(), it.groupValues[3].toDouble()) }.toList()
        var vol = 0.0
        for (r in Regex("<triangle v1=\"(\\d+)\" v2=\"(\\d+)\" v3=\"(\\d+)\"/>").findAll(model)) {
            val (a, b, c) = r.groupValues.drop(1).map { vs[it.toInt()] }
            vol += a.first * (b.second * c.third - b.third * c.second) - a.second * (b.first * c.third - b.third * c.first) + a.third * (b.first * c.second - b.second * c.first)
        }
        assertTrue(abs(vol / 6 - PartGeometry.from(m).analyticVolume()) / PartGeometry.from(m).analyticVolume() < 1e-3)
    }

    @Test fun zipRejectsDuplicateNames() {
        assertFailsWith<IllegalArgumentException> { StoredZip.write(listOf("a" to ByteArray(1), "a" to ByteArray(2))) }
    }

    @Test fun meshOutputsAreDeterministic() {
        val m = modelOf(GoldenProjects.fourHolePlate())
        assertContentEquals(ExportSuite.threeMf(m), ExportSuite.threeMf(modelOf(GoldenProjects.fourHolePlate())))
        assertContentEquals(ExportSuite.stl(m), ExportSuite.stl(modelOf(GoldenProjects.fourHolePlate())))
    }
}

class DataExportTest {
    private val p = GoldenProjects.fourHolePlate()

    @Test fun jsonCarriesProvenanceAndRawBytes() {
        val s = MeasurementExport.json(p.state.measurements, p.state.rawFrames)
        assertTrue(s.contains("\"placeholderUncertainty\": true"))
        assertTrue(s.contains("WARNING: PLACEHOLDER uncertainty"))
        assertTrue(s.contains("\"valueMm\": 61.90"), "exact decimal preserved with trailing zero")
        assertTrue(s.contains("\"basis\": \"PLACEHOLDER\""))
        assertTrue(s.contains("\"confirmation\": \"REJECTED\""), "rejected retake stays visible")
        val frame = p.state.rawFrames.first()
        assertTrue(s.contains(frame.bytesHex))
        assertTrue(s.contains("\"rawResolved\": true") && !s.contains("\"rawResolved\": false"))
        assertEquals(p.state.measurements.size, Regex("\"id\": \"m-").findAll(s).count())
    }

    @Test fun csvHasOneRowPerMeasurementAndRawHex() {
        val s = MeasurementExport.csv(p.state.measurements, p.state.rawFrames)
        val lines = s.trimEnd().split("\n")
        val data = lines.filter { !it.startsWith("#") }
        assertEquals(1 + p.state.measurements.size, data.size)
        assertTrue(lines[0].startsWith("# Metrologie") && lines.any { it.startsWith("# ") && it.contains("PLACEHOLDER") })
        assertTrue(data[0].startsWith("id,revision"))
        val row = data.first { it.startsWith("m-L,") }
        assertTrue(row.contains(",60.12,"))
        val cols = row.split(",")
        assertEquals(data[0].split(",").size, cols.size)
    }

    @Test fun csvAndJsonNameTheFeatureEachReadingWasTakenFor() {
        val ms = p.state.measurements
        val l = ms.first { it.id.v == "m-L" }
        val targets = mapOf(l.id to ReadingTarget("f-width", "Width", "pi-1234abcd"))
        val csv = MeasurementExport.csv(ms, p.state.rawFrames, targets = targets)
        val data = csv.trimEnd().split("\n").filter { !it.startsWith("#") }
        val header = data[0].split(",")
        assertEquals(listOf("feature_id", "feature", "plan_item_id", "current", "superseded_by", "synthetic", "assumptions"), header.takeLast(7), "columns are only ever appended")
        assertEquals("LENGTH", data.first { it.startsWith("m-L,") }.split(",")[header.indexOf("quantity")], "quantity stays LENGTH/ANGLE")
        assertTrue(data.first { it.startsWith("m-L,") }.endsWith(",f-width,Width,pi-1234abcd,true,,true,"))
        assertTrue(data.drop(1).filter { !it.startsWith("m-L,") }.all { l -> l.split(",").subList(header.indexOf("feature_id"), header.indexOf("current")).all { it.isEmpty() } }, "unassociated rows have blank feature columns")
        val json = MeasurementExport.json(ms, p.state.rawFrames, targets = targets)
        assertTrue(json.contains("\"formatVersion\": 3") && json.contains("\"feature\": \"Width\""))
    }

    @Test fun csvNeutralisesFormulaCellsButNotReadings() {
        fun quoted(n: String) = if (n.any { it == ',' || it == '"' }) "\"" + n.replace("\"", "\"\"") + "\"" else n
        for (n in listOf("-12.50", "+3", "0.01", "-1e-3", "60.12", "-12,50", "+.5", "-.5", "-12.50 mm", "+12,5mm", "-0.5 in", "-1,234.5", "-12.5 deg", "-12.5\"", "-12.5''"))
            assertEquals(quoted(n), MeasurementExport.csvField(n), n)
        for (f in listOf("=1+1", "+cmd", "-cmd", "@SUM(A1)", "\t=1", "\r=1", "\n=1", "\uFF1D1+1", "-1+2", "+1;cmd", "-12.50 mm+A1", "+.", "-", "-12 \"x\""))
            assertTrue(MeasurementExport.csvField(f).removePrefix("\"").startsWith("'"), f)
        assertEquals("\"'=a,b\"", MeasurementExport.csvField("=a,b"))

        val m = p.state.measurements.first()
        val hostile = m.copy(notes = "=HYPERLINK(\"x\")", instrument = m.instrument!!.copy(make = "@SUM(A1)"))
        val target = mapOf(m.id to ReadingTarget("-f()", "+cmd", null))
        val s = MeasurementExport.csv(listOf(hostile), p.state.rawFrames, targets = target)
        for (cell in listOf("\"'=HYPERLINK(\"\"x\"\")\"", ",'@SUM(A1)", ",'-f()", ",'+cmd")) assertTrue(cell in s, "$cell in $s")
        assertTrue("=HYPERLINK(\\\"x\\\")" in MeasurementExport.json(listOf(hostile)), "the JSON keeps the text as it was")
    }

    @Test fun unresolvedRawIsFlaggedNotDropped() {
        val s = MeasurementExport.json(p.state.measurements, emptyList())
        assertTrue(s.contains("\"rawResolved\": false"))
    }

    @Test fun exportBundleHeaderHasHashesAndPlaceholderStatement() {
        val m = modelOf(p)
        val ctx = ExportContext("FULL", "ab".repeat(32), "0.0.0-test", "planner-x", emptyList(), "2026-12-06T14:00:00Z")
        val bundle = ExportSuite.generate(m, ctx, p.state.measurements, p.state.rawFrames, ExportOptions(freeCadMacro = true))
        val names = bundle.files.map { it.path }
        for (n in listOf("rect_plate_4_holes".let { m.stem + ".scad" }, m.stem + "_cadquery.py", m.stem + "_build123d.py", m.stem + ".svg", m.stem + ".dxf", m.stem + ".stl", m.stem + ".3mf", m.stem + ".FCMacro", "readings.json", "readings.csv", "export.json"))
            assertTrue(n in names, "missing $n in $names")
        val h = bundle.file("export.json").bytes.decodeToString()
        assertTrue(h.contains("\"placeholderUncertainty\": true"))
        assertTrue(h.contains("\"manifestSha256\": \"" + "ab".repeat(32) + "\""))
        for (f in bundle.files.filter { it.path != "export.json" }) {
            assertTrue(h.contains("\"sha256\": \"${f.sha256}\""), "hash of ${f.path}")
            assertTrue(h.contains("\"size\": ${f.bytes.size},"))
        }
        assertTrue(h.contains("\"level\": \"MESH\"") && h.contains("\"level\": \"PARAMETRIC_SCRIPT\"") && h.contains("\"level\": \"DIMENSIONED_SKETCH\""))
        assertTrue(h.contains("\"placeholderParameters\": [") && h.contains("\"L\""))
        assertTrue(h.contains("\"statement\": \"model status: determined, unverified"))
    }

    @Test fun wholeBundleIsDeterministic() {
        val ctx = ExportContext("SHARE", null, "0.0.0-test", createdWall = "2026-12-06T14:00:00Z")
        fun run() = ExportSuite.generate(modelOf(GoldenProjects.block()), ctx, GoldenProjects.block().state.measurements, GoldenProjects.block().state.rawFrames)
        val a = run(); val b = run()
        assertEquals(a.exportId, b.exportId)
        assertEquals(a.files.map { it.path }, b.files.map { it.path })
        for (i in a.files.indices) assertContentEquals(a.files[i].bytes, b.files[i].bytes, a.files[i].path)
    }

    @Test fun nonPlaceholderBundleHasNoWarningAnywhere() {
        val c = GoldenProjects.cylinder()
        val m = modelOf(c)
        val ctx = ExportContext("FULL", null, "0.0.0-test", createdWall = "2026-12-06T14:00:00Z")
        val b = ExportSuite.generate(m, ctx, emptyList(), emptyList(), ExportOptions(readings = false))
        for (f in b.files.filter { it.level != ExportLevel.MESH }) assertTrue(!f.bytes.decodeToString().contains("WARNING: PLACEHOLDER"), f.path)
        assertTrue(b.file("export.json").bytes.decodeToString().contains("\"placeholderUncertainty\": false"))
    }
}

class ScriptInjectionTest {
    private fun model(change: (io.github.bearyjd.metrologie.core.model.ModelIR) -> io.github.bearyjd.metrologie.core.model.ModelIR): ExportModel {
        val p = GoldenProjects.fourHolePlate()
        return ExportModel.from(change(p.state.modelIRs.single()), p.state.templateInstances.firstOrNull(), p.state.measurements)
    }
    private fun renamed(to: String) = model { ir -> ir.copy(parameters = ir.parameters.map { if (it.name == "T") it.copy(name = to) else it }) }

    @Test fun aParameterNameThatIsNotAnIdentifierIsRefusedAndNotRepeated() {
        for (bad in listOf("x=1\nimport os", "a b", "__import__('os')", "1x", "", "\u00e9")) {
            val e = assertFailsWith<ExportRefused>(bad) { renamed(bad) }
            if (bad.isNotEmpty()) assertTrue(e.reasons.none { bad in it }, bad)
        }
    }

    @Test fun aRepeatedParameterNameIsRefused() { assertFailsWith<ExportRefused> { renamed("L") } }

    @Test fun aModelIdThatPythonWouldReadAsAnEncodingIsRefused() {
        for (bad in listOf("x coding=raw_unicode_escape", "coding:utf-7", "a\nb", "")) assertFailsWith<ExportRefused>(bad) { model { it.copy(id = bad) } }
    }

    @Test fun storedTextStaysOnItsCommentLine() {
        val m = model { it.copy(estimatorVersion = "v\nimport os\r\u0085\u2028\u0000x") }
        for (s in listOf(Scripts.openScad(m), Scripts.cadQuery(m), Scripts.build123d(m), Scripts.freeCadMacro(m))) {
            assertTrue(s.lines().none { it.startsWith("import os") })
            assertTrue(s.none { it != '\n' && (it.isISOControl() || it == '\u2028') })
        }
    }
}
