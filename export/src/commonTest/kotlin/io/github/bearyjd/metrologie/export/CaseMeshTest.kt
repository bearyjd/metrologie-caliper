package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.geometry.Mesh
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CaseMeshTest {
    @Test fun surfaceNetsOfASphereIsClosedAndHasTheRightVolume() {
        val r = 10.0
        val m = CaseMesh.surfaceNets({ x, y, z -> sqrt(x * x + y * y + z * z) - r }, -13.0, -13.0, -13.0, 13.0, 13.0, 13.0, 0.5)
        val rep = m.validate()
        assertTrue(rep.valid, rep.problems.joinToString())
        val exact = 4.0 / 3 * kotlin.math.PI * r * r * r
        assertTrue(abs(m.signedVolume() - exact) / exact < 0.02, "volume ${m.signedVolume()} vs $exact")
    }

    @Test fun plainCaseIsAClosedManifoldWithPlausibleVolume() {
        val m = CaseMesh.build(150.0, 72.0, 8.0)
        val rep = m.validate()
        assertTrue(rep.valid, rep.problems.joinToString())
        val b = m.bounds()
        val fit = CaseDesign.FIT; val wall = CaseDesign.WALL
        assertTrue(abs((b.max.x - b.min.x) - (150.0 + 2 * fit + 2 * wall)) < 0.6, "length ${b.max.x - b.min.x}")
        assertTrue(abs((b.max.y - b.min.y) - (72.0 + 2 * fit + 2 * wall)) < 0.6)
        assertTrue(abs((b.max.z - b.min.z) - (wall + 8.0 + 2 * fit + CaseDesign.LIP_T)) < 0.6, "height ${b.max.z - b.min.z}")
        // Shell volume is a fraction of the outer box: bigger than the back plate alone, far below the full block.
        val box = (150.0 + 2 * fit + 2 * wall) * (72.0 + 2 * fit + 2 * wall) * (wall + 8.0 + 2 * fit + CaseDesign.LIP_T)
        assertTrue(m.signedVolume() in 0.04 * box..0.3 * box, "volume ${m.signedVolume()} of box $box")
    }

    @Test fun cutoutsRemoveMaterialAndStayClosed() {
        val plain = CaseMesh.build(120.0, 70.0, 8.0)
        val sk = CaseSketch(9.0, listOf(CaseCutout(CutoutRole.CAMERA, -45.0, -25.0, -20.0, -5.0), CaseCutout(CutoutRole.BUTTON, 58.0, -10.0, 60.0, 5.0)))
        val cut = CaseMesh.build(120.0, 70.0, 8.0, sk)
        assertTrue(cut.validate().valid, cut.validate().problems.joinToString())
        assertTrue(cut.signedVolume() < plain.signedVolume() - 100, "${cut.signedVolume()} vs ${plain.signedVolume()}")
    }

    @Test fun badSketchOrSizesAreRefused() {
        assertFailsWith<ExportRefused> { CaseMesh.build(120.0, 70.0, 8.0, CaseSketch(80.0, emptyList())) }
        assertFailsWith<IllegalArgumentException> { CaseMesh.build(0.0, 70.0, 8.0) }
        assertFailsWith<IllegalArgumentException> { CaseMesh.build(120.0, 70.0, 8.0, stepMm = 0.01) }
    }
}

class StlParseTest {
    @Test fun writtenCaseStlParsesBackToAClosedMeshOfTheSameVolume() {
        val m = CaseMesh.build(150.0, 72.0, 8.0)
        val back = assertNotNull(Stl.parseBinary(Stl.binary(m)))
        assertEquals(m.triangleCount, back.triangleCount)
        assertTrue(back.validate().valid, back.validate().problems.joinToString())
        assertTrue(abs(back.signedVolume() - m.signedVolume()) / m.signedVolume() < 1e-4)
    }

    @Test fun rejectsTruncatedOrInconsistentFiles() {
        val b = Stl.binary(CaseMesh.build(150.0, 72.0, 8.0))
        assertNull(Stl.parseBinary(b.copyOf(b.size - 1)))
        assertNull(Stl.parseBinary(ByteArray(10)))
        assertNull(Stl.parseBinary("solid x\nendsolid x\n".encodeToByteArray()))
    }

    @Test fun previewParseOfARealSizedCaseIsCoarseButShapeFaithful() {
        val m = CaseMesh.build(150.0, 72.0, 8.0, simplify = false) // default step, unsimplified: hundreds of thousands of triangles
        val bytes = Stl.binary(m)
        assertTrue(m.triangleCount > 100_000, "expected a real-sized mesh, got ${m.triangleCount}")
        val p = assertNotNull(Stl.parseBinaryPreview(bytes, 12_000))
        assertTrue(p.triangleCount in 1000..24_000, "preview triangles ${p.triangleCount}")
        val a = m.bounds(); val b = p.bounds()
        for ((u, v) in listOf(a.min.x to b.min.x, a.max.x to b.max.x, a.min.y to b.min.y, a.max.y to b.max.y, a.min.z to b.min.z, a.max.z to b.max.z))
            assertTrue(abs(u - v) < 3.0, "bounds differ: $u vs $v")
        assertTrue(p.signedVolume() > 0.0, "winding must stay outward")
    }

    @Test fun previewParseOfASmallFileEqualsFullParseAndRejectsBadFiles() {
        val m = io.github.bearyjd.metrologie.geometry.Parts.block(20.0, 10.0, 5.0)
        val b = Stl.binary(m)
        assertEquals(12, assertNotNull(Stl.parseBinaryPreview(b)).triangleCount)
        assertNull(Stl.parseBinaryPreview(b.copyOf(b.size - 1)))
        assertNull(Stl.parseBinaryPreview(ByteArray(10)))
    }

    @Test fun prunedSamplingGivesTheSameMeshAsSamplingEveryPoint() {
        val sk = CaseSketch(10.0, listOf(CaseCutout(CutoutRole.CAMERA, -50.0, -20.0, -30.0, -5.0), CaseCutout(CutoutRole.PORT, -5.0, 5.0, 30.0, 36.0)))
        val a = CaseMesh.build(120.0, 70.0, 8.0, sk, stepMm = 0.5, simplify = false)
        val b = CaseMesh.build(120.0, 70.0, 8.0, sk, stepMm = 0.5, prune = false, simplify = false)
        // Same triangles (as vertex coordinates); the order of vertices differs because pruning walks the grid block by block.
        fun canon(m: io.github.bearyjd.metrologie.geometry.Mesh): List<String> = (0 until m.triangles.size / 3).map { t ->
            (0..2).map { c -> val v = m.triangles[3 * t + c]; "${m.vertices[3 * v]},${m.vertices[3 * v + 1]},${m.vertices[3 * v + 2]}" }.let { p -> val i = p.indexOf(p.min()); p.drop(i) + p.take(i) }.joinToString("|")
        }.sorted()
        assertEquals(b.vertices.size, a.vertices.size)
        assertEquals(canon(b), canon(a), "pruning must not change the mesh")
    }

    @Test fun defaultCaseIsMadeInReasonableTimeAndReportsMonotoneProgress() {
        val seen = ArrayList<Float>()
        val t0 = System.nanoTime()
        val m = CaseMesh.build(155.48, 74.25, 10.0, onProgress = { seen += it })
        val ms = (System.nanoTime() - t0) / 1_000_000
        // Generous guard (the unpruned version took tens of seconds on the JVM and minutes on a phone); a regression to it fails here.
        assertTrue(ms < 15_000, "default case took $ms ms")
        assertTrue(m.triangles.size / 3 > 1000)
        assertTrue(seen.isNotEmpty() && seen.last() == 1f && seen.zipWithNext().all { (x, y) -> y >= x })
    }

    @Test fun progressCallbackCanAbort() {
        assertFailsWith<IllegalStateException> { CaseMesh.build(120.0, 70.0, 8.0, onProgress = { error("stop") }) }
    }

    @Test fun pruningReadsTheFieldAtAFractionOfTheGridPoints() {
        var evals = 0L
        val f = CaseMesh.Sdf { x, y, z -> evals++; sqrt(x * x + y * y + z * z) - 20.0 }
        CaseMesh.surfaceNets(f, -30.0, -30.0, -30.0, 30.0, 30.0, 30.0, 0.5)
        val grid = 122L * 122 * 122
        assertTrue(evals < grid / 8, "evaluated $evals of $grid grid points")
    }

    @Test fun simplifiedCaseIsMuchSmallerAndKeepsBoundsVolumeAndTopology() {
        val sk = CaseSketch(9.0, listOf(CaseCutout(CutoutRole.CAMERA, -45.0, -25.0, -20.0, -5.0), CaseCutout(CutoutRole.BUTTON, 58.0, -10.0, 60.0, 5.0)))
        for (s in listOf<CaseSketch?>(null, sk)) {
            val t0 = System.nanoTime()
            val dense = CaseMesh.build(155.48, 74.25, 10.0, s, simplify = false)
            val t1 = System.nanoTime()
            val slim = CaseMesh.build(155.48, 74.25, 10.0, s)
            val t2 = System.nanoTime()
            println("A2 bench sketch=${s != null}: dense ${dense.triangleCount} tris ${50L * dense.triangleCount / 1_000_000.0} MB ${(t1 - t0) / 1_000_000} ms; simplified ${slim.triangleCount} tris ${50L * slim.triangleCount / 1_000_000.0} MB ${(t2 - t1) / 1_000_000} ms")
            assertTrue(slim.triangleCount * 5 < dense.triangleCount, "only ${dense.triangleCount} -> ${slim.triangleCount}")
            val rep = slim.validate()
            assertTrue(rep.valid && rep.manifold, rep.problems.joinToString())
            val a = dense.bounds(); val b = slim.bounds()
            for ((u, v) in listOf(a.min.x to b.min.x, a.max.x to b.max.x, a.min.y to b.min.y, a.max.y to b.max.y, a.min.z to b.min.z, a.max.z to b.max.z))
                assertTrue(abs(u - v) < 1e-9, "bounds differ: $u vs $v")
            val dv = dense.signedVolume(); val sv = slim.signedVolume()
            assertTrue(abs(dv - sv) / dv < 1e-4, "volume $dv vs $sv")
            val da = dense.surfaceArea(); val sa = slim.surfaceArea()
            assertTrue(abs(da - sa) / da < 1e-4, "area $da vs $sa")
        }
    }

    @Test fun simplificationCanBeAbortedAfterSamplingEnds() {
        var calls = 0
        assertFailsWith<IllegalStateException> {
            CaseMesh.build(120.0, 70.0, 8.0, onProgress = { p -> if (p > CaseMesh.SIMPLIFY_START && ++calls > 1) error("stop") })
        }
        assertTrue(calls >= 2, "progress was not reported during simplification")
    }

    @Test fun progressNamesTheSimplifyStageAndOnlyReachesOneWhenDone() {
        val seen = ArrayList<Float>()
        val t0 = System.nanoTime()
        CaseMesh.build(155.48, 74.25, 10.0, onProgress = { seen += it })
        println("B1 default case on the JVM ${(System.nanoTime() - t0) / 1_000_000} ms, ${seen.size} progress calls")
        assertTrue(seen.zipWithNext().all { (x, y) -> y >= x }, "not monotone")
        assertEquals(1, seen.count { it >= 1f }, "1 must be sent exactly once, when the mesh is complete")
        assertEquals(1f, seen.last())
        assertTrue(seen.any { it < CaseMesh.SIMPLIFY_START }, "no sampling progress")
        val simplifying = seen.filter { it > CaseMesh.SIMPLIFY_START && it < 1f }
        assertTrue(simplifying.size >= 3, "simplification reported only ${simplifying.size} times")
        assertTrue(simplifying.max() > 0.9f, "the simplify stage never got near its end: ${simplifying.max()}")
    }

    @Test fun buildReportsWhetherTheSimplifyBudgetWasHit() {
        val hit = FlatSimplify.Stats()
        CaseMesh.build(60.0, 40.0, 8.0, simplifyBudgetMs = -1, stats = hit)
        assertTrue(hit.budgetHit, "a spent budget was not reported")
        val ok = FlatSimplify.Stats()
        CaseMesh.build(60.0, 40.0, 8.0, stats = ok)
        assertTrue(!ok.budgetHit && ok.removed > 0, "a normal run reported a budget hit or removed nothing")
    }

    @Test fun aBudgetThatRunsOutMidRoundStillGivesTheSameShapeJustMoreTriangles() {
        val dense = CaseMesh.build(155.48, 74.25, 10.0, simplify = false)
        val full = FlatSimplify.run(dense)
        // fake clock: the budget check is made every 4096 work items; let the first three pass, so removals are committed, then expire
        var calls = 0
        val stats = FlatSimplify.Stats()
        val partial = FlatSimplify.run(dense, budgetMs = 100, stats = stats, elapsedMs = { if (++calls <= 3) 0L else 1000L })
        assertTrue(stats.budgetHit, "the budget never expired")
        assertTrue(stats.removed > 0, "expired before any removal: the mid-round path was not run")
        assertTrue(partial.triangleCount < dense.triangleCount, "nothing was simplified")
        assertTrue(partial.triangleCount > full.triangleCount, "a partial run should keep more triangles than a full one")
        val rep = partial.validate()
        assertTrue(rep.valid && rep.manifold, rep.problems.joinToString())
        assertTrue(abs(dense.signedVolume() - partial.signedVolume()) / dense.signedVolume() < 1e-4)
        assertTrue(abs(dense.surfaceArea() - partial.surfaceArea()) / dense.surfaceArea() < 1e-4)
        // and a budget of 0 returns the dense mesh unchanged, valid
        val none = CaseMesh.build(155.48, 74.25, 10.0, simplifyBudgetMs = 0)
        assertEquals(dense.triangleCount, none.triangleCount)
    }

    /** Share of the surface area whose triangle normal is within [deg] of a coordinate axis (the flat faces of the case). */
    private fun axisAlignedArea(m: io.github.bearyjd.metrologie.geometry.Mesh, deg: Double): Double {
        val c = kotlin.math.cos(deg * kotlin.math.PI / 180)
        var tot = 0.0; var flat = 0.0
        for (t in 0 until m.triangleCount) {
            val (a, b, d) = m.triangle(t)
            val n = (m.vertex(b) - m.vertex(a)) cross (m.vertex(d) - m.vertex(a))
            val area = n.length / 2
            if (area <= 1e-12) continue
            val u = n.normalized()
            tot += area
            if (maxOf(abs(u.x), abs(u.y), abs(u.z)) >= c) flat += area
        }
        return flat / tot
    }

    @Test fun previewOfTheSimplifiedCaseKeepsFlatFacesFlat() {
        // B1: the geometry of the simplified file is as flat as the dense one; the noisy shading came from clustering the long thin triangles of
        // the flat faces in the preview parser (measured 0.18 of the area near an axis after clustering, 0.79 for the dense mesh).
        val dense = CaseMesh.build(155.48, 74.25, 10.0, simplify = false)
        val slim = CaseMesh.build(155.48, 74.25, 10.0)
        val fileDense = axisAlignedArea(dense, 1.0); val fileSlim = axisAlignedArea(slim, 1.0)
        val pvDense = axisAlignedArea(assertNotNull(Stl.parseBinaryPreview(Stl.binary(dense))), 2.0)
        val pvSlim = axisAlignedArea(assertNotNull(Stl.parseBinaryPreview(Stl.binary(slim))), 2.0)
        println("B1 area within 1 deg of an axis: file dense $fileDense slim $fileSlim; preview within 2 deg: dense $pvDense slim $pvSlim")
        assertTrue(abs(fileDense - fileSlim) < 1e-3, "file flatness differs: $fileDense vs $fileSlim")
        assertTrue(pvSlim > pvDense - 0.1, "preview of the simplified case is noisy: $pvSlim vs dense $pvDense")
        val p = assertNotNull(Stl.parseBinaryPreview(Stl.binary(slim)))
        assertTrue(p.triangleCount < 40_000 && p.signedVolume() > 0.0, "preview triangles ${p.triangleCount}")
    }

    @Test fun previewOfABudgetTruncatedCaseLooksLikeTheFile() {
        // C1: on the device the 12 s budget was hit, so the file is partly simplified (flat faces of long thin triangles beside dense leftovers).
        // The preview used to average corners of different faces, so most of that area was no longer flat (0.32 within 2 degrees of an axis at
        // 225k triangles; 0.75 to 0.79 for the dense case). Fake clock: the first [passes] budget checks pass, then the budget expires.
        val dense = CaseMesh.build(155.48, 74.25, 10.0, simplify = false)
        val pvDense = axisAlignedArea(assertNotNull(Stl.parseBinaryPreview(Stl.binary(dense))), 2.0)
        fun box(m: io.github.bearyjd.metrologie.geometry.Mesh): DoubleArray {
            val r = doubleArrayOf(1e300, 1e300, 1e300, -1e300, -1e300, -1e300)
            for (i in 0 until m.vertexCount) for (k in 0..2) { val v = m.vertices[3 * i + k]; r[k] = minOf(r[k], v); r[k + 3] = maxOf(r[k + 3], v) }
            return r
        }
        for (passes in intArrayOf(10, 320, 640)) {
            var calls = 0
            val partial = FlatSimplify.run(dense, budgetMs = 100, elapsedMs = { if (++calls <= passes) 0L else 1000L })
            assertTrue(partial.triangleCount in 1 until dense.triangleCount, "not partly simplified: ${partial.triangleCount}")
            val p = assertNotNull(Stl.parseBinaryPreview(Stl.binary(partial)))
            val pv = axisAlignedArea(p, 2.0)
            println("C1 truncated ($passes passes): file ${partial.triangleCount} tris, preview ${p.triangleCount} tris; share within 1 deg of an axis: file ${axisAlignedArea(partial, 1.0)}; preview within 2 deg $pv (dense preview $pvDense)")
            assertTrue(pv > pvDense - 0.05 && pv > 0.9, "preview of the truncated case is noisy: $pv (dense preview $pvDense)")
            assertTrue(p.triangleCount <= 30_000, "preview triangles ${p.triangleCount}")
            val a = box(partial); val b = box(p)
            for (k in 0..5) assertTrue(abs(a[k] - b[k]) < 0.01, "bounding box axis $k: file ${a[k]} preview ${b[k]}")
        }
    }

    @Test fun simplifiedVerticesStayCloseToTheDenseSurface() {
        val sk = CaseSketch(9.0, listOf(CaseCutout(CutoutRole.CAMERA, -20.0, -10.0, -8.0, 5.0)))
        val dense = CaseMesh.build(60.0, 40.0, 8.0, sk, stepMm = 0.5, simplify = false)
        val slim = CaseMesh.build(60.0, 40.0, 8.0, sk, stepMm = 0.5)
        assertTrue(slim.triangleCount < dense.triangleCount, "${dense.triangleCount} -> ${slim.triangleCount}")
        var worst = 0.0
        val dv = dense.vertices; val sv = slim.vertices; val st = slim.triangles
        for (i in 0 until dense.vertexCount) {
            var best = Double.MAX_VALUE
            for (t in 0 until st.size / 3) {
                val d = pointTriDist(dv, 3 * i, sv, 3 * st[3 * t], 3 * st[3 * t + 1], 3 * st[3 * t + 2])
                if (d < best) best = d
            }
            if (best > worst) worst = best
        }
        println("A2 dense ${dense.triangleCount} slim ${slim.triangleCount}; max distance of dense vertices to simplified surface: $worst mm")
        assertTrue(worst < 0.05, "max deviation $worst mm")
    }

    private fun pointTriDist(p: DoubleArray, pi: Int, v: DoubleArray, ai: Int, bi: Int, ci: Int): Double {
        fun sub(x: DoubleArray, i: Int, y: DoubleArray, j: Int) = doubleArrayOf(x[i] - y[j], x[i + 1] - y[j + 1], x[i + 2] - y[j + 2])
        fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        val ab = sub(v, bi, v, ai); val ac = sub(v, ci, v, ai); val ap = sub(p, pi, v, ai)
        val d1 = dot(ab, ap); val d2 = dot(ac, ap)
        fun dist(w: DoubleArray, u: Double, vv: Double): Double {
            val x = ap[0] - u * ab[0] - vv * ac[0]; val y = ap[1] - u * ab[1] - vv * ac[1]; val z = ap[2] - u * ab[2] - vv * ac[2]
            return sqrt(x * x + y * y + z * z)
        }
        val w = ab
        if (d1 <= 0 && d2 <= 0) return dist(w, 0.0, 0.0)
        val bp = sub(p, pi, v, bi); val d3 = dot(ab, bp); val d4 = dot(ac, bp)
        if (d3 >= 0 && d4 <= d3) return dist(w, 1.0, 0.0)
        val vc = d1 * d4 - d3 * d2
        if (vc <= 0 && d1 >= 0 && d3 <= 0) return dist(w, d1 / (d1 - d3), 0.0)
        val cp = sub(p, pi, v, ci); val d5 = dot(ab, cp); val d6 = dot(ac, cp)
        if (d6 >= 0 && d5 <= d6) return dist(w, 0.0, 1.0)
        val vb = d5 * d2 - d1 * d6
        if (vb <= 0 && d2 >= 0 && d6 <= 0) return dist(w, 0.0, d2 / (d2 - d6))
        val va = d3 * d6 - d5 * d4
        if (va <= 0 && (d4 - d3) >= 0 && (d5 - d6) >= 0) { val t = (d4 - d3) / ((d4 - d3) + (d5 - d6)); return dist(w, 1 - t, t) }
        val den = 1.0 / (va + vb + vc)
        return dist(w, vb * den, vc * den)
    }

    @Test fun simplifiedCaseStlStillLoadsInThePreviewParser() {
        val bytes = Stl.binary(CaseMesh.build(150.0, 72.0, 8.0))
        assertNotNull(Stl.parseBinary(bytes)).let { assertTrue(it.validate().valid, it.validate().problems.joinToString()) }
        val p = assertNotNull(Stl.parseBinaryPreview(bytes, 12_000))
        assertTrue(p.triangleCount > 100 && p.signedVolume() > 0.0)
    }

    @Test fun theStlHeaderNamesAPartlySimplifiedRunWithinTheEightyBytes() {
        val mesh = Mesh(doubleArrayOf(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0), intArrayOf(0, 1, 2))
        for (hit in listOf(true, false)) {
            val text = caseStlHeaderText(hit)
            assertTrue(4 + text.length <= 80, "the whole text fits the 80-byte header with the bin prefix: ${4 + text.length}")
            assertTrue("ASSUMED fit" in text && (text.endsWith("on a print") || text.endsWith("not print-verified")), "caveat kept whole: $text")
            val bytes = Stl.binary(mesh, text)
            val header = bytes.copyOfRange(0, 80).decodeToString()
            assertTrue("ASSUMED fit" in header, "fit caveat kept in 80 bytes: $header")
            assertEquals(hit, "PARTLY SIMPLIFIED (time budget hit)" in header, "partial-run note survives truncation: $header")
        }
    }

    /**
     * Found by the export check (E6-6): the mesh cut every edge off and was 0.14 % too small, with a limit of 0.1 % (AC-14).
     * Expected value: three rounded rectangles worked out by hand, outer shape minus pocket minus screen opening.
     */
    @Test fun thePlainCaseHasItsAnalyticVolumeAndSharpEdges() {
        val l = 150.3; val w = 72.1; val h = 8.2
        fun rr(x: Double, y: Double, r: Double) = x * y - (4 - kotlin.math.PI) * r * r
        val exact = rr(l + 3.8, w + 3.8, 9.9) * (h + 3.4) - rr(l + 0.6, w + 0.6, 8.3) * (h + 0.6) - rr(l - 1.0, w - 1.0, 7.5) * 1.21
        val mesh = CaseMesh.build(l, w, h)
        val report = mesh.validate()
        assertTrue(report.valid, report.problems.joinToString())
        assertTrue(abs(report.volume / exact - 1) < 5e-4, "mesh ${report.volume}, analytic $exact")
        val cut = CaseMesh.build(l, w, h, keepEdges = false).signedVolume()
        assertTrue(abs(cut / exact - 1) > 1e-3, "without the edges kept the volume is off by more than the limit: $cut")
        // no triangle was turned over by moving vertices onto the edges: every one still faces out of a flat or gently curved wall
        assertEquals(0, foldedEdges(mesh), "edges whose two triangles face against each other")
    }

    /** Edges with their two triangles folded back onto each other (normals more than 170 degrees apart). */
    private fun foldedEdges(m: io.github.bearyjd.metrologie.geometry.Mesh): Int {
        val owner = HashMap<Long, Int>(); var folded = 0
        for (t in 0 until m.triangleCount) {
            val c = m.triangle(t).toList()
            for (k in 0..2) owner[c[k].toLong() * m.vertexCount + c[(k + 1) % 3]] = t
        }
        for ((e, t) in owner) {
            val other = owner[(e % m.vertexCount) * m.vertexCount + e / m.vertexCount] ?: continue
            if (other <= t) continue
            val a = m.normal(t); val b = m.normal(other)
            if (a.x * b.x + a.y * b.y + a.z * b.z < -0.985) folded++
        }
        return folded
    }
}
