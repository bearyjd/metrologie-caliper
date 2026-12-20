package io.github.bearyjd.metrologie.feature.export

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
        val r = toRequest(ExportSelection())
        assertTrue(r.scripts && r.drawings && r.meshes && r.readings)
        assertFalse(r.refusePlaceholder)
    }

    @Test fun togglingMapsToRequestFlags() {
        val s = ExportSelection(refusePlaceholder = true).toggled(ExportGroup.MESHES).toggled(ExportGroup.SCRIPTS)
        val r = toRequest(s)
        assertFalse(r.meshes)
        assertFalse(r.scripts)
        assertTrue(r.drawings && r.readings)
        assertTrue(r.refusePlaceholder)
        assertTrue(toRequest(s.toggled(ExportGroup.MESHES)).meshes)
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

    private fun bundle(vararg paths: String) = ExportSummary("e1", "exports/e1/", paths.map { ExportFileView(it, "MESH", 10, "ab") }, true, "")

    @Test fun caseShareFindsStlAndScad() {
        val c = caseShare(bundle("exports/e1/p_phone_case.scad", "exports/e1/p_phone_case.stl", "exports/e1/readings.csv"))!!
        assertEquals("exports/e1/p_phone_case.stl", c.stl?.path)
        assertEquals("exports/e1/p_phone_case.scad", c.scad?.path)
    }

    @Test fun caseShareAllowsOnlyOne() {
        val c = caseShare(bundle("exports/e1/p_phone_case.scad"))!!
        assertNull(c.stl)
        assertTrue(c.any)
    }

    @Test fun caseShareFindsTheCase3mfAndNeverThePlainPartsOne() {
        val c = caseShare(bundle("exports/e1/p.3mf", "exports/e1/p_phone_case.3mf", "exports/e1/p_phone_case.scad", "exports/e1/p_phone_case.stl"))!!
        assertEquals("exports/e1/p_phone_case.3mf", c.threeMf?.path)
        assertEquals("exports/e1/p_phone_case.stl", c.stl?.path)
        assertEquals("exports/e1/p_phone_case.scad", c.scad?.path)
        val o = caseShare(bundle("exports/e1/p_outline_case.stl", "exports/e1/p_outline_case.3mf"))!!
        assertEquals("exports/e1/p_outline_case.3mf", o.threeMf?.path)
        assertEquals("exports/e1/p_outline_case.stl", o.stl?.path)
    }

    @Test fun caseShareStillWorksWithoutA3mf() {
        // a bundle written before the case 3MF existed, or one whose 3MF is the plain part's only
        val c = caseShare(bundle("exports/e1/p.3mf", "exports/e1/p_phone_case.scad", "exports/e1/p_phone_case.stl"))!!
        assertNull(c.threeMf)
        assertEquals("exports/e1/p_phone_case.stl", c.stl?.path)
        assertEquals("exports/e1/p_phone_case.scad", c.scad?.path)
        assertNull(caseShare(bundle("exports/e1/p.3mf", "exports/e1/p.stl")))
    }

    @Test fun caseShareIsNullWithoutCaseFiles() {
        assertNull(caseShare(null))
        assertNull(caseShare(bundle("exports/e1/plate.scad", "exports/e1/plate.stl")))
    }
}
