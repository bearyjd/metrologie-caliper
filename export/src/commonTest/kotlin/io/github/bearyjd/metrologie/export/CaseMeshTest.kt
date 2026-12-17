package io.github.bearyjd.metrologie.export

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

    @Test fun simplifiedCaseStlStillLoadsInThePreviewParser() {
        val bytes = Stl.binary(CaseMesh.build(150.0, 72.0, 8.0))
        assertNotNull(Stl.parseBinary(bytes)).let { assertTrue(it.validate().valid, it.validate().problems.joinToString()) }
        val p = assertNotNull(Stl.parseBinaryPreview(bytes, 12_000))
        assertTrue(p.triangleCount > 100 && p.signedVolume() > 0.0)
    }
}
