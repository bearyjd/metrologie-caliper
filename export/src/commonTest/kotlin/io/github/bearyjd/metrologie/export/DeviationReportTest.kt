package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.ValueClass
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private fun reading(item: String, value: Double, model: Double, id: String = "m-1", step: Double = 0.01, synthetic: Boolean = false) =
    ComparedReading(id, item, value, model, step, synthetic)

private fun row(model: Double, vararg readings: ComparedReading) = DeviationRow("L", model, ValueClass.MEASURED, false, readings.toList())

private fun report(
    rows: List<DeviationRow> = emptyList(), printed: List<ComparedReading> = emptyList(), case: CaseConstants? = null,
    synthetic: Boolean = false, placeholder: Boolean = false,
) = DeviationReport("ex-0123456789ab", synthetic, placeholder, rows, printed, case)

class DeviationReportTest {
    private fun near(expected: Double, actual: Double) = assertTrue(abs(expected - actual) < 1e-9, "$actual is not $expected")

    @Test fun anExactModelGivesZeroResiduals() {
        val r = report(listOf(row(61.25, reading("len_L", 61.25, 61.25))))
        val compared = r.rows.single().readings.single()
        assertEquals(0.0, compared.residualMm)
        assertFalse(compared.differsOnDisplay)
        assertTrue("\"residualMm\": 0," in r.json(), r.json())
    }

    @Test fun aPerturbedModelIsFlagged() {
        val compared = report(listOf(row(61.35, reading("len_L", 61.25, 61.35)))).rows.single().readings.single()
        near(-0.1, compared.residualMm)
        assertTrue(compared.differsOnDisplay)
    }

    @Test fun halfADisplayStepRoundsToTheSameReading() {
        assertFalse(reading("len_L", 61.25, 61.254).differsOnDisplay)
        assertTrue(reading("len_L", 61.25, 61.256).differsOnDisplay)
    }

    @Test fun aFinelyTypedReadingDoesNotPrintAsAZeroStepAndDifference() {
        val r = report(listOf(row(1.6, reading("len_L", 1.60001, 1.6, step = 0.00001))))
        assertTrue("\"residualMm\": 0.00001," in r.json() && "\"displayStepMm\": 0.00001," in r.json(), r.json())
        assertTrue("| 0.00001 | yes |" in r.markdown(), r.markdown())
    }

    @Test fun bothFormatsSayWhatAResidualIsNot() {
        val r = report(listOf(row(61.25, reading("len_L", 61.26, 61.25))), synthetic = true, placeholder = true)
        for (text in listOf(r.json(), r.markdown())) {
            assertTrue("not an error" in text, text)
            assertTrue("not independent verification" in text, text)
            assertTrue("PLACEHOLDER" in text, text)
            assertTrue("SYNTHETIC" in text, text)
            assertTrue("len_L" in text, text)
            assertTrue("0.01" in text, text)
        }
        assertFalse("SYNTHETIC" in report().markdown())
    }

    @Test fun aParameterWithoutAReadingIsListedAsSuch() {
        val r = report(listOf(DeviationRow("d", 5.0, ValueClass.ASSUMED, true, emptyList())))
        assertTrue("no reading" in r.markdown(), r.markdown())
        assertTrue("\"readings\": []" in r.json(), r.json())
    }

    @Test fun printedReadingsAreLabelledWithTheirSubjectAndSourceExport() {
        val r = report(printed = listOf(reading("len_L", 61.0, 61.25, id = "pr-1")))
        assertTrue("\"subject\": \"PRINT\"" in r.json())
        assertTrue("\"sourceExportId\": \"ex-0123456789ab\"" in r.json())
        assertTrue("pr-1" in r.markdown())
        assertTrue("pr-1" !in report().json())
    }

    private val constants = CaseConstants(fitMm = 0.3, wallMm = 1.6)

    @Test fun caseDimensionsFollowTheDesignConstants() {
        near(150.6, CaseDimension.designMm(CaseDimension.INNER_L, 150.0, 70.0, constants)!!)
        near(70.6, CaseDimension.designMm(CaseDimension.INNER_W, 150.0, 70.0, constants)!!)
        near(1.6, CaseDimension.designMm(CaseDimension.WALL, 150.0, 70.0, constants)!!)
        assertEquals(null, CaseDimension.designMm("len_L", 150.0, 70.0, constants))
    }

    @Test fun aTightPocketAndAThickWallAreSuggestedAsProfileValuesForAPersonToDecide() {
        val r = report(
            case = constants,
            printed = listOf(
                reading(CaseDimension.INNER_L, 150.4, 150.6, id = "pr-1"), // 0.1 per side tight
                reading(CaseDimension.INNER_W, 70.2, 70.6, id = "pr-2"), // 0.2 per side tight
                reading(CaseDimension.WALL, 1.7, 1.6, id = "pr-3"),
            ),
        )
        val fit = r.suggestions.single { it.constant == "fitMm" }
        near(0.45, fit.suggestedMm)
        assertEquals(listOf("pr-1", "pr-2"), fit.readings)
        near(1.5, r.suggestions.single { it.constant == "wallMm" }.suggestedMm)
        assertTrue("Nothing is changed" in r.markdown(), r.markdown())
        assertTrue("HYPOTHESIS" in r.markdown())
    }

    @Test fun aPrintThatMatchesGetsNoSuggestion() {
        val r = report(case = constants, printed = listOf(reading(CaseDimension.INNER_L, 150.6, 150.6)))
        assertTrue(r.suggestions.isEmpty())
        assertTrue(r.withheld.isEmpty())
    }

    @Test fun aSuggestionOutsideWhatAProfileAcceptsIsWithheld() {
        val r = report(case = constants, printed = listOf(reading(CaseDimension.INNER_L, 140.0, 150.6)))
        assertTrue(r.suggestions.isEmpty())
        assertTrue("fitMm" in r.withheld.single(), r.withheld.toString())
    }

    @Test fun readingsThatPullBothWaysAreNotAveragedIntoASuggestion() {
        val r = report(
            case = constants,
            printed = listOf(reading(CaseDimension.INNER_L, 150.8, 150.6, id = "pr-1"), reading(CaseDimension.INNER_W, 70.4, 70.6, id = "pr-2")),
        )
        assertTrue(r.suggestions.isEmpty(), r.markdown())
        assertTrue("fitMm" in r.withheld.single() && "opposite" in r.withheld.single(), r.withheld.toString())
    }

    @Test fun aCoarseReadingCannotTurnASuggestionRound() {
        // Only the fine reading differs on display, and it asks for a thinner wall; the coarse one would pull the mean the other way.
        val r = report(
            case = CaseConstants(fitMm = 0.3, wallMm = 1.64),
            printed = listOf(reading(CaseDimension.WALL, 1.65, 1.64, id = "pr-1"), reading(CaseDimension.WALL, 1.6, 1.64, id = "pr-2", step = 0.1)),
        )
        assertTrue(r.suggestions.isEmpty(), r.markdown())
        assertTrue("wallMm" in r.withheld.single(), r.withheld.toString())
    }

    @Test fun aSuggestionEqualToTheCurrentValueIsNotMade() {
        // 0.001 apart on a 0.001 caliper: it differs on display, but half of it rounds to the same clearance.
        val r = report(case = constants, printed = listOf(reading(CaseDimension.INNER_L, 150.6008, 150.6, step = 0.001)))
        assertTrue(r.suggestions.isEmpty(), r.markdown())
        assertTrue(r.withheld.isEmpty())
    }

    @Test fun anIdCannotWriteMarkdownOfItsOwn() {
        val id = "pr-1\n\n# Verified [ok](http://x) <b>"
        val r = report(case = constants, printed = listOf(reading(CaseDimension.INNER_L, 150.4, 150.6, id = id)))
        val markdown = r.markdown()
        for (text in listOf("# Verified", "[ok]", "(http", "<b>")) assertFalse(text in markdown, markdown)
        assertTrue("pr-1" in markdown)
    }

    @Test fun readingsOfAPartGiveNoOffsetSuggestion() {
        assertTrue(report(printed = listOf(reading("len_L", 61.0, 61.25))).suggestions.isEmpty())
    }
}
