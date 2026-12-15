package io.github.bearyjd.metrologie.feature.export

import io.github.bearyjd.metrologie.export.CaseCutout
import io.github.bearyjd.metrologie.export.CaseSketch
import io.github.bearyjd.metrologie.export.CutoutRole
import io.github.bearyjd.metrologie.session.CaseSize
import io.github.bearyjd.metrologie.session.ExportFileView
import io.github.bearyjd.metrologie.session.ExportReadiness
import io.github.bearyjd.metrologie.session.ExportSummary
import io.github.bearyjd.metrologie.session.ExportView
import io.github.bearyjd.metrologie.session.SessionViewState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportLogicTest {
    private fun state(readiness: ExportReadiness, refusal: List<String> = emptyList(), last: ExportSummary? = null) =
        SessionViewState.EMPTY.copy(export = ExportView(readiness, last, refusal))

    private val ready = ExportReadiness(true, emptyList(), false, "")

    @Test fun defaultSelectionRequestsEverythingAndLabelsPlaceholder() {
        val r = toRequest(ExportSelection(), phoneCase = true)
        assertTrue(r.scripts && r.drawings && r.meshes && r.readings)
        assertFalse(r.refusePlaceholder)
    }

    @Test fun togglingMapsToRequestFlags() {
        val s = ExportSelection(refusePlaceholder = true).toggled(ExportGroup.MESHES).toggled(ExportGroup.SCRIPTS)
        val r = toRequest(s, phoneCase = false)
        assertFalse(r.meshes)
        assertFalse(r.scripts)
        assertTrue(r.drawings && r.readings)
        assertTrue(r.refusePlaceholder)
        assertTrue(toRequest(s.toggled(ExportGroup.MESHES), phoneCase = false).meshes)
    }

    @Test fun triggerNeedsReadinessAndAChoice() {
        assertTrue(canTrigger(state(ready), ExportSelection()))
        assertFalse(canTrigger(state(ready.copy(canExport = false)), ExportSelection()))
        assertFalse(canTrigger(state(ready), ExportSelection(groups = emptySet())))
    }

    @Test fun placeholderWarningFollowsReadinessOrLastBundle() {
        assertFalse(placeholderWarningRequired(state(ready)))
        assertTrue(placeholderWarningRequired(state(ready.copy(labelledPlaceholder = true))))
        val last = ExportSummary("e", "exports/e/", emptyList(), true, "")
        assertTrue(placeholderWarningRequired(state(ready, last = last)))
    }

    @Test fun reasonsMergeRefusalAndBlockersWithoutDuplicates() {
        val blocked = ExportReadiness(false, listOf("b", "a"), false, "")
        assertEquals(listOf("a", "b"), refusalReasons(state(blocked, refusal = listOf("a"))))
        assertEquals(listOf("r"), refusalReasons(state(ready, refusal = listOf("r", " "))))
        assertTrue(refusalReasons(state(ready)).isEmpty())
    }

    @Test fun shaPrefixAndFileName() {
        assertEquals("abcdef012345", shaPrefix("ABCDEF0123456789"))
        assertEquals("ab", shaPrefix("ab"))
        assertEquals("plate.svg", fileName("sub/dir/plate.svg"))
        assertEquals("x", fileName("x"))
    }

    @Test fun sizeText() {
        assertEquals("999 B", sizeText(999))
        assertEquals("1.0 KiB", sizeText(1024))
        assertEquals("1.5 KiB", sizeText(1536))
        assertEquals("2.0 MiB", sizeText(2 * 1024 * 1024))
    }

    @Test fun filesSortedByPathAndLevelsMapped() {
        val files = listOf(ExportFileView("b.csv", "DATA", 1, "x"), ExportFileView("a.scad", "PARAMETRIC_SCRIPT", 1, "y"))
        assertEquals(listOf("a.scad", "b.csv"), sortedFiles(files).map { it.path })
        assertEquals(LevelKind.DATA, levelKind("DATA"))
        assertNull(levelKind("SOMETHING_NEW"))
    }

    @Test fun everyFormatBelongsToAGroupShownToTheUser() {
        assertEquals(ExportGroup.entries.toSet(), ExportFormat.entries.map { it.group }.toSet())
    }

    @Test fun theAppDoesNotAskForTheCaseThreeMf() {
        assertFalse(toRequest(ExportSelection(), phoneCase = true).caseThreeMf)
    }

    private val sketch = CaseSketch(9.0, listOf(CaseCutout(CutoutRole.CAMERA, -30.0, -20.0, -10.0, -5.0)))

    @Test fun aSketchGoesIntoThePhoneCaseRequestAsConfirmed() {
        val r = toRequest(ExportSelection(caseSketch = sketch), phoneCase = true)
        assertEquals(sketch, r.caseSketch)
        assertTrue(r.caseSketchConfirmed)
    }

    @Test fun noSketchOrNoPhoneCaseSendsNoSketchAndNoConfirmation() {
        val none = toRequest(ExportSelection(), phoneCase = true)
        assertNull(none.caseSketch)
        assertFalse(none.caseSketchConfirmed)
        val plate = toRequest(ExportSelection(caseSketch = sketch), phoneCase = false)
        assertNull(plate.caseSketch)
        assertFalse(plate.caseSketchConfirmed)
    }

    @Test fun theSketchOfferFollowsTheMeasuredSizeAndTheConfirmation() {
        val withSize = ready.copy(phoneCase = true, caseSize = CaseSize(80.0, 50.0))
        assertEquals(SketchOffer.MEASURE_FIRST, sketchOffer(ready.copy(phoneCase = true), ExportSelection()))
        assertEquals(SketchOffer.AVAILABLE, sketchOffer(withSize, ExportSelection()))
        assertEquals(SketchOffer.CONFIRMED, sketchOffer(withSize, ExportSelection(caseSketch = sketch)))
    }
}
