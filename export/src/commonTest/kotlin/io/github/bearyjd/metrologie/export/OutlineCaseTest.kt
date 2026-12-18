package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.geometry.Mesh
import io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * ADR-0018 step F3: a case around a polygon outline. All outlines here are made-up test inputs, not tapped photos and not
 * measured objects. Nothing has been printed and no fit is claimed.
 */
class OutlineCaseTest {
    private val fit = CaseDesign.FIT; private val wall = CaseDesign.WALL; private val clear = CaseDesign.BUMP_CLEARANCE
    private fun sha(b: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun reading(id: String, mm: Double, c: Confirmation = Confirmation.CONFIRMED_BY_USER, s: ValueSource = ValueSource.INSTRUMENT) = CaseReading(id, mm, c, s)
    private val scale = listOf(reading("m-len", 60.0))
    private fun outline(vararg xy: Double, h: Double = 8.0) =
        CaseOutline((0 until xy.size / 2).map { OutlinePointMm(xy[2 * it], xy[2 * it + 1]) }, reading("m-h", h), scale, "test outline")
    private fun rect(l: Double, w: Double, h: Double = 8.0) = outline(-l / 2, -w / 2, l / 2, -w / 2, l / 2, w / 2, -l / 2, w / 2, h = h)

    // An L: 60 x 40 with a 30 x 20 bite out of the corner at picture (+x, +y). One reflex corner at (0, 0).
    private val ell = outline(-30.0, -20.0, 30.0, -20.0, 30.0, 0.0, 0.0, 0.0, 0.0, 20.0, -30.0, 20.0)
    private val pentagon = CaseOutline((0 until 5).map { OutlinePointMm(25 * cos(2 * PI * it / 5 + 0.3), 25 * sin(2 * PI * it / 5 + 0.3)) }, reading("m-h", 6.0), scale)
    // Ten sides, about the size of a phone: a rectangle with two tapped points on each corner and two more on the long sides.
    private val tenSided = outline(-70.0, -37.0, 0.0, -37.5, 70.0, -37.0, 77.0, -30.0, 77.0, 30.0, 70.0, 37.0, 0.0, 37.5, -70.0, 37.0, -77.0, 30.0, -77.0, 30.0 - 60.0, h = 10.0)

    /** Case coordinates of a picture point for [o] (both axes negated, outer bounding box at the origin), as [OutlinePlan] places it. */
    private fun toCase(o: CaseOutline, x: Double, y: Double) = Pair(o.vertices.maxOf { it.x } + fit + wall - x, o.vertices.maxOf { it.y } + fit + wall - y)

    // Ray along -y from (x, y, z): an odd number of crossings means the point is inside material.
    private fun insideMaterial(m: Mesh, x: Double, y: Double, z: Double): Boolean {
        var n = 0
        for (t in 0 until m.triangleCount) {
            val (a, b, c) = m.triangle(t).let { Triple(m.vertex(it.first), m.vertex(it.second), m.vertex(it.third)) }
            fun e(p: io.github.bearyjd.metrologie.geometry.Vec3, q: io.github.bearyjd.metrologie.geometry.Vec3) = (q.x - p.x) * (z - p.z) - (q.z - p.z) * (x - p.x)
            val e0 = e(a, b); val e1 = e(b, c); val e2 = e(c, a)
            if (!((e0 >= 0 && e1 >= 0 && e2 >= 0) || (e0 <= 0 && e1 <= 0 && e2 <= 0))) continue
            val area = e0 + e1 + e2
            if (area == 0.0) continue
            if ((e1 * a.y + e2 * b.y + e0 * c.y) / area < y) n++
        }
        return n % 2 == 1
    }

    private fun sd(o: CaseOutline, x: Double, y: Double): Double {
        val xs = DoubleArray(o.vertices.size) { o.vertices[it].x }; val ys = DoubleArray(o.vertices.size) { o.vertices[it].y }
        return OutlinePlan.signedDistance(xs, ys, x, y)
    }

    @Test fun withNoOutlineEveryOutputIsByteIdenticalToMainBeforeOutlinesExisted() {
        // SHA-256 taken on main at 023f01e (before this change), same inputs, STL header "x".
        val cuts = listOf(CaseCutout(CutoutRole.CAMERA, -45.0, -25.0, -20.0, -5.0), CaseCutout(CutoutRole.BUTTON, 58.0, -10.0, 60.0, 5.0))
        val bump = listOf(CaseBumpout(BumpoutKind.EDGE, -5.0, 30.0, 5.0, 35.0, 4.0))
        assertEquals("a84a335581cc587ae9544b7a82d372e4f5489107060e1f68592da7469edfc3b8", sha(Stl.binary(CaseMesh.build(120.0, 70.0, 8.0), "x")))
        assertEquals("ef7f134928e6cae86dc4bddc6f176148abf7c6b811eb23b83d254539ca91ea32", sha(Stl.binary(CaseMesh.build(120.0, 70.0, 8.0, CaseSketch(9.0, cuts)), "x")))
        assertEquals("ea333cbb87714a7f7d1eefd30f396b5b9730738ba880dd1071dc75f6650eed40", sha(Stl.binary(CaseMesh.build(120.0, 70.0, 8.0, CaseSketch(9.0, cuts, bump)), "x")))
        assertEquals("03a793440834a3b2b379a8af9b502664b35869371a5dc655e3f662d3fb82b99f", sha(Stl.binary(CaseMesh.build(120.0, 70.0, 8.0, CaseSketch(0.0, emptyList())), "x")))
        val model = modelOf(GoldenProjects.block())
        val sk = CaseSketch(9.0, listOf(CaseCutout(CutoutRole.CAMERA, -10.0, -8.0, -4.0, -2.0)), listOf(CaseBumpout(BumpoutKind.EDGE, -5.0, 20.0, 5.0, 25.0, 4.5)))
        assertEquals("746909846b6bbafb3a051bc4f85d2aa56605ffe0910d0ab3014048b619c68b1b", sha(Scripts.phoneCaseOpenScad(model)!!.encodeToByteArray()))
        assertEquals("5908ca8f01d0aa3f4309124b2907e94b4cfe2a0383ce0490d2525bd0a3b44076", sha(Scripts.phoneCaseOpenScad(model, sk)!!.encodeToByteArray()))
        // The whole bundle, export.json included (it lists the hash of every other file), and the export id.
        val ctx = ExportContext("p", null, "0", createdWall = "2026-12-18T00:00:00Z")
        val plain = ExportSuite.generate(model, ctx)
        assertEquals("ex-327581625ab2", plain.exportId)
        assertEquals("57cef17d7e3cddb78c28953b3f7c32b69cd462ea88ca490ace285b385e65c539", plain.file("export.json").sha256)
        val sketched = ExportSuite.generate(model, ctx, options = ExportOptions(caseSketch = sk))
        assertEquals("ex-e13bd27d7397", sketched.exportId)
        assertEquals("fcce0cf0ec050e1b37898fd1501c8aae115739fb17f8e8651981358caef5a621", sketched.file("export.json").sha256)
        assertEquals("phone case, units mm, ASSUMED fit and wall, not verified on a print", caseStlHeaderText(false))
        assertEquals("BUMP-OUT ESTIMATED, margin ASSUMED; phone case mm; not print-verified", caseStlHeaderText(false, true))
        assertEquals("PARTLY SIMPLIFIED (time budget hit), ASSUMED fit, not print-verified", caseStlHeaderText(true))
        assertEquals("PARTLY SIMPLIFIED; BUMP-OUT ESTIMATED, margin ASSUMED; not print-verified", caseStlHeaderText(true, true))
    }

    @Test fun signedDistanceToAPolygonIsExact() {
        val xs = doubleArrayOf(0.0, 10.0, 10.0, 0.0); val ys = doubleArrayOf(0.0, 0.0, 6.0, 6.0)
        assertEquals(-3.0, OutlinePlan.signedDistance(xs, ys, 5.0, 3.0), 1e-12)
        assertEquals(2.0, OutlinePlan.signedDistance(xs, ys, 12.0, 3.0), 1e-12)
        assertEquals(5.0, OutlinePlan.signedDistance(xs, ys, 13.0, 10.0), 1e-12) // corner: 3-4-5
        // the same in either direction of travel
        assertEquals(-3.0, OutlinePlan.signedDistance(xs.reversedArray(), ys.reversedArray(), 5.0, 3.0), 1e-12)
        // the L: in the bite the nearest edge is 3 mm away; past a convex corner the nearest point is the corner itself
        assertEquals(3.0, sd(ell, 3.0, 4.0), 1e-12)
        assertEquals(5.0, sd(ell, 33.0, -24.0), 1e-12)
        assertEquals(-10.0, sd(ell, -15.0, -10.0), 1e-12)
    }

    @Test fun anLShapeAndAPentagonGiveClosedManifoldMeshesWhoseCavityHoldsThePolygonGrownByTheFit() {
        for ((name, o) in listOf("L" to ell, "pentagon" to pentagon)) {
            val m = CaseMesh.buildOutline(o)
            val rep = m.validate()
            assertTrue(rep.valid && rep.manifold && rep.watertight, "$name: ${rep.problems.joinToString()}")
            val raw = CaseMesh.buildOutline(o, simplify = false)
            assertTrue(raw.validate().valid, "$name raw: ${raw.validate().problems.joinToString()}")
            assertEquals(raw.signedVolume(), m.signedVolume(), 1e-4 * raw.signedVolume(), "$name: simplifying only removes vertices in regions flat to 0.001 mm")
            val h = o.height!!.valueMm; val zMid = wall + fit + h / 2
            val minX = o.vertices.minOf { it.x }; val maxX = o.vertices.maxOf { it.x }; val minY = o.vertices.minOf { it.y }; val maxY = o.vertices.maxOf { it.y }
            // Probe a 1.5 mm lattice. Tolerance: the mesh follows the field to about one 0.3 mm step, so points within 0.35 mm of a wall face are not judged.
            val tol = 0.35
            var cavity = 0; var solid = 0
            var y = minY - 4.03
            while (y < maxY + 4.1) {
                var x = minX - 4.07
                while (x < maxX + 4.1) {
                    val d = sd(o, x, y)
                    val (cx, cy) = toCase(o, x, y)
                    // the object polygon grown by the fit is empty over the whole object height
                    if (d < fit - tol) { cavity++; for (z in listOf(wall + tol, zMid, wall + 2 * fit + h - tol)) assertTrue(!insideMaterial(m, cx, cy, z), "$name: material in the cavity at picture ($x, $y), z $z, sd $d") }
                    // the wall is solid between the grown polygon and the outer shape, and the floor is solid under the object
                    if (d > fit + tol && d < fit + wall - tol) { solid++; assertTrue(insideMaterial(m, cx, cy, zMid), "$name: no wall at picture ($x, $y), sd $d") }
                    if (d < fit + wall - tol) assertTrue(insideMaterial(m, cx, cy, wall / 2), "$name: no floor at picture ($x, $y)")
                    if (d > fit + wall + tol) assertTrue(!insideMaterial(m, cx, cy, zMid), "$name: material outside the case at picture ($x, $y), sd $d")
                    // the lip rim covers the object's edge and the top is open further in
                    val zLip = wall + h + 2 * fit + CaseDesign.LIP_T / 2
                    if (d > -(CaseDesign.LIP - fit) + tol && d < fit + wall - tol) assertTrue(insideMaterial(m, cx, cy, zLip), "$name: no lip at picture ($x, $y), sd $d")
                    if (d < -(CaseDesign.LIP - fit) - tol) assertTrue(!insideMaterial(m, cx, cy, zLip), "$name: top not open at picture ($x, $y), sd $d")
                    x += 1.5
                }
                y += 1.5
            }
            assertTrue(cavity > 250 && solid > 25, "$name: probes $cavity cavity, $solid wall")
        }
    }

    @Test fun theBoundingBoxIsTheOutlineGrownByFitAndWallWithItsCornerAtTheOrigin() {
        for (o in listOf(ell, pentagon, tenSided)) {
            val b = CaseMesh.buildOutline(o).bounds()
            val sx = o.vertices.maxOf { it.x } - o.vertices.minOf { it.x }; val sy = o.vertices.maxOf { it.y } - o.vertices.minOf { it.y }
            // 0.05 mm, as for the box: flat faces come out of the linear interpolation almost exactly
            assertEquals(0.0, b.min.x, 0.05); assertEquals(0.0, b.min.y, 0.05); assertEquals(0.0, b.min.z, 0.05)
            assertEquals(sx + 2 * (fit + wall), b.max.x, 0.05); assertEquals(sy + 2 * (fit + wall), b.max.y, 0.05)
            assertEquals(wall + o.height!!.valueMm + 2 * fit + CaseDesign.LIP_T, b.max.z, 0.05)
        }
        // A pentagon's corners are rounded by the offset, so its box is the grown polygon's, not the corners moved out along the diagonal.
        val p = CaseMesh.buildOutline(pentagon).bounds()
        assertTrue(p.max.x - p.min.x < pentagon.vertices.maxOf { it.x } - pentagon.vertices.minOf { it.x } + 2 * (fit + wall) + 0.05)
    }

    @Test fun aRectangleGivenAsAnOutlineMatchesTheBoxPathWithinTheStatedTolerance() {
        // The box path with corner radius 0 is the same shape up to its 0.01 mm minimum radius on the top opening's corners.
        // Stated tolerance: bounding box within 0.02 mm per face, volume within 0.1 %, and every vertex of either raw mesh has a vertex
        // of the other within one mesh step (0.3 mm). Not tighter: both are sampled on the same 0.3 mm grid and some faces lie exactly on
        // grid points, where the last bit of the two distance formulas decides which cell gets the vertex.
        val cuts = listOf(CaseCutout(CutoutRole.CAMERA, -45.0, -25.0, -20.0, -5.0), CaseCutout(CutoutRole.BUTTON, 58.0, -10.0, 60.0, 5.0), CaseCutout(CutoutRole.PORT, -8.0, 33.0, -2.0, 35.0))
        val bump = listOf(CaseBumpout(BumpoutKind.EDGE, 10.0, 30.0, 20.0, 35.0, 4.0))
        for ((c, b) in listOf(emptyList<CaseCutout>() to emptyList<CaseBumpout>(), cuts to bump)) {
            val box = CaseMesh.build(120.0, 70.0, 8.0, CaseSketch(0.0, c, b), simplify = false)
            val poly = CaseMesh.buildOutline(rect(120.0, 70.0), c, b, simplify = false)
            assertTrue(poly.validate().valid, poly.validate().problems.joinToString())
            val a = box.bounds(); val p = poly.bounds()
            for ((u, v) in listOf(a.min.x to p.min.x, a.max.x to p.max.x, a.min.y to p.min.y, a.max.y to p.max.y, a.min.z to p.min.z, a.max.z to p.max.z)) assertEquals(u, v, 0.02)
            assertEquals(box.signedVolume(), poly.signedVolume(), 1e-3 * box.signedVolume())
            val there = maxNearestVertexDistance(box, poly); val back = maxNearestVertexDistance(poly, box)
            assertTrue(there < 0.3 && back < 0.3, "$there / $back")
        }
        // A rectangle tapped the other way round, or starting at another corner, is the same case.
        val turned = outline(-60.0, 35.0, 60.0, 35.0, 60.0, -35.0, -60.0, -35.0)
        assertEquals(CaseMesh.buildOutline(rect(120.0, 70.0), simplify = false).signedVolume(), CaseMesh.buildOutline(turned, simplify = false).signedVolume(), 1e-6)
    }

    /** Largest distance from a vertex of [a] to the nearest vertex of [b], by a hash grid of 0.5 mm cells. */
    private fun maxNearestVertexDistance(a: Mesh, b: Mesh): Double {
        val cell = 0.5
        fun key(i: Int, j: Int, k: Int) = (i.toLong() and 0x1fffff) or ((j.toLong() and 0x1fffff) shl 21) or ((k.toLong() and 0x1fffff) shl 42)
        val grid = HashMap<Long, ArrayList<Int>>()
        for (v in 0 until b.vertexCount) { val q = b.vertex(v); grid.getOrPut(key((q.x / cell).toInt() + 1000, (q.y / cell).toInt() + 1000, (q.z / cell).toInt() + 1000)) { ArrayList() }.add(v) }
        var worst = 0.0
        for (v in 0 until a.vertexCount) {
            val q = a.vertex(v); val i = (q.x / cell).toInt() + 1000; val j = (q.y / cell).toInt() + 1000; val k = (q.z / cell).toInt() + 1000
            var best = Double.MAX_VALUE
            for (di in -1..1) for (dj in -1..1) for (dk in -1..1) grid[key(i + di, j + dj, k + dk)]?.forEach { w -> best = minOf(best, (b.vertex(w) - q).length) }
            worst = maxOf(worst, best)
        }
        return worst
    }

    @Test fun aCameraOpeningGoesThroughTheFloorOfAnyOutline() {
        val cam = CaseCutout(CutoutRole.CAMERA, -25.0, -15.0, -15.0, -8.0)
        val plain = CaseMesh.buildOutline(ell); val m = CaseMesh.buildOutline(ell, listOf(cam))
        assertTrue(m.validate().valid, m.validate().problems.joinToString())
        val (cx, cy) = toCase(ell, -20.0, -11.5)
        assertTrue(insideMaterial(plain, cx, cy, wall / 2) && !insideMaterial(m, cx, cy, wall / 2), "the floor is open under the camera")
        val (ex, ey) = toCase(ell, -25.0 - CaseDesign.CUT_MARGIN - 0.5, -11.5)
        assertTrue(insideMaterial(m, ex, ey, wall / 2), "the floor is kept beside the opening and its ASSUMED margin")
    }

    @Test fun aSideCutOutAndABumpOutSitOnTheNearestEdgeSquareToIt() {
        // A right triangle with a slanted edge from picture (40, -20) to (-40, 20); the features sit at its middle.
        val tri = outline(-40.0, -20.0, 40.0, -20.0, -40.0, 20.0)
        val plain = CaseMesh.buildOutline(tri)
        val t = doubleArrayOf(-2.0, 1.0).let { val l = kotlin.math.hypot(it[0], it[1]); doubleArrayOf(it[0] / l, it[1] / l) } // along the edge, picture axes
        val n = doubleArrayOf(1.0, 2.0).let { val l = kotlin.math.hypot(it[0], it[1]); doubleArrayOf(it[0] / l, it[1] / l) } // out of the object, picture axes
        fun at(s: Double, d: Double) = toCase(tri, s * t[0] + d * n[0], s * t[1] + d * n[1]) // s along the edge from its middle, d out of the object
        val zMid = wall + fit + 4.0

        val port = CaseCutout(CutoutRole.PORT, -4.0, -3.0, 2.0, 1.0) // centre (-1, -1): nearest edge is the slanted one
        val cut = CaseMesh.buildOutline(tri, listOf(port))
        assertTrue(cut.validate().valid, cut.validate().problems.joinToString())
        assertTrue(cut.signedVolume() < plain.signedVolume())
        val (wx, wy) = at(0.0, fit + wall / 2)
        assertTrue(insideMaterial(plain, wx, wy, zMid) && !insideMaterial(cut, wx, wy, zMid), "the slanted wall is open at the cut-out")
        val (fx, fy) = at(0.0, fit + wall / 2)
        assertTrue(insideMaterial(cut, fx, fy, wall / 2), "the floor under the notch is kept")
        val (sx, sy) = at(12.0, fit + wall / 2)
        assertTrue(insideMaterial(cut, sx, sy, zMid), "the wall further along the edge is kept")
        // the other two walls are untouched
        val b = cut.bounds(); val pb = plain.bounds()
        assertEquals(pb.max.x, b.max.x, 0.05); assertEquals(pb.max.y, b.max.y, 0.05); assertEquals(pb.min.x, b.min.x, 0.05); assertEquals(pb.min.y, b.min.y, 0.05)

        val p = 4.0
        val bump = CaseBumpout(BumpoutKind.EDGE, -3.0, -3.0, 2.0, 2.0, p)
        val m = CaseMesh.buildOutline(tri, bumpouts = listOf(bump))
        assertTrue(m.validate().valid, m.validate().problems.joinToString())
        assertTrue(m.signedVolume() > plain.signedVolume())
        // the pocket reaches protrusion + clearance past the object's edge, square to the edge; then comes one wall of material; then nothing
        for (d in listOf(fit + 0.5, p / 2, p + clear - 0.3)) { val (x, y) = at(0.0, d); assertTrue(!insideMaterial(m, x, y, zMid), "pocket at $d mm out") }
        at(0.0, p + clear + fit + wall / 2).let { (x, y) -> assertTrue(insideMaterial(m, x, y, zMid), "end wall of the bulge") }
        at(0.0, p + clear + fit + wall + 0.5).let { (x, y) -> assertTrue(!insideMaterial(m, x, y, zMid), "nothing past the bulge") }
        at(0.0, p + clear + fit + wall + 0.5).let { (x, y) -> assertTrue(!insideMaterial(plain, x, y, zMid)) }
        at(20.0, fit + wall + 1.0).let { (x, y) -> assertTrue(!insideMaterial(m, x, y, zMid), "no bulge further along the edge") }
    }

    @Test fun theGridCoversABulgeThatStandsOutOfTheBoundingBox() {
        // On a rectangle the bulge leaves the outer box: the mesh must still be closed and reach exactly protrusion + clearance out.
        val plain = CaseMesh.buildOutline(rect(60.0, 40.0)).bounds()
        val m = CaseMesh.buildOutline(rect(60.0, 40.0), bumpouts = listOf(CaseBumpout(BumpoutKind.EDGE, -5.0, 15.0, 5.0, 20.0, 6.0)))
        assertTrue(m.validate().valid, m.validate().problems.joinToString())
        assertEquals(plain.min.y - (6.0 + clear), m.bounds().min.y, 0.05)
        assertEquals(plain.max.y, m.bounds().max.y, 0.05); assertEquals(plain.min.x, m.bounds().min.x, 0.05); assertEquals(plain.max.x, m.bounds().max.x, 0.05)
    }

    @Test fun prunedAndFullSamplingAgreeOnAnOutline() {
        val cuts = listOf(CaseCutout(CutoutRole.CAMERA, -25.0, -15.0, -15.0, -8.0))
        val a = CaseMesh.buildOutline(ell, cuts, stepMm = 0.5, simplify = false)
        val b = CaseMesh.buildOutline(ell, cuts, stepMm = 0.5, prune = false, simplify = false)
        assertEquals(b.vertices.size, a.vertices.size); assertEquals(b.triangles.size, a.triangles.size)
    }

    @Test fun readingsThatAreMissingOrNotConfirmedRefuseWithPlainMessages() {
        val pts = ell.vertices
        fun one(o: CaseOutline) = o.problems().also { assertTrue(it.isNotEmpty(), "expected a refusal") }.joinToString(" | ")
        assertTrue(ell.problems().isEmpty(), ell.problems().joinToString())
        assertTrue("height is missing" in one(CaseOutline(pts, null, scale)))
        assertTrue("no size yet" in one(CaseOutline(pts, reading("m-h", 8.0), emptyList())))
        // proposed, rejected, from vision, from a template default, typed as an assumption: none may size the case
        for (bad in listOf(reading("r", 8.0, Confirmation.PROPOSED), reading("r", 8.0, Confirmation.REJECTED), reading("r", 8.0, s = ValueSource.VISION), reading("r", 8.0, s = ValueSource.TEMPLATE_DEFAULT), reading("r", 8.0, s = ValueSource.USER_ASSUMPTION), reading("r", Double.NaN), reading("r", -1.0))) {
            assertTrue("height (reading r) is not a confirmed caliper reading" in one(CaseOutline(pts, bad, scale)), "$bad")
            assertTrue("reading r, which sets the outline's size, is not a confirmed caliper reading" in one(CaseOutline(pts, reading("m-h", 8.0), listOf(scale[0], bad))), "$bad")
            assertFailsWith<ExportRefused> { CaseMesh.buildOutline(CaseOutline(pts, bad, scale)) }
        }
        assertTrue(CaseOutline(pts, reading("m-h", 8.0, Confirmation.AUTO_ACCEPTED, ValueSource.MANUAL_ENTRY), scale).problems().isEmpty())
        assertTrue("between 1 and 100 mm" in one(CaseOutline(pts, reading("m-h", 0.4), scale)))
        assertTrue("between 1 and 100 mm" in one(CaseOutline(pts, reading("m-h", 250.0), scale)))
    }

    @Test fun badOutlinesRefuseWithPlainMessages() {
        fun one(o: CaseOutline) = o.problems().also { assertEquals(1, it.size, it.joinToString(" | ")) }.single()
        assertTrue("at least 3 points" in one(outline(0.0, 0.0, 30.0, 0.0)))
        assertTrue("more than 64 points" in one(CaseOutline((0 until 65).map { OutlinePointMm(40 * cos(2 * PI * it / 65), 40 * sin(2 * PI * it / 65)) }, reading("m-h", 8.0), scale)))
        assertTrue("not a number" in one(outline(0.0, 0.0, 30.0, Double.NaN, 30.0, 30.0)))
        assertTrue("closer than 0.5 mm" in one(outline(0.0, 0.0, 30.0, 0.0, 30.0, 0.2, 30.0, 30.0)))
        assertTrue("lie on one line" in one(outline(0.0, 0.0, 30.0, 0.0, 60.0, 0.0)))
        assertTrue("crosses or touches itself" in one(outline(0.0, 0.0, 30.0, 30.0, 30.0, 0.0, 0.0, 30.0))) // a bow-tie
        assertTrue("crosses or touches itself" in one(outline(0.0, 0.0, 40.0, 0.0, 40.0, 30.0, 20.0, 0.0, 0.0, 30.0))) // a corner resting on an edge
        assertTrue("doubles back" in one(outline(0.0, 0.0, 40.0, 0.0, 10.0, 0.1, 40.0, 30.0, 0.0, 30.0)))
        assertTrue("too small" in one(outline(0.0, 0.0, 30.0, 0.0, 30.0, 3.0, 0.0, 3.0)))
        assertTrue("larger than 250 mm" in one(outline(0.0, 0.0, 600.0, 0.0, 600.0, 300.0, 0.0, 300.0))) // centimetres for millimetres
        assertTrue("too large to build on the device" in one(outline(0.0, 0.0, 240.0, 0.0, 240.0, 240.0, 0.0, 240.0, h = 90.0)))
        for (bad in listOf(outline(0.0, 0.0, 30.0, 0.0), outline(0.0, 0.0, 30.0, 30.0, 30.0, 0.0, 0.0, 30.0))) {
            assertFailsWith<ExportRefused> { CaseMesh.buildOutline(bad) }
            assertFailsWith<ExportRefused> { Scripts.outlineCaseOpenScad(modelOf(GoldenProjects.block()), bad) }
        }
        assertFailsWith<IllegalArgumentException> { CaseMesh.buildOutline(ell, stepMm = 0.01) }
    }

    @Test fun featuresOutsideOrUnsafeAreRefusedWithPlainMessages() {
        fun cut(role: CutoutRole, x0: Double, y0: Double, x1: Double, y1: Double) = ell.problems(listOf(CaseCutout(role, x0, y0, x1, y1)))
        fun bump(x0: Double, y0: Double, x1: Double, y1: Double, p: Double = 4.0, kind: BumpoutKind = BumpoutKind.EDGE) = ell.problems(bumpouts = listOf(CaseBumpout(kind, x0, y0, x1, y1, p)))
        assertTrue(cut(CutoutRole.CAMERA, -25.0, -15.0, -15.0, -8.0).isEmpty())
        // the bite of the L is outside the object although it is inside the bounding box
        assertTrue(cut(CutoutRole.CAMERA, 10.0, 5.0, 20.0, 15.0).single().contains("centred outside the outline"))
        assertTrue(cut(CutoutRole.CAMERA, -29.0, -19.0, -28.8, -15.0).single().contains("smaller than"))
        assertTrue(cut(CutoutRole.CAMERA, -8.0, -5.0, 4.0, 8.0).single().contains("sticks out of the outline by more than"))
        assertTrue(cut(CutoutRole.CAMERA, Double.NaN, -5.0, 4.0, 8.0).single().contains("not a number"))
        assertTrue(ell.problems(List(13) { CaseCutout(CutoutRole.CAMERA, -25.0, -15.0, -15.0, -8.0) }).any { it.contains("more than 12 cut-outs") })
        // a button on the long straight edge (picture y = -20) is fine; at the corner it would run past the edge's end
        assertTrue(cut(CutoutRole.BUTTON, -5.0, -20.0, 5.0, -18.0).isEmpty())
        assertTrue(cut(CutoutRole.BUTTON, 24.0, -20.0, 30.0, -18.0).single().contains("runs past the end of the straight edge"))
        // on the inner edge of the L (picture x = 0, y 0..20), with its margin 1.5 mm from the wall across the reflex corner: the notch would cut that wall
        assertTrue(cut(CutoutRole.PORT, -2.0, 2.5, 0.0, 8.0).single().contains("too close to another wall"))
        assertTrue(cut(CutoutRole.PORT, -2.0, 8.0, 0.0, 14.0).isEmpty())
        assertFailsWith<ExportRefused> { CaseMesh.buildOutline(ell, listOf(CaseCutout(CutoutRole.PORT, -2.0, 2.5, 0.0, 8.0))) }

        assertTrue(bump(-25.0, 15.0, -15.0, 20.0).isEmpty())
        assertTrue(bump(-25.0, 15.0, -15.0, 20.0, kind = BumpoutKind.BACK).single().contains("not built yet"))
        assertTrue(bump(-25.0, 15.0, -15.0, 20.0, p = 99.0).single().contains("between 0.5 and 20 mm"))
        assertTrue(bump(-25.0, 15.0, -15.0, 20.0, p = Double.NaN).single().contains("not a number"))
        assertTrue(bump(10.0, 5.0, 20.0, 15.0).single().contains("centred outside the outline"))
        assertTrue(bump(-20.0, -12.0, -10.0, -4.0).single().contains("not at an edge of the outline"))
        assertTrue(bump(-30.0, 15.0, -24.0, 20.0).single().contains("runs past the end of the straight edge"))
        // on the inner edge of the L the bulge would run into the wall across the corner
        assertTrue(bump(-3.0, 3.5, 0.0, 9.0).single().contains("too close to another wall"))
        assertTrue(ell.problems(bumpouts = List(2) { CaseBumpout(BumpoutKind.EDGE, -25.0, 15.0, -15.0, 20.0, 4.0) }).any { it.contains("more than 1 bump-out") })
        assertTrue(ell.problems(listOf(CaseCutout(CutoutRole.PORT, -22.0, 17.0, -18.0, 20.0)), listOf(CaseBumpout(BumpoutKind.EDGE, -25.0, 15.0, -15.0, 20.0, 4.0))).any { it.contains("overlaps cut-out 1") })
    }

    @Test fun theStlHeaderPutsTheOutlineNoteFirstWithinTheEightyBytes() {
        val mesh = Mesh(doubleArrayOf(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0), intArrayOf(0, 1, 2))
        for (hit in listOf(true, false)) for (bump in listOf(true, false)) {
            val text = caseStlHeaderText(hit, bump, outline = true)
            assertTrue(4 + text.length <= 80, "fits: ${4 + text.length} for $text")
            val header = Stl.binary(mesh, text).copyOfRange(0, 80).decodeToString()
            assertTrue(header.startsWith(if (hit) "bin PARTLY SIMPLIFIED; OUTLINE" else "bin OUTLINE"), header)
            assertTrue("ESTIMATED" in header && "fit ASSUMED" in header, header)
            assertTrue(header.trimEnd { it == '\u0000' || it == ' ' }.let { it.endsWith("not print-verified") || it.endsWith("not printed") }, "caveat kept whole: $header")
            assertEquals(bump, "OUTLINE+BUMP-OUT ESTIMATED" in header, header)
            assertEquals(hit, "PARTLY SIMPLIFIED" in header, header)
        }
    }

    @Test fun theScriptWritesThePolygonTheOffsetsAndTheLabels() {
        val model = modelOf(GoldenProjects.block())
        val plain = Scripts.outlineCaseOpenScad(model, ell)
        assertTrue("outline = [\n" in plain && "polygon(outline)" in plain && "module grown(d) { offset(r = d) polygon(outline); }" in plain, plain)
        for (s in listOf("linear_extrude(total_h) grown(fit + wall);", "linear_extrude(H + 2 * fit) grown(fit);", "linear_extrude(total_h + 1) grown(fit - lip);")) assertTrue(s in plain, "$s missing in\n$plain")
        assertTrue("ESTIMATED with PLACEHOLDER uncertainty, never measured" in plain && "confirmed caliper reading(s): m-len." in plain && "Nothing has been printed" in plain, plain)
        assertTrue("H = 8;  // object height: confirmed caliper reading m-h" in plain && "Basis: test outline" in plain, plain)
        for (c in listOf("fit = 0.3;", "wall = 1.6;", "lip = 0.8;", "lip_t = 1.2;")) assertTrue(plain.lines().single { it.startsWith(c) }.contains("// ASSUMED"), c)
        assertTrue("cut_margin" !in plain && "bump_clear" !in plain && "on_edge" !in plain)
        // six corners, in case coordinates: the outer bounding box starts at the origin, so the smallest coordinate is fit + wall = 1.9
        val pts = Regex("""^    \[(-?[0-9.]+), (-?[0-9.]+)]""", RegexOption.MULTILINE).findAll(plain).map { it.groupValues[1].toDouble() to it.groupValues[2].toDouble() }.toList()
        assertEquals(6, pts.size)
        assertEquals(1.9, pts.minOf { it.first }, 1e-9); assertEquals(61.9, pts.maxOf { it.first }, 1e-9); assertEquals(1.9, pts.minOf { it.second }, 1e-9); assertEquals(41.9, pts.maxOf { it.second }, 1e-9)

        val full = Scripts.outlineCaseOpenScad(model, ell, listOf(CaseCutout(CutoutRole.CAMERA, -25.0, -15.0, -15.0, -8.0), CaseCutout(CutoutRole.BUTTON, -5.0, -20.0, 5.0, -18.0)), listOf(CaseBumpout(BumpoutKind.EDGE, -25.0, 15.0, -15.0, 20.0, 4.5)))
        assertTrue("cut_margin = 1;  // ASSUMED" in full && "bump_clear = 0.6;  // ASSUMED, not verified by a print" in full, full)
        assertTrue("// CAMERA (ESTIMATED): a hole through the floor" in full && "// BUTTON (ESTIMATED): a notch through the nearest straight edge" in full, full)
        assertTrue("protrusion typed: 4.5 mm (ESTIMATED)" in full && "module on_edge(" in full, full)
        assertEquals(3, Regex("""^\s+on_edge\(""", RegexOption.MULTILINE).findAll(full).count(), full)
        assertTrue(full.endsWith("}\n") && '\r' !in full)
        assertEquals(full, Scripts.outlineCaseOpenScad(model, ell, listOf(CaseCutout(CutoutRole.CAMERA, -25.0, -15.0, -15.0, -8.0), CaseCutout(CutoutRole.BUTTON, -5.0, -20.0, 5.0, -18.0)), listOf(CaseBumpout(BumpoutKind.EDGE, -25.0, 15.0, -15.0, 20.0, 4.5))))
    }

    @Test fun anExportWithAnOutlineWritesTheOutlineCaseLabelsItAndNeverFallsBack() {
        val model = modelOf(GoldenProjects.block())
        val ctx = ExportContext("p", null, "0", createdWall = "2026-12-18T00:00:00Z")
        val b = ExportSuite.generate(model, ctx, caseOutline = ell)
        val names = b.files.map { it.path }
        assertTrue("${model.stem}_outline_case.scad" in names && "${model.stem}_outline_case.stl" in names, names.toString())
        assertTrue(names.none { it.endsWith("_phone_case.scad") || it.endsWith("_phone_case.stl") }, "the rounded-rectangle case is not written beside it: $names")
        val stl = b.file("${model.stem}_outline_case.stl").bytes
        assertTrue(stl.copyOfRange(0, 80).decodeToString().startsWith("bin OUTLINE ESTIMATED from taps"))
        val header = b.file("export.json").bytes.decodeToString()
        assertTrue("\"caseOutline\"" in header && "\"valueClass\": \"ESTIMATED\"" in header && "\"uncertainty\": \"PLACEHOLDER\"" in header && "\"placeholderUncertainty\": true" in header, header)
        assertTrue("\"heightReadingId\": \"m-h\"" in header && "m-len" in header)
        assertTrue(b.exportId != ExportSuite.generate(model, ctx).exportId && b.exportId == ExportSuite.exportId(model, ExportOptions(), ell))
        // a missing reading, a bad outline or a bad feature refuses the whole export
        assertFailsWith<ExportRefused> { ExportSuite.generate(model, ctx, caseOutline = ell.copy(height = null)) }
        assertFailsWith<ExportRefused> { ExportSuite.generate(model, ctx, caseOutline = ell.copy(scaleReadings = emptyList())) }
        val badCut = CaseSketch(9.0, listOf(CaseCutout(CutoutRole.CAMERA, 10.0, 5.0, 20.0, 15.0)))
        val e = assertFailsWith<ExportRefused> { ExportSuite.generate(model, ctx, options = ExportOptions(caseSketch = badCut), caseOutline = ell) }
        assertTrue(e.reasons.single().contains("centred outside the outline"))
    }

    @Test fun generationTimeForATenSidedOutlineOnTheJvm() {
        assertEquals(10, tenSided.vertices.size)
        fun ms(stats: FlatSimplify.Stats, f: () -> Mesh): Pair<Long, Mesh> { val t = System.nanoTime(); val m = f(); return (System.nanoTime() - t) / 1_000_000 to m }
        CaseMesh.buildOutline(tenSided, stats = FlatSimplify.Stats()) // warm up
        val sBox = FlatSimplify.Stats(); val sPoly = FlatSimplify.Stats()
        val (tBox, box) = ms(sBox) { CaseMesh.build(154.0, 75.0, 10.0, stats = sBox) }
        val (tPoly, poly) = ms(sPoly) { CaseMesh.buildOutline(tenSided, stats = sPoly) }
        println("F3 bench JVM: box 154 x 75 x 10 $tBox ms (${box.triangleCount} triangles, budgetHit=${sBox.budgetHit}); ten-sided outline 154 x 75 x 10 $tPoly ms (${poly.triangleCount} triangles, budgetHit=${sPoly.budgetHit})")
        assertTrue(poly.validate().valid, poly.validate().problems.joinToString())
        assertTrue(!sPoly.budgetHit, "the ${CaseMesh.SIMPLIFY_BUDGET_MS} ms simplify budget was hit on the JVM")
        assertTrue(tPoly < CaseMesh.SIMPLIFY_BUDGET_MS, "whole generation took $tPoly ms on the JVM")
    }
}
