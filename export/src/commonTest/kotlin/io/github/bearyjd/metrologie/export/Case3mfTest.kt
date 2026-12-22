package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.geometry.Mesh
import io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Step G1 (owner decision 2026-12-20): a 3MF of the case is written next to its STL, from the same mesh. These tests read the
 * written bytes back with a reader of their own. They do NOT show that a slicer opens the file: no slicer has been tried
 * (OQ-9, U9, Exp 12). All inputs are test inputs; nothing has been printed and no fit is claimed.
 */
class Case3mfTest {
    private val model: ExportModel = modelOf(GoldenProjects.block())
    private val block: PartGeometry.Block = PartGeometry.from(model) as PartGeometry.Block
    private val stem: String = model.stem
    private val ctx = ExportContext("p", null, "0", createdWall = "2026-12-20T00:00:00Z")
    private fun reading(id: String, mm: Double): CaseReading = CaseReading(id, mm, Confirmation.CONFIRMED_BY_USER, ValueSource.INSTRUMENT)
    // An L: 60 x 40 with a 30 x 20 bite out of one corner (the outline of OutlineCaseTest).
    private val ell: CaseOutline = doubleArrayOf(-30.0, -20.0, 30.0, -20.0, 30.0, 0.0, 0.0, 0.0, 0.0, 20.0, -30.0, 20.0).let { xy ->
        CaseOutline((0 until xy.size / 2).map { OutlinePointMm(xy[2 * it], xy[2 * it + 1]) }, reading("m-h", 8.0), listOf(reading("m-len", 60.0)), "test outline")
    }
    // A plug box that misses the edge by a few millimetres (the near miss of step F7), beside one camera cut-out.
    private val nearMiss: CaseSketch = CaseSketch(9.0, listOf(CaseCutout(CutoutRole.CAMERA, -10.0, -8.0, -4.0, -2.0)), listOf(CaseBumpout(BumpoutKind.EDGE, -5.0, block.w / 2 + 5.232393, 5.0, block.w / 2 + 20, 4.5)))

    private class Entry(val name: String, val method: Int, val crc: Long, val data: ByteArray)
    private fun u16(b: ByteArray, o: Int) = (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8)
    private fun u32(b: ByteArray, o: Int) = u16(b, o).toLong() or (u16(b, o + 2).toLong() shl 16)

    /** The entries of a zip, read through its central directory. */
    private fun unzip(b: ByteArray): List<Entry> {
        val eocd = b.size - 22
        assertEquals(0x06054b50L, u32(b, eocd), "end of central directory")
        var p = u32(b, eocd + 16).toInt()
        return (0 until u16(b, eocd + 10)).map {
            assertEquals(0x02014b50L, u32(b, p))
            val size = u32(b, p + 24).toInt(); val nameLen = u16(b, p + 28); val lho = u32(b, p + 42).toInt()
            assertEquals(size.toLong(), u32(b, p + 20), "stored: both sizes are the same")
            val start = lho + 30 + u16(b, lho + 26) + u16(b, lho + 28)
            Entry(b.copyOfRange(p + 46, p + 46 + nameLen).decodeToString(), u16(b, p + 10), u32(b, p + 16), b.copyOfRange(start, start + size))
                .also { p += 46 + nameLen + u16(b, p + 30) + u16(b, p + 32) }
        }
    }

    /** The three parts a 3MF package needs, in the writer's order, stored and with the right CRC; returns the text of the model part. */
    private fun modelPart(threeMf: ByteArray): String {
        val entries = unzip(threeMf)
        assertEquals(listOf("[Content_Types].xml", "_rels/.rels", "3D/3dmodel.model"), entries.map { it.name })
        for (e in entries) { assertEquals(0, e.method, "${e.name} is stored, not compressed"); assertEquals(Crc32.of(e.data), e.crc, "CRC of ${e.name}") }
        assertTrue("application/vnd.ms-package.3dmanufacturing-3dmodel+xml" in entries[0].data.decodeToString())
        assertTrue("Target=\"/3D/3dmodel.model\"" in entries[1].data.decodeToString())
        return entries[2].data.decodeToString()
    }

    private fun attrs(line: String): List<String> = line.split('"').filterIndexed { i, _ -> i % 2 == 1 }

    /** Reads the mesh of a model part back: one `<vertex>` or `<triangle>` element per line, as the writer lays them out. */
    private fun parseModel(xml: String): Mesh {
        val vs = ArrayList<Double>(); val ts = ArrayList<Int>()
        for (line in xml.lineSequence()) {
            val l = line.trim()
            if (l.startsWith("<vertex ")) attrs(l).also { assertEquals(3, it.size, l) }.forEach { vs += it.toDouble() }
            else if (l.startsWith("<triangle ")) attrs(l).also { assertEquals(3, it.size, l) }.forEach { ts += it.toInt() }
        }
        return Mesh(vs.toDoubleArray(), ts.toIntArray())
    }

    private fun metadata(xml: String, name: String): String =
        assertNotNull(Regex("<metadata name=\"$name\">([^<]*)</metadata>").find(xml), "no metadata $name").groupValues[1]

    /**
     * Same triangles in the same order as the STL, corner for corner. The STL holds float32 and the 3MF six decimals, so the two
     * differ by rounding only: half a unit of the sixth decimal plus half a float32 step (below 2e-5 mm for coordinates under 256 mm).
     */
    private fun assertSameMesh(stl: ByteArray, xml: String) {
        val m = parseModel(xml)
        assertEquals(u32(stl, 80).toInt(), m.triangleCount, "triangle count")
        assertTrue(m.triangleCount > 1000)
        fun f32(o: Int) = Float.fromBits(u32(stl, o).toInt()).toDouble()
        var worst = 0.0
        for (t in 0 until m.triangleCount) for (k in 0 until 3) for (a in 0 until 3)
            worst = maxOf(worst, abs(f32(84 + 50 * t + 12 + 12 * k + 4 * a) - m.vertices[3 * m.triangles[3 * t + k] + a]))
        assertTrue(worst < 2e-5, "a corner differs by $worst mm")
        assertTrue(m.validate().valid, m.validate().problems.joinToString())
    }

    @Test fun thePhoneCase3mfSitsNextToTheStlHoldsTheSameMeshAndSaysWhatItRestsOn() {
        val seen = ArrayList<Float>()
        val b = ExportSuite.generate(model, ctx, onProgress = { seen += it })
        val stl = b.file("${stem}_phone_case.stl"); val f = b.file("${stem}_phone_case.3mf")
        assertEquals(ExportLevel.MESH, f.level); assertEquals("model/3mf", f.mediaType)
        // the 3MF of the plain part is still there, and it comes after the two case files
        assertEquals(listOf("$stem.stl", "${stem}_phone_case.stl", "${stem}_phone_case.3mf", "$stem.3mf"), b.files.filter { it.level == ExportLevel.MESH }.map { it.path })
        // the slow step ran once: the builder sends 1 exactly once per mesh, and progress never went back
        assertEquals(1, seen.count { it >= 1f }, "the case mesh was built more than once")
        assertTrue(seen.zipWithNext().all { (x, y) -> y >= x }, "progress went back: a second build")
        val xml = modelPart(f.bytes)
        assertTrue(xml.startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<model unit=\"millimeter\" "), xml.take(200))
        assertSameMesh(stl.bytes, xml)
        assertEquals("${model.modelId} phone case", metadata(xml, "Title")); assertEquals("Metrologie", metadata(xml, "Application"))
        val d = metadata(xml, "Description")
        // the sentence of the STL header comes first, word for word
        assertTrue(d.startsWith(caseStlHeaderText(false) + " | "), d)
        assertTrue(stl.bytes.copyOfRange(0, 80).decodeToString().trimEnd() == "bin " + caseStlHeaderText(false))
        for (s in listOf("Units: millimetres", "WARNING: PLACEHOLDER uncertainty", "Fit constants (gap, wall, lip, cut-out margin) are ASSUMED", "Not print-verified: nothing has been printed", "has not been opened in a slicer (import UNVERIFIED)", "Metrologie case generator (CaseMesh)"))
            assertTrue(s in d, "missing \"$s\" in: $d")
        for (s in listOf("BUMP-OUT", "PARTLY SIMPLIFIED", "NOTE:", "tapped", "sketched")) assertFalse(s in d, "\"$s\" does not belong to a plain case: $d")
        // the header lists the new file with its hash
        val header = b.file("export.json").bytes.decodeToString()
        assertTrue("\"path\": \"${stem}_phone_case.3mf\"" in header && "\"sha256\": \"${f.sha256}\"" in header && "\"mediaType\": \"model/3mf\"" in header)
    }

    @Test fun theCaseStlIsByteForByteTheFileFromBeforeThe3mfExisted() {
        // SHA-256 of the case STL in the bundle, taken on main at 31f9313 (before this change) with these inputs. Since E6-6 the mesh keeps
        // its sharp edges, which changed the case STL and nothing else: the pinned bytes are the ones of the mesh without them.
        val plain = ExportSuite.generate(model, ctx)
        assertEquals("c70911fa432a85e4d81d2a6e70cb26b097e2c5325540842f812470ec472c741a", sha(caseStlBeforeE66(block)))
        assertTrue(plain.file("${stem}_phone_case.stl").sha256 != sha(caseStlBeforeE66(block)))
        assertEquals("70d5075cda126b311f1548fb65f78bf9fb79af189719cc35f44c9ccdc494373e", sha(caseStlBeforeE66(block, nearMiss)))
        assertEquals("6479ccb11a03779143789bc0ecba44208ca917fd7f051d0cbe559b66f9b0454a", sha(Stl.binary(CaseMesh.buildOutline(ell, keepEdges = false), caseStlHeaderText(false, outline = true))))
        // The whole old bundle is still in the new one. export.json lists the hash of every file, and OutlineCaseTest pins the header of
        // main at 023f01e for this input: with the one new entry taken out, today's header has that hash, so every other file is unchanged.
        val old = ExportSuite.generate(model, ExportContext("p", null, "0", createdWall = "2026-12-18T00:00:00Z"))
        val header = old.file("export.json").bytes.decodeToString()
        val entry = Regex("""    \{\n      "path": "[^"]*_phone_case\.3mf",\n(      "[^\n]*\n)*?    },\n""")
        assertEquals(1, entry.findAll(header).count(), header)
        // The id is the one thing besides the new entry that differs (next test); with the old id put back the header has its old hash.
        assertEquals("ex-327581625ab2", idBeforeCase3mf(model))
        assertEquals("57cef17d7e3cddb78c28953b3f7c32b69cd462ea88ca490ace285b385e65c539", sha(withCaseStlBeforeE66(entry.replace(header, ""), old, caseStlBeforeE66(block)).replace(old.exportId, "ex-327581625ab2").encodeToByteArray()))
    }

    /**
     * Found in review of G1: the session stores a bundle in `exports/<id>/` and never rewrites a stored file. With an unchanged id, a
     * project exported before G1 and exported again would have kept its old export.json, which does not list the 3MF written next to
     * it. So a bundle that holds a case 3MF has another id than the same export had before, and every other bundle keeps its id.
     */
    @Test fun aBundleWithACase3mfHasANewIdAndABundleWithoutOneKeepsItsId() {
        val sketch = ExportOptions(caseSketch = nearMiss)
        val noMesh = ExportOptions(meshes = false)
        val cylinder = modelOf(GoldenProjects.cylinder())
        class Case(val name: String, val m: ExportModel, val o: ExportOptions, val outline: CaseOutline?, val only: Boolean)
        val cases = listOf(
            Case("phone case", model, ExportOptions(), null, false), Case("phone case with a bump-out", model, sketch, null, false),
            Case("outline case beside the part", model, ExportOptions(), ell, false), Case("outline case only", model, ExportOptions(), ell, true),
            Case("no meshes", model, noMesh, null, false), Case("outline, no meshes", model, noMesh, ell, true),
            Case("a part that gets no case", cylinder, ExportOptions(), null, false),
        )
        for (c in cases) {
            val b = ExportSuite.generate(c.m, ctx, options = c.o, caseOutline = c.outline, outlineOnly = c.only)
            val has3mf = b.files.any { it.path.endsWith("_case.3mf") }
            val before = idBeforeCase3mf(c.m, c.o, c.outline, c.only)
            assertEquals(b.exportId, ExportSuite.exportId(c.m, c.o, c.outline, c.only), c.name)
            if (has3mf) assertTrue(b.exportId != before, "${c.name}: one file more than before G1, so not the id from before G1")
            else assertEquals(before, b.exportId, "${c.name}: the same files as before G1, so the same id")
        }
        assertEquals(listOf(true, true, true, true, false, false, false), cases.map { ExportSuite.hasCaseMesh(it.m, it.o, it.outline) })
    }

    private fun sha(b: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    @Test fun aBumpOutTheNearMissNoticeAndTheCallersNotesAreInTheMetadata() {
        val adjusted = "The tapped outline was adjusted to the caliper readings: side B by 1.2 mm."
        val b = ExportSuite.generate(model, ctx, options = ExportOptions(caseSketch = nearMiss), caseNotes = listOf(adjusted))
        val notice = b.warnings.single()
        val xml = modelPart(b.file("${stem}_phone_case.3mf").bytes)
        assertSameMesh(b.file("${stem}_phone_case.stl").bytes, xml)
        val d = metadata(xml, "Description")
        assertTrue(d.startsWith(caseStlHeaderText(false, bumpout = true) + " | "), d)
        assertTrue("BUMP-OUT ESTIMATED: its footprint was marked on a photo and its protrusion is a number the user typed; the room around the plug (margin) is ASSUMED." in d, d)
        assertTrue("Corner radius and cut-outs were sketched on a photo: ESTIMATED, not measured." in d, d)
        // the same two sentences the case script and export.json carry, from the one list
        assertTrue("NOTE: $adjusted | NOTE: $notice" in d.replace("&apos;", "'").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&"), d)
        val scad = b.file("${stem}_phone_case.scad").bytes.decodeToString()
        assertTrue("// NOTE: $adjusted\n// NOTE: $notice\n" in scad, scad.take(1500))
        // without them the metadata has no note
        assertFalse("NOTE:" in metadata(modelPart(ExportSuite.generate(model, ctx, options = ExportOptions(caseSketch = CaseSketch(9.0, emptyList()))).file("${stem}_phone_case.3mf").bytes), "Description"))
    }

    @Test fun aRunCutShortByTheTimeBudgetIsNamedFirstAndInFull() {
        for (outline in listOf(false, true)) for (bump in listOf(false, true)) {
            val d = case3mfMetadata(model, budgetHit = true, bumpout = bump, outline = outline, sketched = bump, notes = emptyList()).first { it.first == "Description" }.second
            assertTrue(d.startsWith(caseStlHeaderText(true, bump, outline)) && d.startsWith("PARTLY SIMPLIFIED"), d)
            assertTrue("PARTLY SIMPLIFIED: the time budget was hit, so this mesh has the same shape as a full run but more triangles." in d, d)
            assertEquals(bump, "BUMP-OUT ESTIMATED: " in d); assertEquals(outline, "tapped on a photo: ESTIMATED with PLACEHOLDER uncertainty" in d)
            assertFalse('\n' in d)
        }
        assertFalse("PARTLY" in case3mfMetadata(model, false, false, false, false, emptyList())[1].second)
        assertEquals(listOf("Title", "Description", "Application"), case3mfMetadata(model, true, true, true, false, listOf("x")).map { it.first }, "only the well-known names")
    }

    @Test fun theOutlineCaseGetsA3mfTooWithTheOutlineNamedAsAnEstimate() {
        val b = ExportSuite.generate(model, ctx, caseOutline = ell, outlineOnly = true, caseNotes = listOf("adjusted by 0.8 mm"))
        assertEquals(setOf("${stem}_outline_case.scad", "${stem}_outline_case.stl", "${stem}_outline_case.3mf", "export.json"), b.files.map { it.path }.toSet())
        val f = b.file("${stem}_outline_case.3mf")
        assertEquals(ExportLevel.MESH, f.level); assertEquals("model/3mf", f.mediaType)
        val xml = modelPart(f.bytes)
        assertTrue("<model unit=\"millimeter\" " in xml)
        assertSameMesh(b.file("${stem}_outline_case.stl").bytes, xml)
        assertEquals("${model.modelId} case around a tapped outline", metadata(xml, "Title"))
        val d = metadata(xml, "Description")
        assertTrue(d.startsWith(caseStlHeaderText(false, false, outline = true) + " | "), d)
        for (s in listOf("tapped on a photo: ESTIMATED with PLACEHOLDER uncertainty, never measured", "Only the caliper readings are measurements", "are ASSUMED", "NOTE: adjusted by 0.8 mm", "Not print-verified", "has not been opened in a slicer"))
            assertTrue(s in d, "missing \"$s\" in: $d")
        // with the template's files beside it, the plain part keeps its own 3MF and the case has one of its own
        val both = ExportSuite.generate(model, ctx, caseOutline = ell).files.map { it.path }
        assertTrue("$stem.3mf" in both && "${stem}_outline_case.3mf" in both && both.none { "_phone_case." in it }, both.toString())
    }

    @Test fun withMeshesOffNeitherCaseFileIsWritten() {
        val box = ExportSuite.generate(model, ctx, options = ExportOptions(meshes = false)).files.map { it.path }
        val outline = ExportSuite.generate(model, ctx, options = ExportOptions(meshes = false), caseOutline = ell).files.map { it.path }
        for (names in listOf(box, outline)) assertTrue(names.none { it.endsWith(".stl") || it.endsWith(".3mf") }, names.toString())
        assertTrue("${stem}_phone_case.scad" in box && "${stem}_outline_case.scad" in outline)
    }

    @Test fun aMeshThatIsNotAClosedSurfaceWritesNeitherFileAndARefusedExportWritesNothing() {
        // One face of a tetrahedron left out: an open surface.
        val v = doubleArrayOf(0.0, 0.0, 0.0, 10.0, 0.0, 0.0, 0.0, 10.0, 0.0, 0.0, 0.0, 10.0)
        val closed = Mesh(v, intArrayOf(0, 2, 1, 0, 1, 3, 1, 2, 3, 2, 0, 3)); val open = Mesh(v, intArrayOf(0, 2, 1, 0, 1, 3, 1, 2, 3))
        assertTrue(closed.validate().valid, closed.validate().problems.joinToString()); assertFalse(open.validate().valid)
        val meta = listOf("Title" to "t")
        val e = assertFailsWith<ExportRefused> { caseMeshFiles("s", "outline_case", open, "h", meta, mustBeClosed = true) }
        assertTrue(e.reasons.single().contains("did not come out as one closed surface") && e.reasons.single().contains("so no file was written"), e.reasons.toString())
        val files = caseMeshFiles("s", "outline_case", closed, "h", meta, mustBeClosed = true)
        assertEquals(listOf("s_outline_case.stl" to "model/stl", "s_outline_case.3mf" to "model/3mf"), files.map { it.path to it.mediaType })
        assertEquals(4, parseModel(modelPart(files[1].bytes)).triangleCount)
        // The phone case was never gated on this check (its builder has not been seen to give an open surface); that is kept as it was.
        assertEquals(2, caseMeshFiles("s", "phone_case", open, "h", meta, mustBeClosed = false).size)
        // A refused export has no bundle at all, so no STL and no 3MF.
        assertFailsWith<ExportRefused> { ExportSuite.generate(model, ctx, caseOutline = ell.copy(height = null)) }
        assertFailsWith<ExportRefused> { ExportSuite.generate(model, ctx, options = ExportOptions(policy = PlaceholderPolicy.REFUSE), caseOutline = ell) }
        val onPhone = CaseSketch(9.0, emptyList(), listOf(CaseBumpout(BumpoutKind.EDGE, -5.0, -5.0, 5.0, 5.0, 4.5)))
        assertFailsWith<ExportRefused> { ExportSuite.generate(model, ctx, options = ExportOptions(caseSketch = onPhone)) }
    }

    @Test fun theByteWriterGivesTheSameModelPartAsTheTextWriter() {
        val meta = listOf("Title" to "a <b> & \"c\" 'd' é中", "Description" to "two\nlines")
        val mesh = CaseMesh.build(60.0, 40.0, 8.0, stepMm = 0.6)
        assertContentEquals(ThreeMf.modelXml(mesh, meta).encodeToByteArray(), ThreeMf.modelBytes(mesh, meta))
        // numbers: the same text as Fmt.num for every kind of value the format has
        val rnd = kotlin.random.Random(20261220)
        val values = listOf(0.0, -0.0, 1.0, -1.0, 0.5, 60.12, 10.985, -3.5, 1e-7, -1e-7, 4.9e-7, 5.1e-7, -5.1e-7, 0.000001, 0.0000015, 0.1 + 0.2, 999999.9999995, 123456789.000001, -0.000123, 100.0, 1e11) +
            List(20000) { (rnd.nextDouble() - 0.5) * 400 } + List(2000) { (rnd.nextDouble() - 0.5) * 1e-4 } + List(2000) { rnd.nextInt(-300, 300) / 8.0 }
        for (x in values) assertEquals(Fmt.num(x), ByteSink(1).also { it.num6(x) }.toByteArray().decodeToString(), "value $x")
        for (n in listOf(0L, 7L, 10L, 99L, 100L, 1234567L, Int.MAX_VALUE.toLong(), Long.MAX_VALUE)) assertEquals(n.toString(), ByteSink(1).also { it.digits(n) }.toByteArray().decodeToString())
        assertFailsWith<IllegalArgumentException> { ByteSink().num6(Double.NaN) }
        for (x in values) assertEquals(Fmt.num(x).length, TextLength.num6(x), "length of $x")
        for (n in listOf(0L, 7L, 9L, 10L, 99L, 100L, 99999L, 100000L, 1234567L, Int.MAX_VALUE.toLong(), Long.MAX_VALUE)) assertEquals(n.toString().length, TextLength.digits(n), "digits of $n")
        // a sink that is exactly full hands out its array; writing on does not change what was handed out
        val sink = ByteSink(3).also { it.ascii("abc") }; val first = sink.toByteArray(); sink.ascii("d")
        assertEquals("abc", first.decodeToString()); assertEquals("abcd", sink.toByteArray().decodeToString())
    }

    /**
     * Found in the second review of G1: the model part was made as an array of its own and then copied into the zip, so about twice
     * the size of the 3MF was held while the zip was written (beside the STL and the mesh). The part is now written straight into
     * the zip and its CRC is set afterwards. This shows the file is byte for byte the one the copying writer gave, and that a part
     * which writes another number of bytes than it announced is refused; it does not show what the phone's memory holds.
     */
    @Test fun thePackageWrittenInPlaceIsByteForByteThePackageOfThreeCopiedParts() {
        val meta = listOf("Title" to "a <b> & \"c\" 'd' é中", "Description" to "two\nlines", "Application" to "Metrologie")
        val empty = Mesh(DoubleArray(0), IntArray(0))
        for (mesh in listOf(CaseMesh.build(60.0, 40.0, 8.0, stepMm = 0.6), empty)) {
            val copied = StoredZip.write(listOf(
                "[Content_Types].xml" to ThreeMf.contentTypes().encodeToByteArray(),
                "_rels/.rels" to ThreeMf.rels().encodeToByteArray(),
                ThreeMf.MODEL_PATH to ThreeMf.modelBytes(mesh, meta),
            ))
            val inPlace = ThreeMf.package3mf(mesh, meta)
            assertContentEquals(copied, inPlace)
            val model = unzip(inPlace).single { it.name == ThreeMf.MODEL_PATH }
            assertEquals(Crc32.of(model.data), model.crc)
            assertContentEquals(ThreeMf.modelBytes(mesh, meta), model.data)
        }
        // the CRC of a range is the CRC of a copy of that range
        val data = ByteArray(1000) { (it * 31 + 7).toByte() }
        assertEquals(Crc32.of(data.copyOfRange(13, 900)), Crc32.of(data, 13, 900))
        assertEquals(0L, Crc32.of(data, 5, 5))
        assertFailsWith<IllegalArgumentException> { Crc32.of(data, 5, 1001) }
        // a part must write exactly what it announced: one byte more or less is an error, not a damaged file
        assertFailsWith<IllegalStateException> { StoredZip.writeParts(listOf(StoredZip.Part("a", 3) { it.ascii("ab") })) }
        assertFailsWith<IllegalStateException> { StoredZip.writeParts(listOf(StoredZip.Part("a", 3) { it.ascii("abcd") }, StoredZip.Part("b", 1) { it.ascii("x") })) }
    }

    /**
     * Found in review of G1: the size of the model part was a guess of 64 bytes a vertex and 56 a triangle. A triangle line with
     * six-digit indices is 58 bytes or more, so for every mesh with 100,000 or more vertices the guess was short; the array then
     * grew to twice its size and was copied once more at the end. A case whose simplification ran out of its time budget is such a
     * mesh. The size is now counted first. This shows the count is exact for such a mesh; it does not show what the phone's memory holds.
     */
    @Test fun theModelPartIsCountedExactlyAlsoForAMeshWithSixAndSevenDigitIndices() {
        val rnd = kotlin.random.Random(20261220)
        val nv = 1_050_000; val nt = 400_000
        // coordinates as long as a case can give them (-123.456789), short ones (0, 12.5) and ones that round to a whole number
        val vs = DoubleArray(3 * nv) { i -> when (i % 5) { 0 -> 0.0; 1 -> -(100 + rnd.nextDouble() * 60); 2 -> rnd.nextInt(-300, 300) / 8.0; 3 -> 42.0 - 1e-9; else -> (rnd.nextDouble() - 0.5) * 160 } }
        // indices of every length from one to seven digits
        val ts = IntArray(3 * nt) { i -> when (i % 4) { 0 -> rnd.nextInt(10); 1 -> rnd.nextInt(90_000, 110_000); 2 -> rnd.nextInt(990_000, nv); else -> rnd.nextInt(nv) } }
        val mesh = Mesh(vs, ts)
        val meta = listOf("Title" to "é <t>", "Description" to "d")
        val bytes = ThreeMf.modelBytes(mesh, meta)
        val head = bytes.decodeToString(0, 2000).substringBefore("          <vertex").encodeToByteArray().size // 2000 bytes end inside ASCII
        assertEquals(bytes.size.toLong(), ThreeMf.modelLength(mesh, head))
        // the first and last lines are the text writer's and there is one line for every vertex and triangle (the whole part is not
        // made into a String here: it is tens of megabytes; the small mesh below and the test above compare every byte)
        val start = bytes.decodeToString(head, head + 200); val end = bytes.decodeToString(bytes.size - 300, bytes.size)
        assertTrue(start.startsWith("          <vertex x=\"${Fmt.num(vs[0])}\" y=\"${Fmt.num(vs[1])}\" z=\"${Fmt.num(vs[2])}\"/>\n"), start)
        assertTrue(end.endsWith("          <triangle v1=\"${ts[3 * nt - 3]}\" v2=\"${ts[3 * nt - 2]}\" v3=\"${ts[3 * nt - 1]}\"/>\n        </triangles>\n      </mesh>\n    </object>\n  </resources>\n  <build>\n    <item objectid=\"1\"/>\n  </build>\n</model>\n"), end)
        var lines = 0
        for (k in head until bytes.size) if (bytes[k] == '\n'.code.toByte()) lines++
        assertEquals(nv + nt + 2 + 8, lines)
        // a small mesh and an empty one are exact too
        val small = CaseMesh.build(60.0, 40.0, 8.0, stepMm = 0.6)
        assertEquals(ThreeMf.modelXml(small, meta).encodeToByteArray().size.toLong(), ThreeMf.modelLength(small, head))
        // The earlier guess (64 bytes a vertex, 56 a triangle) against the count, for a made-up mesh with the counts of the unsimplified
        // case (about 370k vertices, 737k triangles) and coordinates with six decimals: the guess is short, so that writer grew.
        val big = Mesh(DoubleArray(3 * 370_000) { (rnd.nextDouble() - 0.5) * 160 }, IntArray(3 * 737_000) { rnd.nextInt(370_000) })
        val counted = ThreeMf.modelLength(big, 0)
        assertTrue(64L * big.vertexCount + 56L * big.triangleCount < counted, "guess ${64L * big.vertexCount + 56L * big.triangleCount}, counted $counted")
        val empty = Mesh(DoubleArray(0), IntArray(0))
        assertEquals(ThreeMf.modelXml(empty, meta).encodeToByteArray().size.toLong(), ThreeMf.modelLength(empty, head))
    }

    /**
     * MEASURED on the JVM, printed for the PR (G1 asks for it): the size of the 3MF beside the STL for the sizes of the owner's run of
     * 2026-12-19 (155.47 x 75.5 x 8.3 mm, plug 22.27 mm), and what DEFLATE would make of the model part. The writer stores; nothing
     * here compresses a file that is written. The counts depend on whether the simplification finished within its time budget.
     */
    @Test fun sizesOfTheCase3mfAndStlForTheOwnersRun() {
        val len = 155.47; val wid = 75.5; val thick = 8.3
        val plug = CaseSketch(0.0, emptyList(), listOf(CaseBumpout(BumpoutKind.EDGE, -6.0, wid / 2 + 0.5, 6.0, wid / 2 + 22, 22.27, unitChecked = true)))
        for ((name, sketch) in listOf("no bump-out" to null, "bump-out 22.27 mm" to plug)) {
            if (sketch != null) assertEquals(emptyList(), sketch.problems(len, wid))
            val stats = FlatSimplify.Stats()
            val mesh = CaseMesh.build(len, wid, thick, sketch, stats = stats)
            val files = caseMeshFiles("s", "phone_case", mesh, caseStlHeaderText(stats.budgetHit, sketch != null), case3mfMetadata(model, stats.budgetHit, sketch != null, false, sketch != null, emptyList()), mustBeClosed = false)
            val stl = files[0].bytes; val threeMf = files[1].bytes
            assertEquals(84 + 50 * mesh.triangleCount, stl.size)
            val part = unzip(threeMf)[2].data
            val t0 = System.nanoTime()
            val deflater = java.util.zip.Deflater(java.util.zip.Deflater.DEFAULT_COMPRESSION, true)
            deflater.setInput(part); deflater.finish()
            val buf = ByteArray(1 shl 16); var deflated = 0L
            while (!deflater.finished()) deflated += deflater.deflate(buf)
            deflater.end()
            val ms = (System.nanoTime() - t0) / 1_000_000
            println("G1-SIZE $name: ${mesh.triangleCount} triangles, ${mesh.vertexCount} vertices, budget hit ${stats.budgetHit}; STL ${stl.size} B; 3MF (stored) ${threeMf.size} B = ${"%.2f".format(threeMf.size.toDouble() / stl.size)} x STL; model part deflated (zlib level 6, JVM) $deflated B = ${"%.2f".format(deflated.toDouble() / stl.size)} x STL, $ms ms")
            assertTrue(threeMf.size > part.size && part.size > 1000)
        }
    }
}

/** The phone-case STL of [b] as it was before E6-6, when the mesh still cut every edge off. */
internal fun caseStlBeforeE66(b: PartGeometry.Block, sketch: CaseSketch? = null): ByteArray =
    Stl.binary(CaseMesh.build(b.l, b.w, b.h, sketch, keepEdges = false),
        // the header of that time, before a sketched case said PLACEHOLDER
        if (sketch?.bumpouts?.isNotEmpty() == true) "BUMP-OUT ESTIMATED, margin ASSUMED; phone case mm; not print-verified" else caseStlHeaderText(false))

/** The text of an `export.json` with the size and hash of the case STL put back to those of [old], so the pins from before E6-6 still check every other file. */
internal fun withCaseStlBeforeE66(header: String, bundle: ExportBundle, old: ByteArray): String {
    val now = bundle.files.single { it.path.endsWith("_phone_case.stl") }
    fun entry(size: Int, sha: String) = "\"size\": $size,\n      \"sha256\": \"$sha\""
    check(entry(now.bytes.size, now.sha256) in header) { header }
    return header.replace(entry(now.bytes.size, now.sha256), entry(old.size, io.github.bearyjd.metrologie.core.model.Sha256.hex(old)))
}

/**
 * The export id by the rule from before step G1 (main at 31f9313), written out again here so the ids pinned then can still be checked.
 * A bundle without a case 3MF must still have exactly this id.
 */
internal fun idBeforeCase3mf(model: ExportModel, options: ExportOptions = ExportOptions(), caseOutline: CaseOutline? = null, outlineOnly: Boolean = false): String =
    "ex-" + io.github.bearyjd.metrologie.core.model.Sha256.hex((listOf(model.modelId, model.templateHash, model.ledgerHeads.entries.joinToString(",") { it.key + "=" + it.value }, options.toString()) + listOfNotNull(caseOutline?.toString(), if (outlineOnly && caseOutline != null) "outline-only" else null)).joinToString("\u001f")).substring(0, 12)
