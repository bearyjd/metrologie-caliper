package io.github.bearyjd.metrologie.feature.projects

import io.github.bearyjd.metrologie.session.ProjectListItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WizardDraftTest {
    private val project = ProjectListItem("p1", "My phone", null, "2026-12-17T00:00:00Z", false)

    @Test fun roundTripKeepsEveryEntry() {
        val d = WizardDraft(3, "Pixel 8 Pro", "162,7", "76.5", "8.8", typeOnly = true)
        assertEquals(d, WizardDraft.decode(d.encode()))
    }

    @Test fun malformedSavedStateIsEmpty() {
        assertEquals(WizardDraft.EMPTY, WizardDraft.decode(null))
        assertEquals(WizardDraft.EMPTY, WizardDraft.decode(listOf("1", "a")))
        assertEquals(WizardDraft.EMPTY, WizardDraft.decode(listOf("x", "", "", "", "", "false")))
    }

    @Test fun stepIsClamped() {
        assertEquals(WIZARD_STEPS - 1, WizardDraft.decode(listOf("99", "", "", "", "", "false")).step)
        assertEquals(0, WizardDraft.decode(listOf("-4", "", "", "", "", "false")).step)
    }

    @Test fun emptinessIgnoresBlankText() {
        assertTrue(WizardDraft().isEmpty)
        assertTrue(WizardDraft(name = "  ").isEmpty)
        assertFalse(WizardDraft(step = 1).isEmpty)
        assertFalse(WizardDraft(length = "150").isEmpty)
    }

    @Test fun resumeCardsOnlyWhenSomethingIsInProgress() {
        assertTrue(resumeCards(WizardDraft.EMPTY, null).isEmpty())
        assertEquals(listOf(ResumeCard.Draft("Pixel", 1)), resumeCards(WizardDraft(1, " Pixel "), null))
        assertEquals(listOf(ResumeCard.OpenProject("My phone")), resumeCards(WizardDraft.EMPTY, project))
        assertEquals(listOf(ResumeCard.Draft("", 2), ResumeCard.OpenProject("My phone")), resumeCards(WizardDraft(2), project))
    }

    @Test fun resumeNeverPassesThePhotoStep() {
        // A draft saved at the Go step reopens at the photo step, where the kept sketch can still be seen and changed, and the Home card says so.
        assertEquals(STEP_PHOTO, resumeStep(STEP_GO))
        assertEquals(STEP_PHOTO, resumeStep(99))
        assertEquals(0, resumeStep(-1))
        assertEquals(1, resumeStep(1))
        assertEquals(listOf(ResumeCard.Draft("P", STEP_PHOTO)), resumeCards(WizardDraft(STEP_GO, "P"), null))
    }
}
