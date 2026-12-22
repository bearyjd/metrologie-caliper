package io.github.bearyjd.metrologie.geometry

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class RevolveTest {
    private val tube = listOf(Vec2(4.0, 0.0), Vec2(5.0, 0.0), Vec2(5.0, 7.0), Vec2(4.0, 7.0))
    private val solid = listOf(Vec2(0.0, 0.0), Vec2(5.0, 0.0), Vec2(5.0, 7.0), Vec2(0.0, 7.0))

    @Test fun volumeIsOffByOneFactorForEveryShape() {
        val n = 64
        val factor = n / (2 * PI) * sin(2 * PI / n)
        for ((outline, exact) in listOf(tube to PI * (25 - 16) * 7, solid to PI * 25 * 7)) {
            val mesh = Revolve.revolve(outline, n)
            assertTrue(mesh.validate().valid, "${mesh.validate().problems}")
            assertEquals(factor, mesh.signedVolume() / exact, 1e-12)
            assertEquals(Bounds3(Vec3(-5.0, -5.0, 0.0), Vec3(5.0, 5.0, 7.0)), mesh.bounds())
        }
    }

    @Test fun aSolidCylinderIsTheOneTheExtrusionMakes() {
        val n = Profiles.circleSegments(5.0, 0.005)
        val turned = Revolve.revolve(solid, n); val extruded = Parts.cylinder(10.0, 7.0)
        assertTrue(abs(turned.signedVolume() - extruded.signedVolume()) < 1e-9)
    }

    @Test fun badOutlinesAreRefused() {
        assertFailsWith<GeometryException> { Revolve.revolve(tube.reversed(), 64) }
        assertFailsWith<GeometryException> { Revolve.revolve(tube + tube.last(), 64) }
        assertFailsWith<GeometryException> { Revolve.revolve(tube.map { Vec2(it.x - 4.5, it.y) }, 64) }
        assertFailsWith<GeometryException> { Revolve.revolve(tube.take(2), 64) }
        assertFailsWith<GeometryException> { Revolve.revolve(tube, 63) }
    }
}
