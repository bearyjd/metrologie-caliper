package io.github.bearyjd.metrologie.feature.projects

import io.github.bearyjd.metrologie.perception.shape.RoughSizes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoPriorsTest {
    private fun sizes(l: Double, w: Double, holes: List<Double> = emptyList()) = RoughSizes(l, w, holes, 3.0)

    @Test fun blockGetsLengthAndWidthOnly() {
        val p = PhotoPriors.forTemplate("block", sizes(80.0, 50.0))
        assertEquals(setOf("L", "W"), p.keys)
        assertTrue("pulled below the apparent size (parallax only ever enlarges)", p.getValue("L").mm < 80.0)
        assertTrue("sigma is wide", p.getValue("L").sigmaMm >= 0.15 * p.getValue("L").mm)
    }

    @Test fun plateUsesTheSharedHoleDiameterForAGridAndTheSingleHoleNameOtherwise() {
        val s = sizes(90.0, 60.0, listOf(10.0, 10.5, 9.8, 10.2))
        val grid = PhotoPriors.forTemplate("plate_rect_holes", s, 2, 2)
        assertTrue("d" in grid && "d_0_0" in grid && "d_1_1" in grid)
        assertTrue("d_0_0" in PhotoPriors.forTemplate("plate_rect_holes", sizes(90.0, 60.0, listOf(10.0)), 1, 1))
    }

    @Test fun mixedHoleSizesGiveNoHolePrior() {
        val p = PhotoPriors.forTemplate("plate_rect_holes", sizes(90.0, 60.0, listOf(5.0, 12.0)))
        assertFalse("d" in p)
    }

    @Test fun roundViewGivesADiameterAndSideViewDoesNot() {
        assertEquals(setOf("D"), PhotoPriors.forTemplate("cylinder", sizes(40.0, 39.0)).keys)
        assertEquals(setOf("D", "Di"), PhotoPriors.forTemplate("cylinder_hollow", sizes(40.0, 40.0, listOf(12.0))).keys)
        assertTrue("bore not seen: no inconsistent diameter alone", PhotoPriors.forTemplate("cylinder_hollow", sizes(40.0, 40.0)).isEmpty())
        assertTrue(PhotoPriors.forTemplate("cylinder", sizes(80.0, 30.0)).isEmpty())
    }

    @Test fun ambiguousTemplatesGetNoPriors() {
        assertTrue(PhotoPriors.forTemplate("l_bracket", sizes(60.0, 40.0)).isEmpty())
        assertTrue(PhotoPriors.forTemplate("stepped_shaft", sizes(100.0, 20.0)).isEmpty())
    }
}
