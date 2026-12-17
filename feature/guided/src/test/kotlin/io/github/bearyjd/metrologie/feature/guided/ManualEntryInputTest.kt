package io.github.bearyjd.metrologie.feature.guided

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ManualEntryInputTest {
    @Test fun keepsDigitsAndOneSeparator() {
        assertEquals("12.34", ManualEntryInput.filter("12.34"))
        assertEquals("12.34", ManualEntryInput.filter("1a2.3-4 mm"))
        assertEquals("12.34", ManualEntryInput.filter("12.3.4"), "second separator dropped")
        assertEquals("", ManualEntryInput.filter("abc-"))
    }

    @Test fun commaAndDotAreBothTheSeparatorSoNothingIsSilentlyScaled() {
        assertEquals("12,5", ManualEntryInput.filter("12,5"))
        assertEquals("12.5", ManualEntryInput.filter("12.5"))
        assertEquals("12,51", ManualEntryInput.filter("12,5.1"), "still only one separator")
    }

    @Test fun submissionIsTrimmedRawTextAndNeedsADigit() {
        assertEquals("12,5", ManualEntryInput.submission(" 12,5 "))
        assertNull(ManualEntryInput.submission(""))
        assertNull(ManualEntryInput.submission("."))
    }
}
