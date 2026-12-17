package io.github.bearyjd.metrologie.feature.guided

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ManualEntryInputTest {
    @Test fun typedKeysAreGated() {
        assertEquals("12", ManualEntryInput.accept("1", "12"))
        assertEquals("1", ManualEntryInput.accept("1", "1a"), "letter refused")
        assertEquals("1", ManualEntryInput.accept("1", "1-"), "sign refused")
        assertEquals("1.", ManualEntryInput.accept("1", "1."))
        assertEquals("1,", ManualEntryInput.accept("1", "1,"))
        assertEquals("1.2", ManualEntryInput.accept("1.2", "1.2."), "second separator key refused")
        assertEquals("1.2", ManualEntryInput.accept("1.2", "1.2,"), "mixed second separator key refused")
        assertEquals("1", ManualEntryInput.accept("1.", "1"), "deletion allowed")
        assertEquals("", ManualEntryInput.accept("1", ""))
    }

    @Test fun multiCharacterEditsAreKeptVerbatimForTheParser() {
        assertEquals("1.5 in", ManualEntryInput.accept("", "1.5 in"), "unit kept, not stripped to mm")
        assertEquals("0.5\"", ManualEntryInput.accept("", "0.5\""))
        assertEquals("1,234.5", ManualEntryInput.accept("", "1,234.5"), "ambiguous grouping not merged")
        assertEquals("1.2.3", ManualEntryInput.accept("", "1.2.3"))
    }

    @Test fun submissionIsTrimmedRawTextAndNeedsADigit() {
        assertEquals("12,5", ManualEntryInput.submission(" 12,5 "))
        assertEquals("1.5 in", ManualEntryInput.submission("1.5 in"))
        assertNull(ManualEntryInput.submission(""))
        assertNull(ManualEntryInput.submission("."))
    }
}
