package io.github.bearyjd.metrologie.feature.projects

import io.github.bearyjd.metrologie.core.model.ValueSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class PhoneSpecTest {
    @Test fun plausibleSpecBecomesUserAssumptionPriors() {
        val s = PhoneSpec("Example phone", 160.0, 76.0, 8.5)
        assertNull(s.problem())
        val p = s.blockPriors()
        assertEquals(setOf("L", "W", "T"), p.keys)
        assertEquals(160.0, p.getValue("L").mm, 0.0)
        assertEquals(3.2, p.getValue("L").sigmaMm, 1e-9)
        assertEquals(1.5, p.getValue("T").sigmaMm, 1e-9)
        assertEquals(ValueSource.USER_ASSUMPTION, p.getValue("W").source)
    }

    @Test fun implausibleSizesAreRefused() {
        for (s in listOf(PhoneSpec("x", 16.0, 7.6, 0.85), PhoneSpec("x", 160.0, 170.0, 8.0), PhoneSpec("x", 160.0, 76.0, 0.0),
            PhoneSpec("x", Double.NaN, 76.0, 8.0), PhoneSpec(" ", 160.0, 76.0, 8.0))) {
            assertNotNull(s.problem(), s.toString())
            assertThrows(IllegalArgumentException::class.java) { s.blockPriors() }
        }
    }
}

class PhoneCaseRequestTest {
    @Test fun blankIsAPlainBlockWithoutPriors() {
        val r = phoneCaseRequest("", "", "", "")!!
        assertEquals("block", r.templateId); assertEquals(true, r.priors.isEmpty()); assertEquals("Phone case", r.partName)
    }
    @Test fun typedSizesBecomeAssumptionPriorsAndCommasWork() {
        val r = phoneCaseRequest("Example", "160,2", "76", "8.5")!!
        assertEquals(setOf("L", "W", "T"), r.priors.keys); assertEquals(160.2, r.priors.getValue("L").mm, 0.0); assertEquals("Example case", r.partName)
    }
    @Test fun partialOrImplausibleIsRefused() {
        assertNull(phoneCaseRequest("x", "160", "", ""))
        assertNull(phoneCaseRequest("x", "16", "7", "0.8"))
        assertNull(phoneCaseRequest("x", "abc", "76", "8"))
        assertNotNull(phoneCaseProblem("x", "160", "", ""))
    }
}
