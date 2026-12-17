package io.github.bearyjd.metrologie.feature.guided

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ManualEntryInputTest {
    @Test fun keepsDigitsAndOneSeparator() {
        assertEquals("12.34", ManualEntryInput.filter("12.34"))
        assertEquals("12.34", ManualEntryInput.filter("1a2.3-4 mm"))
        assertEquals("12.34", ManualEntryInput.filter("12.3.4"), "second separator dropped")
        assertEquals("", ManualEntryInput.filter("abc-"))
    }

    @Test fun commaOnlyWhereTheLocaleUsesIt() {
        assertEquals("125", ManualEntryInput.filter("12,5", '.'), "dot locale: comma is not a separator")
        assertEquals("12,5", ManualEntryInput.filter("12,5", ','), "raw text kept as typed")
        assertEquals("12,51", ManualEntryInput.filter("12,5.1", ','), "still only one separator")
    }

    @Test fun submissionIsTrimmedRawTextAndNeedsADigit() {
        assertEquals("12,5", ManualEntryInput.submission(" 12,5 "))
        assertNull(ManualEntryInput.submission(""))
        assertNull(ManualEntryInput.submission("."))
    }

    @Test fun priorRangeOnlyForARealPrior() {
        assertNull(ManualEntryInput.priorRange(null, null))
        assertNull(ManualEntryInput.priorRange(20.0, null))
        assertNull(ManualEntryInput.priorRange(null, 0.5))
        assertNull(ManualEntryInput.priorRange(20.0, 0.0))
        assertNull(ManualEntryInput.priorRange(20.0, Double.NaN))
        val r = assertNotNull(ManualEntryInput.priorRange(20.0, 1.0))
        assertTrue("17" in r && "23" in r, r)
    }
}
