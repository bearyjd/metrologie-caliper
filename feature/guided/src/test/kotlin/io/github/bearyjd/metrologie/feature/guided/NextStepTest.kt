package io.github.bearyjd.metrologie.feature.guided

import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.PlanItemId
import io.github.bearyjd.metrologie.core.model.PlanRole
import io.github.bearyjd.metrologie.core.model.PlanStatus
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.session.ExportReadiness
import io.github.bearyjd.metrologie.session.GuidanceItem
import io.github.bearyjd.metrologie.session.ParameterView
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class NextStepTest {
    private fun item(id: String, label: String) = GuidanceItem(
        PlanItemId(id), PlanRole.REQUIRED, PlanStatus.PENDING, label, "stock", "len_L", ContactMode.OUTSIDE,
        "", null, emptyList(), "", null, null, null, emptyList(), emptyList(), emptyList(), null, false,
    )

    private fun param(name: String, label: String, determined: Boolean) = ParameterView(name, label, 60.0, 1.0, ValueClass.MEASURED, determined)
    private val ready = ExportReadiness(true, emptyList(), true, "")
    private val notReady = ExportReadiness(false, listOf("L is not determined"), true, "")

    private fun g(params: List<ParameterView>, active: GuidanceItem? = null, queue: List<GuidanceItem> = emptyList(), status: ModelStatus = ModelStatus.DETERMINED_UNVERIFIED) =
        previewState().guidance!!.copy(parameters = params, active = active, queue = queue, status = status)

    private val all = listOf(param("L", "length", true), param("W", "width", true), param("T", "height", true))

    @Test fun allThreeConfirmedOffersTheCase() {
        assertEquals(NextStep.SeeCase, NextStep.of(g(all), ready))
        // An optional repeat still waiting does not hide the button.
        assertEquals(NextStep.SeeCase, NextStep.of(g(all, active = item("a", "length again")), ready))
    }

    @Test fun determinedPartWithoutACaseOffersNoCaseButton() {
        assertEquals(NextStep.DeterminedNoCase, NextStep.of(g(all), ready, makesCase = false))
        assertEquals(NextStep.SeeCase, NextStep.of(g(all), ready, makesCase = true))
        assertEquals(NextStep.Blocked(listOf("L is not determined")), NextStep.of(g(all, status = ModelStatus.INCONSISTENT), notReady, makesCase = false))
    }

    @Test fun missingLengthIsNamedAndTheNextMeasurementOffered() {
        val q = item("q", "length")
        val n = NextStep.of(g(listOf(param("L", "length", false), param("W", "width", true), param("T", "height", true)), queue = listOf(q)), notReady)
        assertIs<NextStep.Missing>(n)
        assertEquals(listOf("length"), n.labels)
        assertEquals(q, n.offer)
    }

    @Test fun missingLabelsUsePlateEdgeNamesOnAPlate() {
        val n = NextStep.of(g(listOf(param("L", "hole 1 to datum edge B", false))), notReady, plate = true)
        assertIs<NextStep.Missing>(n)
        assertEquals(listOf("hole 1 to edge B"), n.labels)
    }

    @Test fun missingWithNothingLeftToAskIsStillNamedNotSilent() {
        val n = NextStep.of(g(listOf(param("L", "length", false), param("W", "width", true))), notReady)
        assertIs<NextStep.Missing>(n)
        assertNull(n.offer)
        assertEquals(listOf("length"), n.labels)
    }

    @Test fun whileAReadingIsAskedAndDimensionsMissingTheAskCardStays() {
        assertEquals(NextStep.Measure, NextStep.of(g(listOf(param("L", "length", false)), active = item("a", "length")), notReady))
    }

    @Test fun determinedButRefusedExplainsWhy() {
        val n = NextStep.of(g(all, status = ModelStatus.INCONSISTENT), ExportReadiness(false, listOf("readings disagree"), true, ""))
        assertEquals(NextStep.Blocked(listOf("readings disagree")), n)
    }

    @org.junit.Test fun caseFilesAreRecognisedOnlyForPhoneCase() {
        org.junit.Assert.assertTrue(hasCaseFiles(listOf("exports/e1/readings.csv", "exports/e1/p_phone_case.stl")))
        org.junit.Assert.assertFalse(hasCaseFiles(listOf("exports/e1/plate.scad", "exports/e1/plate.stl")))
        org.junit.Assert.assertFalse(hasCaseFiles(emptyList()))
    }
}
