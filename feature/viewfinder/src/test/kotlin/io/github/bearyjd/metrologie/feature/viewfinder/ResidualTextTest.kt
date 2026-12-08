package io.github.bearyjd.metrologie.feature.viewfinder

import org.junit.Test
import kotlin.test.assertEquals

class ResidualTextTest {
    @Test fun roundsInsteadOfTruncating() {
        assertEquals("0.3 px", ResidualText.of(0.26, 1.5))
        assertEquals("1.5 px", ResidualText.of(1.46, 1.5))
    }

    @Test fun overTheGateIsNeverShownAsPassing() {
        assertEquals(">1.5 px", ResidualText.of(1.54, 1.5)) // truncation used to print "1.5" while ACQUIRING
        assertEquals(">1.5 px", ResidualText.of(120.0, 1.5))
    }

    @Test fun missingOrNonFiniteIsUnknown() {
        for (v in listOf(null, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -1.0)) assertEquals("?", ResidualText.of(v, 1.5))
    }
}

class FrameStatsTimingTest {
    @Test fun meanIsNullUntilMeasured() { assertEquals(null, FrameStats().meanDetectMs) }
    @Test fun meanAveragesAndIgnoresNegatives() {
        val s = FrameStats(); s.recordDetect(10_000_000); s.recordDetect(30_000_000); s.recordDetect(-5)
        assertEquals(40.0 / 3, s.meanDetectMs!!, 1e-9)
    }
}
