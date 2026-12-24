package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.geometry.Mesh
import io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Cut-outs at, across and beyond the edge of the phone. Where one leaves a strip of case about as thin as the mesh step, two sheets of the
 * surface met in one cell and the case was not a manifold, or it was one only until the STL rounded its coordinates. All sizes are made up.
 */
class CutoutEdgeMeshTest {
    private val len = 44.0; private val wid = 34.0; private val thick = 4.0

    private fun camera(x0: Double, y0: Double, x1: Double, y1: Double) = CaseCutout(CutoutRole.CAMERA, x0, y0, x1, y1)
    private fun quad(c: CaseCutout) = CaseCutout.polygon(c.role, listOf(OutlinePointMm(c.x0, c.y0), OutlinePointMm(c.x1, c.y0), OutlinePointMm(c.x1, c.y1), OutlinePointMm(c.x0, c.y1)))
    private fun pentagon(c: CaseCutout) = CaseCutout.polygon(c.role, listOf(OutlinePointMm(c.x0, c.y0), OutlinePointMm(c.x1, c.y0), OutlinePointMm(c.x1, c.y1), OutlinePointMm((c.x0 + c.x1) / 2, c.y1), OutlinePointMm(c.x0, (c.y0 + c.y1) / 2)))

    /** What is wrong with the mesh as each file holds it, or null. The files are read back; [CaseMesh.closedInStl] is not used. */
    private fun fault(stl: ByteArray, threeMf: ByteArray): String? {
        val a = Stl.parseBinary(stl)!!.validate()
        // one element per line, as the writer lays them out
        val xyz = ArrayList<Double>(); val corners = ArrayList<Int>()
        for (line in threeMf.decodeToString().lineSequence()) {
            val l = line.trimStart()
            if (l.startsWith("<vertex ")) l.split('"').let { xyz += it[1].toDouble(); xyz += it[3].toDouble(); xyz += it[5].toDouble() }
            else if (l.startsWith("<triangle ")) l.split('"').let { corners += it[1].toInt(); corners += it[3].toInt(); corners += it[5].toInt() }
        }
        val m = Mesh(xyz.toDoubleArray(), corners.toIntArray())
        assertTrue(m.triangleCount > 1000, "3MF not read")
        return when {
            !(a.manifold && a.volume > 0) -> "STL: ${a.problems}"
            !everyEdgeTwice(m) || m.signedVolume() <= 0 -> "3MF: not closed"
            else -> null
        }
    }

    /** Every edge belongs to exactly two triangles that run along it in opposite directions. */
    private fun everyEdgeTwice(m: Mesh): Boolean {
        val t = m.triangles; val n = m.vertexCount.toLong()
        fun sorted(turned: Boolean) = LongArray(t.size) { val a = t[it]; val b = t[if (it % 3 == 2) it - 2 else it + 1]; if (turned) b * n + a else a * n + b }.also { it.sort() }
        val e = sorted(false)
        return (1 until e.size).all { e[it] != e[it - 1] } && e.contentEquals(sorted(true))
    }

    private fun check(cases: List<CaseSketch>, l: Double = len, w: Double = wid) {
        val bad = ArrayList<String>(); var built = 0
        for (sk in cases) {
            if (sk.problems(l, w).isNotEmpty()) continue // refused in words
            val m = CaseMesh.build(l, w, thick, sk); built++
            fault(Stl.binary(m), ThreeMf.package3mf(m, emptyList()))?.let { bad += "$sk: $it" }
        }
        assertTrue(built > cases.size * 3 / 4, "only $built of ${cases.size} built")
        assertTrue(bad.isEmpty(), "${bad.size} of $built:\n" + bad.joinToString("\n"))
    }

    /** Boxes that end from 2.7 mm inside the edge to 2.7 mm over it, at a side and round a corner, for four corner radii. */
    private fun sweep(shape: (CaseCutout) -> CaseCutout, offsets: List<Double>) = listOf(0.0, 3.0, 8.0, 17.0).flatMap { r -> offsets.flatMap { d ->
        listOf(camera(10.0, -6.0, 22 + d, 5.0), camera(10.0, 7.0, 22 + d, 17 + d)).map { CaseSketch(r, listOf(shape(it))) }
    } }

    @Test fun boxesAcrossTheEdgeGiveClosedMeshes() = check(sweep({ it }, listOf(-2.7, -2.1, -0.3, 0.0, 0.3, 0.6, 2.7)))

    @Test fun fourPointAndFivePointShapesAcrossTheEdgeGiveClosedMeshes() {
        val at = listOf(-2.1, 0.3, 2.7)
        check(sweep(::quad, at)); check(sweep(::pentagon, at))
    }

    @Test fun openingsOfEveryKindAndSizeGiveClosedMeshes() {
        // Three that failed: a notch near the rounded corner, two notches that meet there, and a notch beside a camera-sized one.
        check(listOf(CaseSketch(11.347078824646722, listOf(CaseCutout(CutoutRole.PORT, -3.6518191507935738, -12.778231283978768, -1.441988922207675, -9.71098608768448), CaseCutout(CutoutRole.PORT, 16.47953015756226, 10.11758951995281, 19.835455644400156, 20.440810650932228)))), 46.58685625753355, 38.86473061171512)
        check(listOf(CaseSketch(14.298354556970988, listOf(CaseCutout(CutoutRole.BUTTON, -1.0068597486792443, -20.795995885869377, 14.105029539237751, -9.754415663889144), CaseCutout(CutoutRole.SPEAKER, 1.5833323350900366, 11.097402941822166, 7.878939722637588, 20.795995885869377), CaseCutout(CutoutRole.BUTTON, 17.26921362058071, 8.581148042582893, 23.070647290811404, 19.61153452499202)))), 40.713349117494865, 35.79199177173876)
        check(listOf(CaseSketch(15.011907536160669, listOf(CaseCutout(CutoutRole.BUTTON, -18.670552287642856, 0.9178223591400361, -3.594264681766407, 5.7473348961311395), CaseCutout(CutoutRole.PORT, 15.158219391722067, 11.028826770517123, 18.815240634766457, 14.248013513917646), CaseCutout(CutoutRole.BUTTON, -17.462226302876964, -20.433448091441683, -15.331691204749584, -4.827444139280237)))), 45.734131696333804, 35.68207649528874)
        val rnd = Random(41)
        check(List(16) { CaseSketch(rnd.nextDouble(0.0, 17.0), List(rnd.nextInt(1, 4)) {
            val cx = rnd.nextDouble(-len / 2, len / 2); val cy = rnd.nextDouble(-wid / 2, wid / 2); val hx = rnd.nextDouble(0.3, 8.0); val hy = rnd.nextDouble(0.3, 8.0)
            CaseCutout(CutoutRole.entries[rnd.nextInt(4)], maxOf(cx - hx, -len / 2 - 2.9), maxOf(cy - hy, -wid / 2 - 2.9), minOf(cx + hx, len / 2 + 2.9), minOf(cy + hy, wid / 2 + 2.9))
        }) })
    }

    @Test fun boxesAtTheEdgeOfATappedOutlineGiveClosedMeshes() {
        // On main this outline with a box ending near its slanted side was refused: "did not come out as one closed surface".
        fun r(id: String, mm: Double) = CaseReading(id, mm, Confirmation.CONFIRMED_BY_USER, ValueSource.INSTRUMENT)
        val o = CaseOutline(listOf(-20.0 to -15.0, 15.0 to -18.0, 23.0 to 5.0, 0.0 to 18.0, -21.0 to 12.0).map { OutlinePointMm(it.first, it.second) }, r("h", thick), listOf(r("l", 44.0)))
        for (x1 in listOf(19.1, 20.0, 20.5, 21.2)) {
            val c = listOf(camera(10.0, -9.0, x1, 0.0))
            assertEquals(emptyList(), o.problems(c))
            val m = CaseMesh.buildOutline(o, c)
            assertEquals(null, fault(Stl.binary(m), ThreeMf.package3mf(m, emptyList())), "$x1")
        }
    }

    @Test fun theExportWritesBothFilesAndTheVolumeIsThatOfTheScript() {
        // Volume of the case script for this phone and sketch from OpenSCAD 2021.01 with $fn = 256, a one-off run on 2026-12-23.
        // Limit 0.1 % (AC-14). On main neither mesh was closed; the first was 0.20 % too small as well.
        for ((sk, scad) in listOf(CaseSketch(3.0, listOf(camera(10.0, 7.0, 22.6, 17.6))) to 4130.74, CaseSketch(17.0, listOf(camera(10.0, -6.0, 22.0, 5.0))) to 3447.46)) {
            val seen = ArrayList<Float>()
            val v = CaseMesh.build(len, wid, thick, sk, onProgress = { seen += it }).signedVolume()
            assertEquals(1.0, v / scad, 1e-3, "$sk")
            // This case is meshed twice: the progress must not run backwards, and 1 comes once.
            assertTrue(seen.zipWithNext().all { (x, y) -> y >= x } && seen.count { it >= 1f } == 1 && seen.last() == 1f, "$sk")
        }
        for (d in listOf(0.0)) {
            val sk = CaseSketch(25.0, listOf(camera(20.0, -8.0, 40.06 + d, 8.0)))
            val b = ExportSuite.generate(modelOf(GoldenProjects.block()), ExportContext("p", null, "0", createdWall = "2026-12-23T00:00:00Z"), options = ExportOptions(caseSketch = sk))
            assertEquals(emptyList(), b.warnings)
            assertEquals(null, fault(b.files.single { it.path.endsWith("_phone_case.stl") }.bytes, b.files.single { it.path.endsWith("_phone_case.3mf") }.bytes), "$sk")
        }
    }

    @Test fun boxesThatCutTheCaseApartAreSaidSoInEveryPlace() {
        // Dragged boxes on the 80.12 x 50.02 mm block: one takes the foot of the wall away, two buttons take the wall on both sides of its middle.
        val foot = camera(-14.0, 14.0, 14.0, 27.5)
        fun button(x0: Double, x1: Double) = CaseCutout(CutoutRole.BUTTON, x0, 24.0, x1, 26.0)
        fun export(vararg c: CaseCutout) = ExportSuite.generate(modelOf(GoldenProjects.block()), ExportContext("p", null, "0", createdWall = "2026-12-24T00:00:00Z"), options = ExportOptions(caseSketch = CaseSketch(6.0, c.toList())))
        val b = export(foot, button(-10.0, -5.0), button(5.0, 10.0))
        assertTrue("IN 2 SEPARATE PIECES" in b.warnings.single(), "${b.warnings}")
        assertTrue(b.files.any { it.path.endsWith("_phone_case.stl") }, "the files are written")
        for (f in listOf(b.files.single { it.path.endsWith("_phone_case.3mf") }, b.file("export.json"))) assertTrue("IN 2 SEPARATE PIECES" in f.bytes.decodeToString(), f.path)
        val whole = export(foot, button(-10.0, -5.0))
        assertEquals(emptyList(), whole.warnings)
        assertFalse("SEPARATE PIECES" in whole.file("export.json").bytes.decodeToString())
    }

    @Test fun boxesAtTheEdgeThatWereClosedKeepTheirBytes() {
        fun sha(b: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
        // STL hashes taken on main at 9206c25. The first has two vertices on one spot before the simplification and none after it.
        for ((sk, hash) in listOf(
            CaseSketch(3.0, listOf(camera(10.0, 7.0, 22.3, 17.3))) to "a97ef7cd1b42ae521f112843dc007d7342947de63b27d6aba24fc9b6c5889b21",
            CaseSketch(3.0, listOf(camera(10.0, -6.0, 22.6, 5.0))) to "f1ec50ce61423e83323b666db96013c61b9969085d58df2c916bfa3e9e54bc81",
            CaseSketch(8.0, listOf(camera(10.0, 7.0, 22.5, 17.5))) to "5e454987af274f94ee62281b7ad3d5261615212186c9bfbdfb47d734e2ae2d32",
            CaseSketch(17.0, listOf(camera(10.0, -6.0, 21.6, 5.0))) to "eed3ff1243e18c247280a41d33b1b59eefe02f8c7540674abdb99dd7d2a65907",
        )) assertEquals(hash, sha(Stl.binary(CaseMesh.build(len, wid, thick, sk))), "$sk")
    }

    @Test fun aSurfaceIsCalledClosedOnlyWhenItIsAlsoClosedInTheStl() {
        val box = intArrayOf(0, 2, 3, 0, 3, 1, 4, 5, 7, 4, 7, 6, 0, 1, 5, 0, 5, 4, 2, 6, 7, 2, 7, 3, 0, 4, 6, 0, 6, 2, 1, 3, 7, 1, 7, 5)
        fun boxes(vararg at: Triple<Double, Double, Double>) = Mesh(
            DoubleArray(24 * at.size) { val (x, y, z) = at[it / 24]; val q = it % 24 / 3; when (it % 3) { 0 -> x + (q and 1); 1 -> y + (q shr 1 and 1); else -> z + (q shr 2) } },
            IntArray(box.size * at.size) { box[it % box.size] + 8 * (it / box.size) },
        )
        val origin = Triple(0.0, 0.0, 0.0)
        assertTrue(CaseMesh.closedInStl(boxes(origin)))
        assertTrue(CaseMesh.closedInStl(boxes(origin, Triple(3.0, 0.0, 0.0))))
        // closed as indexed, but the two boxes share a corner or an edge once vertices on one spot are one, exactly or after rounding to 32 bits
        for (t in listOf(Triple(1.0, 1.0, 1.0), Triple(1.0, 1.0, 0.0), Triple(1.0 + 1e-9, 1.0, 1.0))) {
            val m = boxes(origin, t)
            assertTrue(m.validate().manifold)
            assertFalse(CaseMesh.closedInStl(m), "$t")
            assertTrue("were not written" in caseMeshProblem(m, tapped = false)!!)
        }
        assertFalse(CaseMesh.closedInStl(Mesh(boxes(origin).vertices, box.copyOf(box.size - 3))), "a triangle missing")
        assertFalse(CaseMesh.closedInStl(Mesh(boxes(origin).vertices, box.copyOf().also { it[0] = box[1]; it[1] = box[0] })), "a triangle turned over")
        assertFalse(CaseMesh.closedInStl(Mesh(DoubleArray(0), IntArray(0))))
        // the same answer as the full check of the file read back, on random grids
        val rnd = Random(8); val n = 9
        repeat(30) { k ->
            val share = rnd.nextDouble(0.02, 0.9); val value = DoubleArray(n * n * n) { if (rnd.nextDouble() < share) -rnd.nextDouble() else rnd.nextDouble() }
            val f = CaseMesh.Sdf { x, y, z -> val a = x.toInt(); val b = y.toInt(); val c = z.toInt(); if (minOf(a, b, c) < 2 || maxOf(a, b, c) > n - 3) 1.0 else value[(c * n + b) * n + a] }
            val touch = CaseMesh.Touch()
            val m = CaseMesh.surfaceNets(f, 0.0, 0.0, 0.0, n - 2.0, n - 2.0, n - 2.0, 1.0, prune = false, wellComposed = k % 3 == 0, touch = touch)
            if (m.triangleCount == 0) return@repeat
            assertEquals(Stl.parseBinary(Stl.binary(m))!!.validate().manifold, CaseMesh.closedInStl(m), "grid $k")
            if (k % 3 != 0) assertEquals(!m.validate().manifold, touch.found, "grid $k: a touch is noted exactly where the mesh is not a manifold")
        }
    }
}
