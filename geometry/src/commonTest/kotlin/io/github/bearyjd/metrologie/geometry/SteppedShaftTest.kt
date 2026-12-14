package io.github.bearyjd.metrologie.geometry

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SteppedShaftTest {
    private val diameters = listOf(18.6, 27.4, 12.2)
    private val lengths = listOf(14.3, 9.7, 21.6)

    @Test fun theMeshIsAClosedSolidWithEveryShoulderInPlace() {
        val mesh = Parts.steppedShaft(diameters, lengths)
        assertTrue(mesh.validate().valid, "${mesh.validate().problems}")
        val volume = PI / 4 * (18.6 * 18.6 * 14.3 + 27.4 * 27.4 * 9.7 + 12.2 * 12.2 * 21.6)
        assertTrue(abs(mesh.signedVolume() - volume) / volume < 1e-3, "${mesh.signedVolume()} $volume")
        val rings = (0 until mesh.vertexCount).map { mesh.vertex(it) }
        for ((radius, z) in listOf(9.3 to 0.0, 9.3 to 14.3, 13.7 to 14.3, 13.7 to 24.0, 6.1 to 24.0, 6.1 to 45.6))
            assertTrue(rings.any { abs(it.z - z) < 1e-9 && abs(hypot(it.x, it.y) - radius) < 1e-9 }, "$radius at $z")
        for (v in rings) assertTrue(listOf(0.0, 14.3, 24.0, 45.6).any { abs(v.z - it) < 1e-9 }, "z ${v.z}")
    }

    @Test fun aShoulderThinnerThanTheChordToleranceStillMeshes() {
        val mesh = Parts.steppedShaft(listOf(40.0, 39.998, 40.0), listOf(0.001, 0.001, 0.001))
        assertTrue(mesh.validate().valid, "${mesh.validate().problems}")
    }

    @Test fun impossibleShaftsThrow() {
        assertFailsWith<GeometryException> { Parts.steppedShaft(listOf(10.0), listOf(5.0)) }
        assertFailsWith<GeometryException> { Parts.steppedShaft(listOf(10.0, 8.0), listOf(5.0)) }
        assertFailsWith<GeometryException> { Parts.steppedShaft(listOf(10.0, 10.0), listOf(5.0, 5.0)) }
        assertFailsWith<GeometryException> { Parts.steppedShaft(listOf(10.0, 8.0), listOf(5.0, 0.0)) }
        assertFailsWith<GeometryException> { Parts.steppedShaft(listOf(10.0, -8.0), listOf(5.0, 5.0)) }
    }
}
