package io.github.bearyjd.metrologie.geometry

import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class BoredCylinderTest {
    private fun assertNear(want: Double, got: Double, tolerance: Double) = assertTrue(kotlin.math.abs(want - got) <= tolerance, "$want != $got")

    /** Radii of the vertices at height [z], rounded so that equal rings collapse. */
    private fun radii(m: Mesh, z: Double): List<Double> = (0 until m.vertexCount).map { m.vertex(it) }.filter { kotlin.math.abs(it.z - z) < 1e-9 }
        .map { kotlin.math.round(hypot(it.x, it.y) * 1e6) / 1e6 }.distinct().sorted()

    private fun area(radius: Double, outerRadius: Double) = Profiles.inscribedArea(radius, Profiles.circleSegments(outerRadius, 0.005))

    @Test fun aThroughBoreLeavesATube() {
        val m = Parts.cylinder(31.6, 47.2, bore = 18.4)
        assertTrue(m.validate().valid, "${m.validate().problems}")
        assertNear((area(15.8, 15.8) - area(9.2, 15.8)) * 47.2, m.signedVolume(), 1e-6)
        for (z in listOf(0.0, 47.2)) assertEquals(listOf(9.2, 15.8), radii(m, z))
        val b = m.bounds()
        assertEquals(Vec3(-15.8, -15.8, 0.0), b.min)
        assertEquals(Vec3(15.8, 15.8, 47.2), b.max)
    }

    @Test fun aBlindBoreOpensAtTheTopAndHasAFlatFloor() {
        val m = Parts.cylinder(31.6, 47.2, bore = 18.4, boreDepth = 29.8)
        assertTrue(m.validate().valid, "${m.validate().problems}")
        assertNear(area(15.8, 15.8) * 47.2 - area(9.2, 15.8) * 29.8, m.signedVolume(), 1e-6)
        assertEquals(listOf(0.0, 15.8), radii(m, 0.0))
        assertEquals(listOf(0.0, 9.2), radii(m, 47.2 - 29.8))
        assertEquals(listOf(9.2, 15.8), radii(m, 47.2))
    }

    @Test fun wallsThinnerThanTheChordToleranceStayASolid() {
        for (depth in listOf(null, 39.999)) {
            val m = Parts.cylinder(30.0, 40.0, bore = 29.998, boreDepth = depth)
            assertTrue(m.validate().valid, "$depth ${m.validate().problems}")
        }
        val pin = Parts.cylinder(30.0, 40.0, bore = 0.002, boreDepth = 5.0)
        assertTrue(pin.validate().valid, "${pin.validate().problems}")
    }

    @Test fun impossibleBoresAreRefused() {
        assertFailsWith<GeometryException> { Parts.cylinder(30.0, 40.0, bore = 30.0) }
        assertFailsWith<GeometryException> { Parts.cylinder(30.0, 40.0, bore = 0.0) }
        assertFailsWith<GeometryException> { Parts.cylinder(30.0, 40.0, bore = 10.0, boreDepth = 40.0) }
        assertFailsWith<GeometryException> { Parts.cylinder(30.0, 40.0, bore = 10.0, boreDepth = 0.0) }
        assertFailsWith<GeometryException> { Parts.cylinder(30.0, 40.0, boreDepth = 10.0) }
        assertFailsWith<GeometryException> { Parts.cylinder(30.0, 40.0, bore = Double.NaN) }
        assertFailsWith<GeometryException> { Parts.cylinder(Double.NaN, 40.0, bore = 10.0) }
    }
}
