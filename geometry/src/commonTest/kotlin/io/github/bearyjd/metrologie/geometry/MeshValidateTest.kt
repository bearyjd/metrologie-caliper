package io.github.bearyjd.metrologie.geometry

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Pins the wording and verdicts of [Mesh.validate] for each kind of defect. */
class MeshValidateTest {
    /** Outward-wound tetrahedron on the four given vertex indices. */
    private fun tet(a: Int, b: Int, c: Int, d: Int) = intArrayOf(a, c, b, a, b, d, a, d, c, b, c, d)

    private val corners = doubleArrayOf(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0)

    @Test fun aClosedTetrahedronIsValid() {
        val r = Mesh(corners, tet(0, 1, 2, 3)).validate()
        assertTrue(r.valid, r.problems.joinToString())
        assertTrue(r.watertight && r.consistentWinding && r.manifold)
        assertEquals(0, r.degenerateTriangles)
    }

    @Test fun aMissingFaceLeavesThreeOpenEdges() {
        val r = Mesh(corners, tet(0, 1, 2, 3).copyOf(9)).validate()
        assertTrue(!r.watertight && r.consistentWinding && !r.manifold)
        assertTrue("3 edge(s) without an opposite edge (mesh is not closed)" in r.problems, r.problems.joinToString())
    }

    @Test fun aRepeatedFaceRepeatsThreeDirectedEdges() {
        val t = tet(0, 1, 2, 3)
        val r = Mesh(corners, t + t.copyOf(3)).validate()
        assertTrue(!r.consistentWinding && !r.manifold)
        assertTrue("3 directed edge(s) used more than once (inconsistent winding or non-manifold edge)" in r.problems, r.problems.joinToString())
    }

    @Test fun twoShellsSharingOneVertexAreNotManifold() {
        val points = corners + doubleArrayOf(-1.0, 0.0, 0.0, 0.0, -1.0, 0.0, 0.0, 0.0, -1.0)
        // The second tetrahedron is the point reflection of the first, so its winding is reversed.
        val second = tet(0, 4, 5, 6)
        for (i in second.indices step 3) second[i + 1] = second[i + 2].also { second[i + 2] = second[i + 1] }
        val r = Mesh(points, tet(0, 1, 2, 3) + second).validate()
        assertTrue(r.watertight && r.consistentWinding && !r.manifold, r.problems.joinToString())
        assertEquals(listOf("1 vertex fan(s) are not a single cycle (non-manifold vertex)"), r.problems)
    }

    @Test fun degenerateTrianglesAreCounted() {
        val r = Mesh(corners, tet(0, 1, 2, 3) + intArrayOf(1, 1, 2)).validate()
        assertEquals(1, r.degenerateTriangles)
        assertEquals(listOf("1 degenerate triangle(s)"), r.problems)
    }

    @Test fun anInwardShellHasNegativeVolume() {
        val t = tet(0, 1, 2, 3)
        for (i in t.indices step 3) t[i + 1] = t[i + 2].also { t[i + 2] = t[i + 1] }
        val r = Mesh(corners, t).validate()
        assertTrue(r.problems.single().contains("is not positive"), r.problems.joinToString())
    }

    @Test fun anEmptyMeshIsNotValid() {
        assertTrue(!Mesh(DoubleArray(0), IntArray(0)).validate().valid)
    }
}
