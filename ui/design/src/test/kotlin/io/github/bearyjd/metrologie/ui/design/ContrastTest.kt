package io.github.bearyjd.metrologie.ui.design

import androidx.compose.ui.graphics.Color
import org.junit.Test
import kotlin.math.pow
import kotlin.test.assertTrue

/** WCAG 2.x contrast of the app's own text/surface pairs (UI_PLAN: 4.5:1 text, 3:1 graphics). Measured on the colour values, not on screenshots. */
class ContrastTest {
    private fun lum(c: Color): Double {
        fun ch(v: Float): Double { val x = v.toDouble(); return if (x <= 0.03928) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * ch(c.red) + 0.7152 * ch(c.green) + 0.0722 * ch(c.blue)
    }
    private fun ratio(a: Color, b: Color): Double { val l1 = lum(a); val l2 = lum(b); return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05) }

    @Test fun lightPairsMeetTextContrast() {
        val s = lightSchemeForTest()
        for ((n, p) in listOf("onSurface/surface" to (s.onSurface to s.surface), "onPrimary/primary" to (s.onPrimary to s.primary), "onPrimaryContainer/primaryContainer" to (s.onPrimaryContainer to s.primaryContainer),
            "onSurfaceVariant/surfaceVariant" to (s.onSurfaceVariant to s.surfaceVariant), "primary/primaryContainer" to (s.primary to s.primaryContainer), "primary/surface" to (s.primary to s.surface)))
            assertTrue(ratio(p.first, p.second) >= 4.5, "$n light ${ratio(p.first, p.second)}")
    }

    @Test fun darkPairsMeetTextContrast() {
        val s = darkSchemeForTest()
        for ((n, p) in listOf("onSurface/surface" to (s.onSurface to s.surface), "onPrimary/primary" to (s.onPrimary to s.primary), "onPrimaryContainer/primaryContainer" to (s.onPrimaryContainer to s.primaryContainer),
            "onSurfaceVariant/surfaceVariant" to (s.onSurfaceVariant to s.surfaceVariant), "primary/primaryContainer" to (s.primary to s.primaryContainer), "primary/surface" to (s.primary to s.surface)))
            assertTrue(ratio(p.first, p.second) >= 4.5, "$n dark ${ratio(p.first, p.second)}")
    }

    @Test fun outlineIsVisibleAsAGraphic() {
        assertTrue(ratio(lightSchemeForTest().outline, lightSchemeForTest().surface) >= 3.0)
        assertTrue(ratio(darkSchemeForTest().outline, darkSchemeForTest().surface) >= 3.0)
    }

    @Test fun confirmedTextReadableOnSurfaces() {
        assertTrue(ratio(lightMetrologieColors().confirmedText, lightSchemeForTest().surface) >= 4.5, "light confirmed text")
        assertTrue(ratio(darkMetrologieColors().confirmedText, darkSchemeForTest().surface) >= 4.5, "dark confirmed text")
    }

    @Test fun readoutTonesReadableOnEveryCardItSitsOn() {
        // Grey (unconfirmed / live) and green (confirmed) readout text on the surface and on the live card's surfaceVariant; 64 sp is large text but 4.5:1 is asserted anyway.
        for ((n, c) in listOf("light" to (lightMetrologieColors() to lightSchemeForTest()), "dark" to (darkMetrologieColors() to darkSchemeForTest()))) {
            val (m, s) = c
            for (bg in listOf(s.surface, s.surfaceVariant)) {
                assertTrue(ratio(s.onSurfaceVariant, bg) >= 4.5, "$n grey readout")
                assertTrue(ratio(m.confirmedText, bg) >= 4.5, "$n confirmed readout")
            }
        }
    }
}
