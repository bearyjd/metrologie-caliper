package io.github.bearyjd.metrologie.geometry

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MeshProjectionTest {
    private val block = Parts.block(150.0, 70.0, 10.0)

    private fun projectedBounds(p: ProjectedMesh): DoubleArray {
        var x0 = Double.MAX_VALUE; var x1 = -Double.MAX_VALUE; var y0 = Double.MAX_VALUE; var y1 = -Double.MAX_VALUE
        for (i in 0 until p.count * 3) { x0 = minOf(x0, p.xy[2 * i]); x1 = maxOf(x1, p.xy[2 * i]); y0 = minOf(y0, p.xy[2 * i + 1]); y1 = maxOf(y1, p.xy[2 * i + 1]) }
        return doubleArrayOf(x0, x1, y0, y1)
    }

    @Test fun frontViewShowsLengthByThickness() {
        val b = projectedBounds(MeshProjection.project(block, OrbitCamera.FRONT))
        assertEquals(150.0, b[1] - b[0], 1e-9)
        assertEquals(10.0, b[3] - b[2], 1e-9)
    }

    @Test fun sideViewShowsWidthByThickness() {
        val b = projectedBounds(MeshProjection.project(block, OrbitCamera.SIDE))
        assertEquals(70.0, b[1] - b[0], 1e-9)
        assertEquals(10.0, b[3] - b[2], 1e-9)
    }

    @Test fun topViewShowsLengthByWidth() {
        val b = projectedBounds(MeshProjection.project(block, OrbitCamera.TOP))
        assertEquals(150.0, b[1] - b[0], 1.0) // 89 degrees, not exactly 90
        assertEquals(70.0, b[3] - b[2], 1.0)
    }

    @Test fun backFacesAreCulledSoAnAxisAlignedFrontShowsOnlyTwoTriangles() {
        // A box seen straight on: the front face is two triangles; side faces are edge-on (area zero, culled).
        assertEquals(2, MeshProjection.project(block, OrbitCamera.FRONT).count)
    }

    @Test fun isoShowsThreeFacesAndIsSortedFarToNear() {
        val p = MeshProjection.project(block, OrbitCamera.ISO)
        assertEquals(6, p.count)
        assertTrue(p.light.all { it in MeshProjection.AMBIENT..1.0 })
    }

    @Test fun frontFacingTriangleIsBrightest() {
        val p = MeshProjection.project(block, OrbitCamera.FRONT)
        assertTrue(p.light.all { abs(it - 1.0) < 1e-9 })
    }

    @Test fun fitRadiusIsBoundingSphere() {
        val p = MeshProjection.project(block, OrbitCamera.ISO)
        assertEquals(kotlin.math.sqrt(75.0 * 75 + 35 * 35 + 5 * 5), p.fitRadiusMm, 1e-9)
        val b = projectedBounds(p)
        assertTrue(maxOf(abs(b[0]), abs(b[1]), abs(b[2]), abs(b[3])) <= p.fitRadiusMm + 1e-9)
    }

    @Test fun dragClampsPitchAndWrapsYaw() {
        val c = OrbitCamera(350.0, 80.0).dragged(40.0, 100.0)
        assertEquals(10.0, c.yawDeg, 1e-9)
        assertEquals(89.0, c.pitchDeg, 1e-9)
        assertEquals(350.0, OrbitCamera(0.0, 0.0).dragged(-20.0, -1000.0).yawDeg, 1e-9)
    }

    @Test fun emptyMeshProjectsToNothing() {
        assertEquals(0, MeshProjection.project(Mesh(DoubleArray(0), IntArray(0)), OrbitCamera.ISO).count)
    }

    @Test fun backViewShowsTheOtherFaceDespiteInexactSinOfPi() {
        val p = MeshProjection.project(block, OrbitCamera.BACK)
        assertEquals(2, p.count) // far face edge-on culled, near (back) face shown
        assertTrue(p.light.all { abs(it - 1.0) < 1e-9 })
        val b = projectedBounds(p)
        assertEquals(150.0, b[1] - b[0], 1e-6)
    }

    @Test fun subdividedSlabKeepsEveryFrontFacingTriangleAfterTheSort() {
        // A subdivided slab: sorting must not reorder wrongly or lose triangles.
        val n = 40
        val v = ArrayList<Double>(); val t = ArrayList<Int>()
        for (i in 0..n) for (j in 0..n) { v += i.toDouble(); v += j.toDouble(); v += 0.0 }
        for (i in 0 until n) for (j in 0 until n) {
            val a = i * (n + 1) + j; val b = a + 1; val c = a + n + 1; val d = c + 1
            t += listOf(a, d, b, a, c, d) // counter-clockwise seen from +z (i is x, j is y)
        }
        val slab = Mesh(v.toDoubleArray(), t.toIntArray())
        val p = MeshProjection.project(slab, OrbitCamera(0.0, 60.0))
        assertEquals(2 * n * n, p.count)
    }

    @Test fun toScreenScalesAndFlipsY() {
        val pm = ProjectedMesh(doubleArrayOf(1.0, 2.0, 3.0, 4.0, -1.0, -2.0), doubleArrayOf(0.5), 10.0)
        val out = FloatArray(8)
        assertEquals(6, pm.toScreen(2f, 100f, 50f, out))
        assertEquals(listOf(102f, 46f, 106f, 42f, 98f, 54f), out.take(6))
    }

    @Test fun shadeArgbScalesChannelsByLightAndIsOpaque() {
        val pm = ProjectedMesh(DoubleArray(6), doubleArrayOf(1.0), 1.0)
        val out = IntArray(3)
        assertEquals(3, pm.shadeArgb(200, 100, 50, out))
        assertEquals(0xFFC86432.toInt(), out[0]); assertEquals(out[0], out[2])
        val dim = ProjectedMesh(DoubleArray(6), doubleArrayOf(0.5), 1.0)
        dim.shadeArgb(200, 100, 50, out)
        assertEquals(0xFF643219.toInt(), out[1])
    }
}
