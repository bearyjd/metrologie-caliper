package io.github.bearyjd.metrologie

import org.junit.Test
import kotlin.test.assertEquals

class LicencesScreenTest {
    @Test fun theTextIsSplitAtBlankLinesAndNothingElseIsLost() =
        assertEquals(listOf("  a\n b", "c", "d"), paragraphs("\n\n  a\n b\n  \nc\n\n\n\nd\n"))
}
