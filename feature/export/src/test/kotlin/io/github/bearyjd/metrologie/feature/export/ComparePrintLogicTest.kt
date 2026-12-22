package io.github.bearyjd.metrologie.feature.export

import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.session.ComparableDimension
import io.github.bearyjd.metrologie.session.ExportFileView
import io.github.bearyjd.metrologie.session.ExportSummary
import io.github.bearyjd.metrologie.session.ExportView
import io.github.bearyjd.metrologie.session.PrintComparison
import io.github.bearyjd.metrologie.session.PrintComparisonResult
import io.github.bearyjd.metrologie.session.PrintValueOrigin
import io.github.bearyjd.metrologie.session.ProjectListItem
import io.github.bearyjd.metrologie.session.SessionViewState
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComparePrintLogicTest {
    private val length = ComparableDimension("L", "length", 60.12, ValueClass.MEASURED, true)
    private fun diff(typed: String) = PrintComparison.compare(length, typed) as PrintComparisonResult.Difference

    @Test fun signAndWordsAgree() {
        assertEquals("+0.180", signedMm(diff("60.30").differenceMm))
        assertEquals(R.string.compare_larger, differenceText(diff("60.30")))
        assertEquals("-0.220", signedMm(diff("59.90").differenceMm))
        assertEquals(R.string.compare_smaller, differenceText(diff("59.90")))
        assertEquals("0.000", signedMm(diff("60.12").differenceMm))
        assertEquals(R.string.compare_same, differenceText(diff("60.12")))
    }

    @Test fun everyNumberThatIsNotTheModelsHasItsOwnLabel() {
        assertEquals(PrintValueOrigin.entries.size, PrintValueOrigin.entries.map { originText(it) }.toSet().size)
        assertTrue("typed by you" in string("compare_origin_typed"))
        assertTrue("calculated" in string("compare_origin_calculated"))
    }

    @Test fun theLabelSaysThatThisIsNotAValidation() {
        assertTrue("not a validation" in string("compare_not_validation_title"))
        assertTrue("no pass or fail" in string("compare_not_validation_body"))
        assertTrue("never becomes a reading of your part" in string("compare_not_stored"))
    }

    @Test fun aPrintedCaseIsNotComparedWithTheObjectsSizes() {
        fun project(template: String) = SessionViewState.EMPTY.copy(project = ProjectListItem("p", "Part", template, "", false))
        assertFalse(caseNoteNeeded(project("plate_rect_holes_2x2")))
        assertTrue(caseNoteNeeded(project("block")))
        val withCase = ExportSummary("e", "exports/e/", listOf(ExportFileView("exports/e/part_outline_case.stl", "MESH", 1, "")), true, "")
        assertTrue(caseNoteNeeded(project("other").copy(export = ExportView(last = withCase))))
    }

    /** The English text as shipped. Unit tests run in the module's directory. */
    private fun string(name: String): String =
        Regex("<string name=\"$name\">(.*?)</string>").find(File("src/main/res/values/strings.xml").readText())!!.groupValues[1]
}
