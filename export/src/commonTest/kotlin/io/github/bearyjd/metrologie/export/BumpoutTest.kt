package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.geometry.Mesh
import io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** ADR-0017, EDGE kind. Sizes here are test inputs, not plug measurements: nothing has been printed and no fit is claimed. */
class BumpoutTest {
    private val len = 120.0; private val wid = 70.0; private val thick = 8.0
    private val fit = CaseDesign.FIT; private val wall = CaseDesign.WALL; private val clear = CaseDesign.BUMP_CLEARANCE
    // A footprint touching the picture's bottom edge (y = +35), 10 mm wide: the case's low-y end wall (see CaseMesh).
    private fun bump(p: Double = 4.0, x0: Double = -5.0, x1: Double = 5.0) = CaseBumpout(BumpoutKind.EDGE, x0, 30.0, x1, 35.0, p)
    private fun sketch(vararg b: CaseBumpout) = CaseSketch(9.0, emptyList(), b.toList())
    private fun sha(b: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    @Test fun aCaseWithoutBumpoutsIsByteIdenticalToTheOneBuiltBeforeBumpoutsExisted() {
        // Hashes taken from the code on main before this change (same inputs, header "x").
        assertEquals("a84a335581cc587ae9544b7a82d372e4f5489107060e1f68592da7469edfc3b8", sha(Stl.binary(CaseMesh.build(120.0, 70.0, 8.0, keepEdges = false), "x")))
        val cuts = listOf(CaseCutout(CutoutRole.CAMERA, -45.0, -25.0, -20.0, -5.0), CaseCutout(CutoutRole.BUTTON, 58.0, -10.0, 60.0, 5.0))
        val withEmpty = CaseSketch(9.0, cuts, emptyList())
        assertEquals("ef7f134928e6cae86dc4bddc6f176148abf7c6b811eb23b83d254539ca91ea32", sha(Stl.binary(CaseMesh.build(120.0, 70.0, 8.0, withEmpty, keepEdges = false), "x")))
        assertEquals(caseStlHeaderText(false), caseStlHeaderText(false, bumpout = false))
    }

    @Test fun theBoundingBoxGrowsOnlyAtTheBottomEndByProtrusionPlusClearance() {
        val plain = CaseMesh.build(len, wid, thick, sketch()).bounds()
        val m = CaseMesh.build(len, wid, thick, sketch(bump(4.0)))
        val rep = m.validate()
        assertTrue(rep.valid && rep.manifold && rep.watertight, rep.problems.joinToString())
        val b = m.bounds()
        // The picture's bottom edge is the case's low-y wall: it moves out by exactly protrusion + clearance. Nothing else moves.
        assertEquals(plain.min.y - (4.0 + clear), b.min.y, 0.05, "low-y end")
        assertEquals(plain.max.y, b.max.y, 0.05); assertEquals(plain.min.x, b.min.x, 0.05); assertEquals(plain.max.x, b.max.x, 0.05)
        assertEquals(plain.min.z, b.min.z, 0.05); assertEquals(plain.max.z, b.max.z, 0.05)
    }

    @Test fun everyEdgeGrowsItsOwnWall() {
        val plain = CaseMesh.build(len, wid, thick).bounds()
        val cases = listOf(
            CaseBumpout(BumpoutKind.EDGE, 55.0, -4.0, 60.0, 4.0, 3.0) to { b: io.github.bearyjd.metrologie.geometry.Bounds3 -> abs(b.min.x - (plain.min.x - 3.0 - clear)) < 0.05 },
            CaseBumpout(BumpoutKind.EDGE, -60.0, -4.0, -55.0, 4.0, 3.0) to { b -> abs(b.max.x - (plain.max.x + 3.0 + clear)) < 0.05 },
            CaseBumpout(BumpoutKind.EDGE, -4.0, -35.0, 4.0, -30.0, 3.0) to { b -> abs(b.max.y - (plain.max.y + 3.0 + clear)) < 0.05 },
        )
        for ((bo, ok) in cases) {
            val m = CaseMesh.build(len, wid, thick, sketch(bo))
            assertTrue(m.validate().valid, m.validate().problems.joinToString())
            assertTrue(ok(m.bounds()), "$bo -> ${m.bounds()}")
        }
    }

    // Ray along -y from (x, y, z): an odd number of crossings means the point is inside material.
    private fun insideMaterial(m: Mesh, x: Double, y: Double, z: Double): Boolean {
        var n = 0
        for (t in 0 until m.triangleCount) {
            val (a, b, c) = m.triangle(t).let { Triple(m.vertex(it.first), m.vertex(it.second), m.vertex(it.third)) }
            // project to the x-z plane and test the point, then compare y at the hit
            fun e(p: io.github.bearyjd.metrologie.geometry.Vec3, q: io.github.bearyjd.metrologie.geometry.Vec3) = (q.x - p.x) * (z - p.z) - (q.z - p.z) * (x - p.x)
            val e0 = e(a, b); val e1 = e(b, c); val e2 = e(c, a)
            if (!((e0 >= 0 && e1 >= 0 && e2 >= 0) || (e0 <= 0 && e1 <= 0 && e2 <= 0))) continue
            val area = e0 + e1 + e2
            if (area == 0.0) continue
            val yHit = (e1 * a.y + e2 * b.y + e0 * c.y) / area
            if (yHit < y) n++
        }
        return n % 2 == 1
    }

    @Test fun thePocketHoldsThePlugBoxGrownByTheClearanceAndTheBulgeWallIsSolid() {
        val p = 4.0
        val m = CaseMesh.build(len, wid, thick, sketch(bump(p)))
        val cx = (len + 2 * fit + 2 * wall) / 2
        val phoneEnd = wall + fit // the phone's low-y end in case coordinates
        // plug box in case coordinates (picture x is mirrored through the centre): x in cx -5..cx +5, y from the phone end out by p
        val zMid = wall + fit + thick / 2
        for (dx in listOf(-5.0 - clear + 0.2, 0.0, 5.0 + clear - 0.2)) for (y in listOf(phoneEnd - p - clear + 0.2, phoneEnd - p / 2, phoneEnd)) for (dz in listOf(-thick / 2 - fit + 0.2, 0.0, thick / 2 + fit - 0.2))
            assertTrue(!insideMaterial(m, cx + dx, y, zMid + dz), "pocket point ($dx, $y, $dz) is inside material")
        // the wall around the pocket is solid: just past the pocket end, and beside the pocket
        assertTrue(insideMaterial(m, cx, phoneEnd - p - clear - 0.4, zMid), "end wall of the bulge")
        assertTrue(insideMaterial(m, cx + 5.0 + clear + 0.5, phoneEnd - p / 2, zMid), "side wall of the bulge")
        // a plain case has the end wall at the plain place, no pocket there
        assertTrue(!insideMaterial(CaseMesh.build(len, wid, thick), cx, phoneEnd - p / 2, zMid))
    }

    @Test fun theBumpoutCaseStaysManifoldWithoutSimplifyAndIsBiggerThanThePlainOne() {
        val plain = CaseMesh.build(len, wid, thick, sketch())
        val m = CaseMesh.build(len, wid, thick, sketch(bump(6.0)), simplify = false)
        assertTrue(m.validate().valid, m.validate().problems.joinToString())
        assertTrue(m.signedVolume() > plain.signedVolume(), "${m.signedVolume()} vs ${plain.signedVolume()}")
    }

    @Test fun prunedAndFullSamplingAgreeWithABumpout() {
        val sk = sketch(bump(3.0))
        val a = CaseMesh.build(len, wid, thick, sk, stepMm = 0.5, simplify = false)
        val b = CaseMesh.build(len, wid, thick, sk, stepMm = 0.5, prune = false, simplify = false)
        assertEquals(b.vertices.size, a.vertices.size); assertEquals(b.triangles.size, a.triangles.size)
    }

    @Test fun theCappedPreviewKeepsTheBulgeAndTheBoundingBox() {
        val plain = CaseMesh.build(150.0, 72.0, 8.0, sketch()).bounds()
        val m = CaseMesh.build(150.0, 72.0, 8.0, sketch(bump(6.0)), simplify = false) // dense: forces the preview's triangle cap to act
        val bytes = Stl.binary(m, caseStlHeaderText(false, bumpout = true))
        val p = assertNotNull(Stl.parseBinaryPreview(bytes, 12_000))
        assertTrue(m.triangleCount > 12_000 && p.triangleCount in 1000..24_000, "full ${m.triangleCount}, preview ${p.triangleCount}")
        val a = m.bounds(); val b = p.bounds()
        for ((u, v) in listOf(a.min.x to b.min.x, a.max.x to b.max.x, a.min.y to b.min.y, a.max.y to b.max.y, a.min.z to b.min.z, a.max.z to b.max.z))
            assertTrue(abs(u - v) < 3.0, "bounds differ: $u vs $v")
        assertTrue(b.min.y < plain.min.y - 6.0 + 0.5, "the bulge is in the preview: ${b.min.y} vs plain ${plain.min.y}")
        assertTrue(p.signedVolume() > 0.0, "winding stays outward")
    }

    @Test fun validationRefusesBadBumpoutsWithPlainMessages() {
        fun probs(vararg b: CaseBumpout, cuts: List<CaseCutout> = emptyList()) = CaseSketch(9.0, cuts, b.toList()).problems(len, wid)
        assertTrue(probs(bump()).isEmpty())
        assertTrue(probs(bump(Double.NaN)).single().contains("not a number"))
        // Step F6 (ADR-0017, note of 2026-12-19): the 20 mm ceiling became a question, the hard limit is 80 mm.
        assertTrue(probs(bump(0.1)).single().contains("between 0.5 and 80"))
        assertTrue(probs(bump(25.0)).single().contains(CaseSketch.UNIT_CHECK_PHRASE))
        assertTrue(probs(bump(99.0)).single().contains("typing slip"))
        assertTrue(probs(bump(-2.0)).isNotEmpty())
        assertTrue(probs(CaseBumpout(BumpoutKind.EDGE, -5.0, 30.0, -4.9, 35.0, 4.0)).single().contains("smaller than"))
        // Step F6: a box away from every edge is still refused, now with what to do; a box that reaches past the edge is the plug and is fine.
        assertTrue(probs(CaseBumpout(BumpoutKind.EDGE, 100.0, 0.0, 110.0, 5.0, 4.0)).single().contains("not at an edge of the phone"))
        assertTrue(probs(CaseBumpout(BumpoutKind.EDGE, -5.0, 30.0, 5.0, 40.0, 4.0)).isEmpty())
        assertTrue(probs(CaseBumpout(BumpoutKind.EDGE, -5.0, 0.0, 5.0, 5.0, 4.0)).single().contains("not at an edge"))
        assertTrue(probs(CaseBumpout(BumpoutKind.BACK, -5.0, 0.0, 5.0, 5.0, 4.0)).single().contains("not built yet"))
        assertTrue(probs(bump(), bump(x0 = 20.0, x1 = 30.0)).any { it.contains("more than ${CaseSketch.MAX_BUMPOUTS}") })
        assertTrue(probs(bump(), cuts = listOf(CaseCutout(CutoutRole.PORT, 0.0, 33.0, 8.0, 36.0))).single().contains("overlaps cut-out 1"))
        assertTrue(probs(bump(), cuts = listOf(CaseCutout(CutoutRole.PORT, 20.0, 33.0, 28.0, 36.0))).isEmpty())
        assertFailsWith<ExportRefused> { CaseMesh.build(len, wid, thick, sketch(bump(Double.POSITIVE_INFINITY))) }
        assertFailsWith<ExportRefused> { CaseMesh.build(len, wid, thick, sketch(CaseBumpout(BumpoutKind.BACK, -5.0, 0.0, 5.0, 5.0, 4.0))) }
    }

    @Test fun theStlHeaderPutsTheBumpoutNoteFirstWithinTheEightyBytes() {
        val mesh = Mesh(doubleArrayOf(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0), intArrayOf(0, 1, 2))
        for (hit in listOf(true, false)) {
            val sketch = Stl.binary(mesh, caseStlHeaderText(hit, sketched = true)).copyOfRange(0, 80).decodeToString()
            assertTrue("ESTIMATED (PLACEHOLDER)" in sketch && sketch.trimEnd().endsWith("not print-verified") && hit == ("PARTLY SIMPLIFIED" in sketch), sketch)
            val text = caseStlHeaderText(hit, bumpout = true)
            assertTrue(4 + text.length <= 80, "fits: ${4 + text.length}")
            val header = Stl.binary(mesh, text).copyOfRange(0, 80).decodeToString()
            assertTrue("BUMP-OUT ESTIMATED (PLACEHOLDER)" in header && header.trimEnd().endsWith("not print-verified"), header)
            assertEquals(hit, "PARTLY SIMPLIFIED" in header, header)
            assertTrue(header.startsWith(if (hit) "bin PARTLY SIMPLIFIED" else "bin BUMP-OUT ESTIMATED"), header)
        }
    }

    @Test fun theScriptLabelsTheBumpoutAndKeepsThePlainScriptUnchanged() {
        val model = modelOf(GoldenProjects.block())
        val plain = Scripts.phoneCaseOpenScad(model, CaseSketch(9.0, emptyList()))!!
        assertEquals(plain, Scripts.phoneCaseOpenScad(model, CaseSketch(9.0, emptyList(), emptyList())))
        assertTrue("BUMP-OUT" !in plain && "bump_clear" !in plain)
        val sk = CaseSketch(9.0, emptyList(), listOf(CaseBumpout(BumpoutKind.EDGE, -5.0, 20.0, 5.0, 25.0, 4.5)))
        val scad = Scripts.phoneCaseOpenScad(model, sk)!!
        assertTrue("bump_clear = ${Fmt.num(clear)};  // ASSUMED, not verified by a print" in scad, scad)
        assertTrue("BUMP-OUT (ESTIMATED)" in scad && "TYPED from a caliper reading (not a captured reading)" in scad && "Nothing has been printed" in scad, scad)
        assertTrue("protrusion typed: 4.5 mm (ESTIMATED)" in scad && "union()" in scad)
        assertFailsWith<ExportRefused> { Scripts.phoneCaseOpenScad(model, CaseSketch(9.0, emptyList(), listOf(CaseBumpout(BumpoutKind.EDGE, -5.0, 20.0, 5.0, 25.0, 99.0)))) }
    }

    @Test fun anExportNeverFallsBackToAPlainCaseWhenTheBumpoutIsBad() {
        val model = modelOf(GoldenProjects.block())
        val bad = CaseSketch(9.0, emptyList(), listOf(CaseBumpout(BumpoutKind.EDGE, -5.0, 20.0, 5.0, 25.0, 99.0)))
        assertFailsWith<ExportRefused> { ExportSuite.generate(model, ExportContext("p", null, "0", createdWall = "2026-12-18T00:00:00Z"), options = ExportOptions(caseSketch = bad)) }
    }

    @Test fun generationTimeWithAndWithoutABumpoutOnTheJvm() {
        fun ms(sk: CaseSketch?, stats: FlatSimplify.Stats): Long { val t = System.nanoTime(); CaseMesh.build(155.48, 74.25, 10.0, sk, stats = stats); return (System.nanoTime() - t) / 1_000_000 }
        val s0 = FlatSimplify.Stats(); val s1 = FlatSimplify.Stats()
        ms(null, FlatSimplify.Stats()) // warm up
        val a = ms(null, s0); val b = ms(sketch(bump(5.0)), s1)
        println("E1 bench JVM: plain $a ms (budgetHit=${s0.budgetHit}), bump-out $b ms (budgetHit=${s1.budgetHit})")
        assertTrue(!s1.budgetHit)
    }
}
