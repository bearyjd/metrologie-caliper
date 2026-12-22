package io.github.bearyjd.metrologie.geometry

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GeometryTest {
    private fun triArea(p: Profile, tris: IntArray): Double {
        var s = 0.0
        val v = p.vertices
        for (t in tris.indices step 3) s += ((v[tris[t + 1]] - v[tris[t]]) cross (v[tris[t + 2]] - v[tris[t]])) / 2
        return s
    }

    private fun assertMeshValid(m: Mesh) {
        val r = m.validate()
        assertTrue(r.valid, r.problems.joinToString("; "))
    }

    private fun assertNear(expected: Double, actual: Double, tol: Double, what: String = "") =
        assertTrue(abs(expected - actual) <= tol, "$what expected $expected got $actual (tol $tol)")

    @Test fun squareTriangulation() {
        val p = Profile(Profiles.rect(0.0, 0.0, 4.0, 3.0))
        val t = Triangulator.triangulate(p)
        assertEquals(6, t.size)
        assertNear(12.0, triArea(p, t), 1e-12)
    }

    @Test fun clockwiseInputIsNormalised() {
        val p = Profile(Profiles.rect(0.0, 0.0, 4.0, 3.0).reversed())
        assertTrue(signedArea(p.outer) > 0)
        assertNear(12.0, p.area, 1e-12)
    }

    @Test fun concaveLShape() {
        val p = Profile(Profiles.lShape(30.0, 20.0, 5.0, 4.0))
        val t = Triangulator.triangulate(p)
        assertEquals(12, t.size)
        assertNear(30.0 * 4 + 5.0 * 16, triArea(p, t), 1e-9)
    }

    @Test fun collinearPointsKeepAllVerticesAndProperTriangles() {
        // Rectangle with extra collinear points on every side.
        val pts = listOf(
            Vec2(0.0, 0.0), Vec2(5.0, 0.0), Vec2(10.0, 0.0), Vec2(10.0, 4.0), Vec2(10.0, 8.0),
            Vec2(7.0, 8.0), Vec2(3.0, 8.0), Vec2(0.0, 8.0), Vec2(0.0, 3.0),
        )
        val p = Profile(pts)
        val t = Triangulator.triangulate(p)
        assertEquals(3 * (pts.size - 2), t.size)
        assertEquals(pts.indices.toSet(), t.toSet(), "every vertex is used")
        assertNear(80.0, triArea(p, t), 1e-9)
        val m = Extrude.extrude(p, 2.0)
        assertMeshValid(m)
        assertNear(160.0, m.signedVolume(), 1e-9)
    }

    @Test fun degenerateSpikeRingIsRejected() {
        assertFailsWith<GeometryException> { Profile(listOf(Vec2(0.0, 0.0), Vec2(1.0, 0.0), Vec2(2.0, 0.0))) }
        assertFailsWith<GeometryException> { Profile(listOf(Vec2(0.0, 0.0), Vec2(0.0, 0.0), Vec2(2.0, 1.0))) }
    }

    @Test fun circleSegmentsHonourChordTolerance() {
        for (tol in listOf(0.05, 0.01, 0.005, 0.001)) {
            val n = Profiles.circleSegments(4.0, tol)
            assertEquals(0, n % 4)
            val sagitta = 4.0 * (1 - kotlin.math.cos(PI / n))
            assertTrue(sagitta <= tol + 1e-12, "tol $tol n $n sagitta $sagitta")
        }
        assertTrue(Profiles.circleSegments(4.0, 0.001) > Profiles.circleSegments(4.0, 0.01))
    }

    @Test fun circleHasExactQuadrantPoints() {
        val c = Profiles.circle(10.0, 20.0, 3.0, 0.01)
        assertTrue(c.contains(Vec2(13.0, 20.0)) && c.contains(Vec2(7.0, 20.0)) && c.contains(Vec2(10.0, 23.0)) && c.contains(Vec2(10.0, 17.0)))
    }

    @Test fun plateWithFourHolesIsWatertightWithAnalyticVolume() {
        val l = 60.12; val w = 40.05; val t = 6.0; val d = 8.01; val ex = 10.985; val px = 20.03
        val holes = listOf(ex to ex, ex + px to ex, ex to w - ex, ex + px to w - ex).map { HoleSpec(it.first, it.second, d) }
        val tol = 0.002
        val m = Parts.plate(l, w, t, holes, chordTol = tol)
        assertMeshValid(m)
        val n = Profiles.circleSegments(d / 2, tol)
        val expected = (l * w - 4 * Profiles.inscribedArea(d / 2, n)) * t
        assertNear(expected, m.signedVolume(), 1e-6, "inscribed-polygon volume")
        val trueVol = (l * w - 4 * PI * d * d / 4) * t
        assertTrue(abs(m.signedVolume() - trueVol) / trueVol < 0.001, "within 0.1% of the true cylinder-hole volume")
        val b = m.bounds()
        assertNear(l, b.size.x, 1e-12); assertNear(w, b.size.y, 1e-12); assertNear(t, b.size.z, 1e-12)
    }

    @Test fun plateWithHolesOnSharedRaysAndSlots() {
        // Holes whose rightmost points share a ray (second hole sits exactly on the first one's ray).
        val holes = listOf(HoleSpec(10.0, 10.0, 6.0), HoleSpec(25.0, 10.0, 6.0), HoleSpec(40.0, 10.0, 6.0))
        val m = Parts.plate(60.0, 30.0, 4.0, holes, listOf(SlotSpec(10.0, 22.0, 45.0, 22.0, 5.0)))
        assertMeshValid(m)
        val bodyArea = 60.0 * 30.0
        assertTrue(m.signedVolume() < bodyArea * 4.0)
    }

    @Test fun holeBridgesAroundConcaveCorner() {
        val outline = Profiles.lShape(60.0, 60.0, 20.0, 20.0)
        val p = Profile(outline, listOf(Profiles.circle(10.0, 40.0, 4.0, 0.01), Profiles.circle(40.0, 10.0, 4.0, 0.01)))
        val tri = Triangulator.triangulate(p)
        assertNear(p.area, triArea(p, tri), 1e-8)
        assertMeshValid(Extrude.extrude(p, 3.0))
    }

    /** The straight line from the left hole to the plate's corner, below the ray to its right side, runs through the other hole. */
    @Test fun aBridgeDoesNotRunThroughAnotherHole() {
        fun diamond(x: Double, y: Double, r: Double) = listOf(Vec2(x + r, y), Vec2(x, y + r), Vec2(x - r, y), Vec2(x, y - r))
        for (holes in listOf(
            listOf(diamond(28.0, 4.0, 1.0), diamond(19.0, 7.0, 2.0)),
            listOf(diamond(39.0, 4.0, 1.0), diamond(31.0, 12.0, 2.0), diamond(16.0, 8.0, 2.0)),
            listOf(diamond(9.0, 9.0, 2.0), diamond(25.0, 9.0, 2.0), diamond(3.0, 17.0, 1.0)),
        )) assertTriangulated(Profile(Profiles.rect(0.0, 0.0, 41.0, 21.0), holes))
    }

    /** Whole-number corners put many of them on one ray, one line and one bridge corner. */
    @Test fun randomHolesOnALatticeAreTriangulated() {
        val r = Random(5)
        var done = 0
        while (done < 3000) {
            val holes = List(r.nextInt(2, 7)) { HoleSpec(r.nextInt(3, 38).toDouble(), r.nextInt(3, 18).toDouble(), 2.0 * r.nextInt(1, 3)) }
            if (holes.indices.any { a -> (0 until a).any { b -> hypot(holes[a].cx - holes[b].cx, holes[a].cy - holes[b].cy) < (holes[a].diameter + holes[b].diameter) / 2 + 0.1 } }) continue
            assertTriangulated(Profile(Profiles.rect(0.0, 0.0, 41.0, 21.0), holes.map { Profiles.regular(it.cx, it.cy, it.diameter / 2, 4) }))
            done++
        }
    }

    /** No triangle is turned over and together they have the area of the profile, so none overlap. */
    private fun assertTriangulated(p: Profile) {
        val t = Triangulator.triangulate(p); val v = p.vertices
        for (i in t.indices step 3) assertTrue(((v[t[i + 1]] - v[t[i]]) cross (v[t[i + 2]] - v[t[i]])) >= -1e-9, "turned over in ${p.holes}")
        assertNear(p.area, triArea(p, t), 1e-8, "${p.holes}")
        assertMeshValid(Extrude.extrude(p, 1.0))
    }

    @Test fun cylinderVolumeAndBore() {
        val tol = 0.001
        val c = Parts.cylinder(30.01, 100.03, chordTol = tol)
        assertMeshValid(c)
        val n = Profiles.circleSegments(30.01 / 2, tol)
        assertNear(Profiles.inscribedArea(30.01 / 2, n) * 100.03, c.signedVolume(), 1e-6)
        assertTrue(abs(c.signedVolume() - PI * 15.005 * 15.005 * 100.03) / c.signedVolume() < 1e-3)
        val tube = Parts.cylinder(30.0, 50.0, bore = 10.0)
        assertMeshValid(tube)
        assertTrue(abs(tube.signedVolume() - PI * (225 - 25) * 50) / (PI * 200 * 50) < 2e-3)
    }

    @Test fun blockAndLBracketVolumes() {
        val b = Parts.block(80.12, 50.02, 25.4)
        assertMeshValid(b)
        assertNear(80.12 * 50.02 * 25.4, b.signedVolume(), 1e-6)
        assertEquals(12, b.triangleCount)
        val l = Parts.lBracket(40.0, 30.0, 5.0, 4.0, 12.0)
        assertMeshValid(l)
        assertNear((40.0 * 4 + 5.0 * 26) * 12, l.signedVolume(), 1e-9)
    }

    @Test fun standaloneSlot() {
        val s = Parts.slot(SlotSpec(0.0, 0.0, 20.0, 0.0, 6.0), 3.0)
        assertMeshValid(s)
        val b = s.bounds()
        assertNear(26.0, b.size.x, 1e-6); assertNear(6.0, b.size.y, 1e-3)
    }

    @Test fun validatorDetectsDefects() {
        val m = Parts.block(1.0, 1.0, 1.0)
        // drop one triangle: open mesh
        val open = Mesh(m.vertices, m.triangles.copyOfRange(3, m.triangles.size))
        assertTrue(!open.validate().watertight)
        // flip all: negative volume
        val flipped = Mesh(m.vertices, IntArray(m.triangles.size) { i -> val t = i / 3; val k = i % 3; m.triangles[3 * t + if (k == 1) 2 else if (k == 2) 1 else 0] })
        val r = flipped.validate()
        assertTrue(r.watertight && r.consistentWinding && r.volume < 0 && !r.valid)
        // flip one: inconsistent winding
        val t = m.triangles.copyOf(); val x = t[1]; t[1] = t[2]; t[2] = x
        assertTrue(!Mesh(m.vertices, t).validate().consistentWinding)
    }

    @Test fun deterministic() {
        val a = Parts.plate(50.0, 30.0, 5.0, listOf(HoleSpec(10.0, 10.0, 5.0), HoleSpec(40.0, 20.0, 5.0)))
        val b = Parts.plate(50.0, 30.0, 5.0, listOf(HoleSpec(10.0, 10.0, 5.0), HoleSpec(40.0, 20.0, 5.0)))
        assertContentEquals(a.triangles, b.triangles)
        assertContentEquals(a.vertices, b.vertices)
    }

    @Test fun holeOutsidePlateIsRejected() {
        assertFailsWith<GeometryException> { Parts.plate(20.0, 20.0, 2.0, listOf(HoleSpec(2.0, 10.0, 6.0))) }
    }
}
