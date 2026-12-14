package io.github.bearyjd.metrologie.geometry

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Plates with many holes. With simple, disjoint rings and a closed mesh, a cap whose triangles are all counter-clockwise
 * covers the region exactly once, so orientation is what is checked, together with the area.
 */
class TriangulatorHolesTest {
    private fun assertCaps(l: Double, w: Double, holes: List<HoleSpec>, chordTol: Double, what: String) {
        val p = Profile(Profiles.rect(0.0, 0.0, l, w), holes.map { Profiles.circle(it.cx, it.cy, it.diameter / 2, chordTol) })
        val t = try { Triangulator.triangulate(p) } catch (e: GeometryException) { fail("$what: ${e.message}: $l x $w $holes") }
        val v = p.vertices
        var sum = 0.0
        for (i in t.indices step 3) {
            val twice = (v[t[i + 1]] - v[t[i]]) cross (v[t[i + 2]] - v[t[i]])
            assertTrue(twice > 0.0, "$what: triangle ${i / 3} is folded or flat ($twice): $l x $w $holes")
            sum += twice / 2
        }
        assertTrue(abs(sum - p.area) <= 1e-7 * p.area, "$what: area $sum instead of ${p.area}")
        val mesh = Parts.plate(l, w, 3.0, holes, chordTol = chordTol)
        assertTrue(mesh.validate().valid, "$what: ${mesh.validate().problems}: $l x $w $holes")
    }

    /** A regular 2 x 3 grid in which one hole is larger than the others. */
    @Test fun oneLargerHoleInARegularGrid() {
        val holes = (0 until 3).flatMap { j -> (0 until 2).map { i -> HoleSpec(8.0 + 10 * i, 7.0 + 10 * j, if (i == 1 && j == 1) 8.0 else 3.2) } }
        assertCaps(26.0, 34.0, holes, Parts.DEFAULT_CHORD_TOL, "2 x 3")
    }

    @Test fun scatteredHolesThatFoldedTheCap() {
        val holes = listOf(
            HoleSpec(32.37, 27.28, 6.62), HoleSpec(31.6, 13.7, 12.33), HoleSpec(7.03, 27.63, 12.5),
            HoleSpec(6.08, 4.09, 1.21), HoleSpec(11.49, 9.08, 2.52), HoleSpec(10.92, 16.82, 8.15),
        )
        assertCaps(40.0, 40.0, holes, Parts.DEFAULT_CHORD_TOL, "scattered")
    }

    @Test fun regularGridsWithUnequalDiameters() {
        val random = Random(1)
        repeat(1500) { n ->
            val nx = random.nextInt(1, 7)
            val ny = random.nextInt(1, 7)
            val pitch = 10.0
            val common = random.nextInt(10, 60) / 10.0
            val holes = (0 until ny).flatMap { j -> (0 until nx).map { i -> HoleSpec(8.0 + pitch * i, 7.0 + pitch * j, common) } }.toMutableList()
            val odd = random.nextInt(holes.size)
            holes[odd] = holes[odd].copy(diameter = random.nextInt(10, 90) / 10.0)
            assertCaps(16.0 + pitch * (nx - 1), 14.0 + pitch * (ny - 1), holes, 0.05, "odd diameter $n")
        }
    }

    @Test fun jitteredGrids() {
        val random = Random(2)
        repeat(1500) { n ->
            val nx = random.nextInt(1, 7)
            val ny = random.nextInt(1, 7)
            val holes = (0 until ny).flatMap { j ->
                (0 until nx).map { i ->
                    // Rounded to 0.5 mm so that rows, columns and rims still line up now and then.
                    fun jitter() = random.nextInt(-4, 5) / 2.0
                    HoleSpec(10.0 + 12 * i + jitter(), 10.0 + 12 * j + jitter(), random.nextInt(2, 14) / 2.0)
                }
            }
            assertCaps(20.0 + 12 * (nx - 1), 20.0 + 12 * (ny - 1), holes, 0.05, "jittered $n")
        }
    }

    @Test fun scatteredHoles() {
        val random = Random(3)
        repeat(1500) { n ->
            val l = 40.0
            val holes = mutableListOf<HoleSpec>()
            val wanted = random.nextInt(2, 13)
            repeat(400) {
                if (holes.size < wanted) {
                    val d = random.nextInt(100, 1300) / 100.0
                    val r = d / 2
                    val x = random.nextInt((r * 100).toInt() + 2, ((l - r) * 100).toInt() - 2) / 100.0
                    val y = random.nextInt((r * 100).toInt() + 2, ((l - r) * 100).toInt() - 2) / 100.0
                    if (holes.all { hypot(it.cx - x, it.cy - y) - r - it.diameter / 2 > 0.01 }) holes += HoleSpec(x, y, d)
                }
            }
            assertCaps(l, l, holes, if (n % 10 == 0) Parts.DEFAULT_CHORD_TOL else 0.05, "scattered $n")
        }
    }

    /** An outline that crosses itself has no triangulation: it is refused, never returned with folded triangles. */
    @Test fun aSelfIntersectingOutlineIsRefused() {
        val bowTie = Profile(listOf(Vec2(0.0, 0.0), Vec2(4.0, 0.0), Vec2(1.0, 2.0), Vec2(4.0, 3.0)))
        assertFailsWith<GeometryException> { Triangulator.triangulate(bowTie) }
    }

    /** The thinnest web a plate grid may have, on a plate much longer than the web. */
    @Test fun aThinWebOnALongPlate() {
        assertCaps(10000.0, 10.0, listOf(HoleSpec(5.0, 5.0, 0.2), HoleSpec(5.2011, 5.0, 0.2)), Parts.DEFAULT_CHORD_TOL, "long plate")
    }

    /** Holes that all but touch each other and the edges, on plates up to much longer than they need to be. */
    @Test fun thinWebs() {
        val random = Random(4)
        val web = 0.0011
        repeat(1500) { n ->
            val nx = random.nextInt(1, 7)
            val ny = random.nextInt(1, 4)
            val pitch = random.nextInt(2, 120) / 10.0
            val holes = (0 until ny).flatMap { j ->
                (0 until nx).map { i ->
                    val d = if (random.nextBoolean()) pitch - web else pitch * random.nextInt(1, 10) / 10.0
                    HoleSpec(pitch / 2 + web + pitch * i, pitch / 2 + web + pitch * j, d)
                }
            }
            val longer = listOf(0.0, 300.0, 10000.0)[n % 3]
            assertCaps(pitch * nx + 2 * web + longer, pitch * ny + 2 * web, holes, 0.05, "thin web $n")
        }
    }

    @Test fun sameTrianglesEveryTime() {
        val holes = listOf(HoleSpec(8.0, 17.0, 3.2), HoleSpec(18.0, 17.0, 8.0))
        val a = Parts.plate(26.0, 34.0, 3.0, holes)
        assertEquals(a.triangles.toList(), Parts.plate(26.0, 34.0, 3.0, holes).triangles.toList())
    }
}
