package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.geometry.Mesh
import io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** ADR-0019: camera cut-outs tapped point by point. The shapes are made-up test inputs, not taps on a photo; nothing has been printed. */
class CutoutPolygonTest {
    private fun shape(vararg xy: Double, role: CutoutRole = CutoutRole.CAMERA) = CaseCutout.polygon(role, (0 until xy.size / 2).map { OutlinePointMm(xy[2 * it], xy[2 * it + 1]) })
    private val hexagon = CaseCutout.polygon(CutoutRole.CAMERA, (0 until 6).map { OutlinePointMm(-8 + 7 * cos(PI * it / 3 + 0.2), -3 + 7 * sin(PI * it / 3 + 0.2)) })
    // An L, 16 x 14, with one reflex corner. Not symmetric, so a mirrored opening is noticed.
    private val ell = shape(-18.0, -12.0, -2.0, -12.0, -2.0, -7.0, -12.0, -7.0, -12.0, 2.0, -18.0, 2.0)
    private val len = 60.0; private val wid = 40.0; private val thick = 6.0

    /** Material at (x, y, z)? A ray along +z counted against the triangles. */
    private fun solid(m: Mesh, x: Double, y: Double, z: Double): Boolean {
        var n = 0
        for (t in 0 until m.triangleCount) {
            val (i, j, k) = m.triangle(t); val a = m.vertex(i); val b = m.vertex(j); val c = m.vertex(k)
            val e0 = (b.x - a.x) * (y - a.y) - (b.y - a.y) * (x - a.x); val e1 = (c.x - b.x) * (y - b.y) - (c.y - b.y) * (x - b.x); val e2 = (a.x - c.x) * (y - c.y) - (a.y - c.y) * (x - c.x)
            if (!((e0 > 0 && e1 > 0 && e2 > 0) || (e0 < 0 && e1 < 0 && e2 < 0))) continue
            if ((e1 * a.z + e2 * b.z + e0 * c.z) / (e0 + e1 + e2) > z) n++
        }
        return n % 2 == 1
    }

    @Test fun convexAndConcaveShapesGiveAClosedMeshWithTheOpeningWhereItWasTapped() {
        for ((name, c) in listOf("hexagon" to hexagon, "L" to ell, "L tapped the other way round" to CaseCutout.polygon(CutoutRole.CAMERA, ell.points.reversed()))) {
            val m = CaseMesh.build(len, wid, thick, CaseSketch(5.0, listOf(c)))
            val rep = m.validate()
            assertTrue(rep.valid && rep.manifold && rep.watertight, "$name: ${rep.problems.joinToString()}")
            val xs = DoubleArray(c.points.size) { c.points[it].x }; val ys = DoubleArray(c.points.size) { c.points[it].y }
            val cx = len / 2 + CaseDesign.FIT + CaseDesign.WALL; val cy = wid / 2 + CaseDesign.FIT + CaseDesign.WALL
            // The floor is open where the tapped shape grown by the margin is, and nowhere else. Points within 0.4 mm of the edge (a
            // mesh step, and the rounding of the inward corner) are not judged.
            var open = 0; var closed = 0
            var y = -17.031847 // odd digits: a ray that runs along an edge shared by two triangles would be miscounted
            while (y < 17) {
                var x = -27.072613
                while (x < 27) {
                    val d = OutlinePlan.signedDistance(xs, ys, x, y) - CaseDesign.CUT_MARGIN
                    if (d < -0.4) { open++; assertTrue(!solid(m, cx - x, cy - y, CaseDesign.WALL / 2), "$name: floor left at picture ($x, $y)") }
                    if (d > 0.4) { closed++; assertTrue(solid(m, cx - x, cy - y, CaseDesign.WALL / 2), "$name: floor missing at picture ($x, $y)") }
                    x += 1.297153
                }
                y += 1.296731
            }
            assertTrue(open > 50 && closed > 300, "$name: $open open, $closed closed")
        }
    }

    @Test fun randomShapesAndNarrowSlitsGiveClosedMeshes() {
        val shapes = ArrayList<CaseCutout>()
        val rnd = Random(19)
        repeat(12) {
            val n = rnd.nextInt(3, 12); val cx = rnd.nextDouble(-20.0, 20.0); val cy = rnd.nextDouble(-12.0, 12.0)
            shapes += CaseCutout.polygon(CutoutRole.CAMERA, (0 until n).map { val r = rnd.nextDouble(3.0, 10.0); OutlinePointMm(cx + r * cos(2 * PI * it / n), cy + r * sin(2 * PI * it / n)) })
        }
        // A U whose slit is around the width at which the margin and the rounding close it (2 * (1 + 0.45) = 2.9 mm).
        for (w in listOf(1.0, 2.0, 2.5, 2.85, 2.95, 3.1, 3.5)) shapes += shape(-10.0, -8.0, 10.0, -8.0, 10.0, 8.0, w / 2, 8.0, w / 2, -4.0, -w / 2, -4.0, -w / 2, 8.0, -10.0, 8.0)
        var built = 0
        for (c in shapes) {
            val sk = CaseSketch(5.0, listOf(c))
            if (sk.problems(len, wid).isNotEmpty()) continue
            built++
            val rep = CaseMesh.build(len, wid, thick, sk).validate()
            assertTrue(rep.valid, "${c.points}: ${rep.problems.joinToString()}")
        }
        assertTrue(built >= 14, "$built of ${shapes.size} built")
    }

    @Test fun shapesThatCannotBeCutAreRefusedWithTheReason() {
        fun problem(c: CaseCutout): String {
            val p = CaseSketch(5.0, listOf(c)).problems(len, wid)
            assertFailsWith<ExportRefused> { CaseMesh.build(len, wid, thick, CaseSketch(5.0, listOf(c))) }
            return p.single()
        }
        assertEquals("cut-out 1 (CAMERA) crosses or touches itself (the line after point 1 and the line after point 3); tap the points in order, going round the opening once",
            problem(shape(-10.0, -10.0, 10.0, 10.0, 10.0, -10.0, -10.0, 10.0)))
        assertTrue("crosses or touches itself" in problem(shape(-10.0, -10.0, 10.0, -10.0, 10.0, 5.0, 0.0, -10.0, -10.0, 5.0)), "a corner on another line")
        assertTrue("is too small" in problem(shape(0.0, 0.0, 1.2, 0.0, 0.6, 1.0)))
        assertTrue("is too small" in problem(shape(0.0, 0.0, 5.0, 5.0, 10.0, 10.0)), "all on one line")
        assertTrue("needs at least 3 points" in problem(shape(0.0, 0.0, 5.0, 5.0)))
        assertTrue("points 2 and 3 closer than 0.5 mm" in problem(shape(0.0, 0.0, 8.0, 0.0, 8.1, 0.1, 4.0, 8.0)))
        assertTrue("points 4 and 1 closer than 0.5 mm" in problem(shape(0.0, 0.0, 8.0, 0.0, 4.0, 8.0, 0.1, 0.1)), "the first point tapped again")
        assertTrue("doubles back" in problem(shape(0.0, 0.0, 10.0, 0.0, 20.0, 0.0, 10.0, 0.05, 10.0, 8.0, 0.0, 8.0)))
        assertTrue("not a number" in problem(shape(0.0, 0.0, Double.NaN, 0.0, 4.0, 8.0)))
        assertTrue("more than 64 points" in problem(CaseCutout.polygon(CutoutRole.CAMERA, (0 until 65).map { OutlinePointMm(12 * cos(2 * PI * it / 65), 12 * sin(2 * PI * it / 65)) })))
        assertTrue("do not match its box" in problem(hexagon.copy(x0 = -20.0)))
        assertTrue("drag a box" in problem(shape(-4.0, 15.0, 4.0, 15.0, 5.0, 19.0, -5.0, 19.0, role = CutoutRole.PORT)))
        assertTrue("outside the phone" in problem(shape(40.0, 0.0, 50.0, 0.0, 45.0, 8.0)))
        assertTrue("sticks out of the phone" in problem(shape(20.0, 0.0, 34.0, 0.0, 25.0, 8.0)))
        // the shape checks do not need the phone's size
        assertTrue(CaseSketch(5.0, listOf(shape(-10.0, -10.0, 10.0, 10.0, 10.0, -10.0, -10.0, 10.0))).problems(1000.0, 1000.0, dimensionFree = true).isNotEmpty())
    }

    @Test fun aShapeThatWouldCutAPieceOfTheCaseLooseIsRefused() {
        // A ring with a mouth of the given width at the right.
        fun ring(mouth: Double) = shape(-9.0, -9.0, 9.0, -9.0, 9.0, -mouth / 2, 6.0, -mouth / 2, 6.0, -6.0, -6.0, -6.0, -6.0, 6.0, 6.0, 6.0, 6.0, mouth / 2, 9.0, mouth / 2, 9.0, 9.0, -9.0, 9.0)
        assertTrue("loose" in CutoutPolygon.problem(ring(1.5))!!)
        assertTrue("loose" in CutoutPolygon.problem(ring(2.8))!!)
        assertEquals(null, CutoutPolygon.problem(ring(3.5)))
        assertTrue(CaseMesh.build(len, wid, thick, CaseSketch(5.0, listOf(ring(3.5)))).validate().valid)
        // a narrow slit that is simply cut away leaves nothing loose
        assertEquals(null, CutoutPolygon.problem(shape(-10.0, -8.0, 10.0, -8.0, 10.0, 8.0, 0.5, 8.0, 0.5, -4.0, -0.5, -4.0, -0.5, 8.0, -10.0, 8.0)))
    }

    @Test fun theExportHoldsTheShapeInTheScriptTheStlAndThe3mf() {
        val model = modelOf(GoldenProjects.block()); val ctx = ExportContext("p", null, "0", createdWall = "2026-12-22T00:00:00Z")
        val c = shape(-8.0, -6.0, 6.0, -6.0, 6.0, 0.0, 0.0, 0.0, 0.0, 6.0, -8.0, 6.0)
        val box = shape(c.x0, c.y0, c.x1, c.y0, c.x1, c.y1, c.x0, c.y1) // its bounding box, tapped too: a dragged box goes through the older meshing, whose bevels at the outer edges differ by up to a step
        fun bundle(cut: CaseCutout) = ExportSuite.generate(model, ctx, options = ExportOptions(caseSketch = CaseSketch(6.0, listOf(cut))))
        val b = bundle(c); val asBox = bundle(box)
        assertEquals(emptyList(), b.warnings)
        assertTrue(b.exportId != asBox.exportId)
        val scad = b.files.single { it.path.endsWith("_phone_case.scad") }.bytes.decodeToString()
        assertTrue("cut_round = 0.45;  // ASSUMED" in scad && "(6 points, ESTIMATED)" in scad, scad)
        assertTrue("offset(r = -cut_round) offset(r = cut_margin + cut_round) polygon([\n        [cx - (-8), cy - (-6)],\n" in scad, scad)
        val stl = Stl.parseBinary(b.files.single { it.path.endsWith("_phone_case.stl") }.bytes)!!
        assertTrue(stl.validate().manifold)
        val stlBox = Stl.parseBinary(asBox.files.single { it.path.endsWith("_phone_case.stl") }.bytes)!!
        // The bite of the L is 6 x 6 mm. The margin moves its inner sides and the outer sides of the opening by the same 1 mm, so 6 x 6 mm
        // of the floor stay that the rectangle removes, give or take the rounded corners (under 1 square mm).
        assertEquals(6.0 * 6.0 * CaseDesign.WALL, stl.signedVolume() - stlBox.signedVolume(), 3.0)
        val model3 = b.files.single { it.path.endsWith("_phone_case.3mf") }.bytes.decodeToString()
        assertEquals(stl.triangleCount, Regex("<triangle ").findAll(model3).count(), "both files hold the one mesh")
        assertTrue("ESTIMATED, not measured" in model3)
    }

    private fun checkOnePiece(m: Mesh, what: String) {
        val rep = m.validate()
        // Not `valid`: the 32-bit numbers of an STL can leave a triangle on a straight edge without area, in a box case as well.
        assertTrue(rep.manifold && rep.watertight && rep.consistentWinding && rep.volume > 0, "$what: ${rep.problems.joinToString()}")
        assertEquals(1, CaseMesh.pieces(m), what)
    }

    /** The shapes the review of the first version found: the opening ends almost at the wall and leaves a strip of floor or wall that tapers to nothing. */
    @Test fun shapesWhoseEdgeRunsAlongTheEdgeOfThePhoneGiveOneClosedPiece() {
        val phone = CaseSketch(9.0, listOf(shape(42.84007478794882, -32.61867126904853, 72.83949384878636, -32.431973619739416, 72.70258223929301, -10.432399641791887, 60.62813555523435, 1.4926889228194842, 42.62848411873183, 1.3806703332340167)))
        assertEquals(emptyList(), phone.problems(147.6, 71.6))
        checkOnePiece(CaseMesh.build(147.6, 71.6, 8.0, phone), "five corners on a phone")
        for (c in listOf(shape(29.96, -24.61, 39.66, -24.91, 39.96, -16.91, 29.96, -16.61), shape(29.86, -24.51, 39.56, -24.81, 39.86, -16.81, 29.86, -16.51))) {
            val b = ExportSuite.generate(modelOf(GoldenProjects.block()), ExportContext("p", null, "0", createdWall = "2026-12-22T00:00:00Z"), options = ExportOptions(caseSketch = CaseSketch(3.0, listOf(c))))
            assertEquals(emptyList(), b.warnings)
            checkOnePiece(Stl.parseBinary(b.files.single { it.path.endsWith("_phone_case.stl") }.bytes)!!, "STL of ${c.points}")
            assertEquals(1, b.files.count { it.path.endsWith("_phone_case.3mf") })
        }
        // Slightly tilted quads and Ls, and a rounded shape, from 1 mm inside the edge to 1.5 mm over it.
        val rnd = Random(7)
        repeat(15) { k ->
            val a = rnd.nextDouble(-0.05, 0.05); val over = rnd.nextDouble(-1.0, 1.5); val y0 = rnd.nextDouble(-8.0, 8.0)
            val p = when (k % 3) {
                0 -> listOf(-5.0 to -4.0, 5.0 to -4.0, 5.0 to 4.0, -5.0 to 4.0)
                1 -> listOf(-5.0 to -5.0, 5.0 to -5.0, 5.0 to 0.0, 0.0 to 0.0, 0.0 to 5.0, -5.0 to 5.0)
                else -> (0 until 16).map { 5 * cos(PI * it / 8) to 5 * sin(PI * it / 8) }
            }.map { (x, y) -> x * cos(a) - y * sin(a) to x * sin(a) + y * cos(a) }
            val dx = 22 + over - p.maxOf { it.first }
            val sk = CaseSketch(5.0, listOf(CaseCutout.polygon(CutoutRole.CAMERA, p.map { OutlinePointMm(it.first + dx, it.second + y0) })))
            assertEquals(emptyList(), sk.problems(44.0, 34.0))
            checkOnePiece(CaseMesh.build(44.0, 34.0, 6.0, sk, simplify = k % 2 == 0), "${sk.cutouts}")
        }
    }

    /** Not a case at all: random inside and outside points, the worst grid there is. The mesher must close it whatever touches across a diagonal. */
    @Test fun theWellComposedGridGivesAManifoldForAnyInsideAndOutside() {
        val n = 14
        for (share in listOf(0.1, 0.35, 0.5, 0.8)) {
            val rnd = Random(3); val value = DoubleArray(n * n * n) { if (rnd.nextDouble() < share) -rnd.nextDouble() else rnd.nextDouble() }
            val f = CaseMesh.Sdf { x, y, z -> val i = x.toInt(); val j = y.toInt(); val k = z.toInt(); if (minOf(i, j, k) < 2 || maxOf(i, j, k) > n - 3) 1.0 else value[(k * n + j) * n + i] }
            val end = n - 2.0
            val rep = CaseMesh.surfaceNets(f, 0.0, 0.0, 0.0, end, end, end, 1.0, prune = false, wellComposed = true).validate()
            assertTrue(rep.manifold && rep.watertight && rep.consistentWinding, "$share: ${rep.problems.joinToString()}")
            assertTrue(!CaseMesh.surfaceNets(f, 0.0, 0.0, 0.0, end, end, end, 1.0, prune = false).validate().manifold, "$share: the plain mesher is expected to fail here, else this proves nothing")
        }
    }

    @Test fun theBlockSearchGivesTheMeshOfTheWholeGridForAShapeAtTheEdge() {
        val sk = CaseSketch(3.0, listOf(shape(12.0, -6.0, 21.7, -6.3, 22.0, 5.0, 12.0, 5.3)))
        val a = CaseMesh.build(44.0, 34.0, 4.0, sk, simplify = false); val b = CaseMesh.build(44.0, 34.0, 4.0, sk, prune = false, simplify = false)
        assertEquals(b.triangleCount, a.triangleCount)
        assertEquals(b.signedVolume(), a.signedVolume(), 1e-6)
    }

    @Test fun twoOpeningsThatLeaveAStripTooThinToHoldAreRefused() {
        val a = shape(-12.0, -9.0, 0.0, -9.0, 0.5, 3.0, -11.5, 3.0)
        fun next(gap: Double) = shape(gap, -9.0, 12.0, -9.0, 12.0, 3.0, gap + 0.5, 3.0) // its left side runs along the right side of a
        fun problems(vararg c: CaseCutout) = CaseSketch(6.0, c.toList()).problems(80.12, 50.02)
        val said = "cut-outs 1 and 2 (CAMERA) overlap or leave a strip of case thinner than 0.9 mm between them: tap one shape round both, or move them apart"
        assertEquals(listOf(said), problems(a, next(2.1)), "the pair from the review")
        assertEquals(listOf(said), problems(a, next(2.85)))
        assertEquals(listOf(said), problems(a, shape(-8.0, -5.0, -4.0, -5.0, -4.0, -2.0)), "one inside the other")
        assertEquals(listOf(said), problems(a, CaseCutout(CutoutRole.CAMERA, 2.5, -9.0, 9.0, 3.0)), "a box next to a shape")
        assertEquals(listOf(said), CaseSketch(6.0, listOf(a, next(2.1))).problems(1000.0, 1000.0, dimensionFree = true), "the save refuses it as well")
        val apart = CaseSketch(6.0, listOf(a, next(2.95)))
        assertEquals(emptyList(), apart.problems(80.12, 50.02))
        checkOnePiece(CaseMesh.build(80.12, 50.02, 6.0, apart), "a strip just wide enough")
        // Two boxes were never looked at, and what they export must stay the same.
        assertEquals(emptyList(), problems(CaseCutout(CutoutRole.CAMERA, -12.0, -9.0, 0.0, 3.0), CaseCutout(CutoutRole.CAMERA, 2.1, -9.0, 12.0, 3.0)))
    }

    @Test fun openingsThatTogetherCutThePieceAtTheEdgeLooseAreReported() {
        // The shape takes the foot of the wall away along the whole edge; the two buttons take the wall away on both sides of its middle.
        val over = shape(-14.0, 8.0, 14.0, 8.0, 14.0, 21.5, -14.0, 21.5)
        fun button(x0: Double, x1: Double) = CaseCutout(CutoutRole.BUTTON, x0, 18.0, x1, 20.0)
        val loose = CaseSketch(5.0, listOf(over, button(-10.0, -5.0), button(5.0, 10.0)))
        assertEquals(emptyList(), loose.problems(len, wid), "it depends on the phone's size, so it is not one of the problems that refuse a whole export")
        assertTrue("cut a piece of the case loose" in loose.looseProblem(len, wid)!!)
        val m = CaseMesh.build(len, wid, thick, loose)
        assertEquals(2, CaseMesh.pieces(m))
        assertTrue("2 separate pieces" in polygonCaseMeshProblem(m)!!)
        // A C open to the edge, with a button over its mouth.
        val c = shape(-10.0, 5.0, 10.0, 5.0, 10.0, 21.5, 6.0, 21.5, 6.0, 9.0, -6.0, 9.0, -6.0, 21.5, -10.0, 21.5)
        assertTrue(CaseSketch(5.0, listOf(c, button(-5.5, 5.5))).looseProblem(len, wid) != null)
        // Fine: one button, a short button, no button, the shape inside the edge.
        for (ok in listOf(listOf(over, button(-10.0, -5.0)), listOf(c, button(-1.0, 1.0)), listOf(c), listOf(shape(-14.0, 5.0, 14.0, 5.0, 14.0, 17.0, -14.0, 17.0), button(-10.0, -5.0), button(5.0, 10.0)))) {
            val sk = CaseSketch(5.0, ok)
            assertEquals(null, sk.looseProblem(len, wid), "$ok")
            checkOnePiece(CaseMesh.build(len, wid, thick, sk), "$ok")
        }
    }

    @Test fun onlyCrumbsAreLeftOutNotAThickPiece() {
        fun box(x: Double, w: Double, first: Int): Pair<DoubleArray, IntArray> {
            val v = DoubleArray(24) { val q = it / 3; when (it % 3) { 0 -> x + (q and 1) * w; 1 -> (q shr 1 and 1) * 5.0; else -> (q shr 2) * 5.0 } }
            val t = intArrayOf(0, 2, 3, 0, 3, 1, 4, 5, 7, 4, 7, 6, 0, 1, 5, 0, 5, 4, 2, 6, 7, 2, 7, 3, 0, 4, 6, 0, 6, 2, 1, 3, 7, 1, 7, 5)
            return v to IntArray(t.size) { t[it] + first }
        }
        fun mesh(vararg xw: Pair<Double, Double>): Mesh { val p = xw.mapIndexed { i, (x, w) -> box(x, w, 8 * i) }; return Mesh(p.fold(DoubleArray(0)) { a, b -> a + b.first }, p.fold(IntArray(0)) { a, b -> a + b.second }) }
        val m = mesh(0.0 to 0.1, 10.0 to 20.0, 40.0 to 2.0)
        assertTrue(m.validate().valid)
        val kept = CaseMesh.dropSlivers(m, 0.45)
        assertTrue(kept.validate().valid)
        assertEquals(2, CaseMesh.pieces(kept))
        assertEquals(500.0 + 50.0, kept.signedVolume(), 1e-6)
        val one = mesh(0.0 to 20.0)
        assertTrue(CaseMesh.dropSlivers(one, 0.45) === one)
    }

    @Test fun aMeshThatIsNotClosedIsReportedAndABoxKeepsItsText() {
        val open = Mesh(doubleArrayOf(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0), intArrayOf(0, 1, 2))
        assertTrue("were not written" in polygonCaseMeshProblem(open)!!)
        assertEquals(null, polygonCaseMeshProblem(CaseMesh.build(len, wid, thick)))
        // the export id is hashed from this text
        assertEquals("CaseCutout(role=CAMERA, x0=1.0, y0=2.0, x1=3.0, y1=4.0)", CaseCutout(CutoutRole.CAMERA, 1.0, 2.0, 3.0, 4.0).toString())
    }

    @Test fun aCaseAroundATappedOutlineRefusesAShapeInsteadOfCuttingItsBox() {
        fun r(id: String, mm: Double) = CaseReading(id, mm, io.github.bearyjd.metrologie.core.model.Confirmation.CONFIRMED_BY_USER, io.github.bearyjd.metrologie.core.model.ValueSource.INSTRUMENT)
        val o = CaseOutline(listOf(OutlinePointMm(-30.0, -20.0), OutlinePointMm(30.0, -20.0), OutlinePointMm(30.0, 20.0), OutlinePointMm(-30.0, 20.0)), r("h", 8.0), listOf(r("l", 60.0)))
        assertTrue("not built in a case around a tapped outline" in o.problems(listOf(hexagon)).single())
    }
}
