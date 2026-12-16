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
        val m = CaseMesh.build(150.0, 72.0, 8.0) // default step: hundreds of thousands of triangles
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
}
