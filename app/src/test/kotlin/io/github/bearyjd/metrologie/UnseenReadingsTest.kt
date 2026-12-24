package io.github.bearyjd.metrologie

import io.github.bearyjd.metrologie.core.model.CaptureMethod
import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.PlanItemId
import io.github.bearyjd.metrologie.core.model.TimingQuality
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.feature.projects.PhotoReadingsShown
import io.github.bearyjd.metrologie.session.Attention
import io.github.bearyjd.metrologie.session.CaptureId
import io.github.bearyjd.metrologie.session.CaptureStatus
import io.github.bearyjd.metrologie.session.CaptureView
import io.github.bearyjd.metrologie.session.ProjectListItem
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.session.VerdictView
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Which readings the app has to speak of; the toast itself has no automated test. */
class UnseenReadingsTest {
    private fun capture(id: String, status: CaptureStatus = CaptureStatus.AWAITING_CONFIRMATION, item: String? = "height", method: CaptureMethod = CaptureMethod.HID_WEDGE) = CaptureView(
        CaptureId(id), MeasurementId("m-$id"), 1, status, Attention.NONE, VerdictView.UNKNOWN, "8.020", 8.02, method, InstrumentId("hid-7"), item?.let(::PlanItemId), item,
        emptyList(), null, Confirmation.PROPOSED, TimingQuality.FINE, true, 0.025, null, null, 0L, ValueSource.INSTRUMENT,
    )

    private fun state(project: String?, vararg c: CaptureView) =
        SessionViewState.EMPTY.copy(captures = c.toList(), project = project?.let { ProjectListItem(it, "Bracket", "block", "", false) })

    private fun UnseenReadings.ids(s: SessionViewState, shown: Boolean = false) = next(s) { shown }.map { it.reading.id.v }

    @Test fun aNewReadingIsNamedOnceAndWhatAProjectHeldWhenOpenedIsNot() {
        val u = UnseenReadings()
        assertEquals(emptyList(), u.ids(state(null)))
        assertEquals(emptyList(), u.ids(state("p", capture("a"))), "it was there when the project was opened")
        assertEquals(listOf("b"), u.ids(state("p", capture("a"), capture("b"))))
        assertEquals(emptyList(), u.ids(state("p", capture("a"), capture("b"))))
        assertEquals(listOf("c", "d"), u.ids(state("p", capture("b"), capture("c"), capture("d", item = null))), "also one that belongs to no dimension")
        assertEquals(emptyList(), u.ids(state("q")), "another project was opened")
        assertEquals(listOf("a"), u.ids(state("q", capture("a"))), "ids start again in every project")
    }

    @Test fun aReadingThatWasShownIsNotNamedLaterAndNorIsOneThatComesBack() {
        val u = UnseenReadings()
        u.ids(state("p"))
        assertEquals(emptyList(), u.ids(state("p", capture("a")), shown = true))
        assertEquals(emptyList(), u.ids(state("p", capture("a"))), "the user left the screen that showed it")
        assertEquals(emptyList(), u.ids(state("p")))
        assertEquals(emptyList(), u.ids(state("p", capture("a"))), "undo brought it back")
    }

    @Test fun readingsMadeOnTheScreenAreNotNamedButOneTheTimerConfirmedIs() {
        val u = UnseenReadings()
        u.ids(state("p"))
        assertEquals(listOf("c"), u.ids(state(
            "p", capture("a", CaptureStatus.CONFIRMED, method = CaptureMethod.MANUAL_ENTRY), capture("b", CaptureStatus.CONFIRMED, method = CaptureMethod.STREAM_USER_TAP),
            capture("c", CaptureStatus.CONFIRMED, method = CaptureMethod.BUTTON_ON_INSTRUMENT),
        )))
    }

    @Test fun aReadingThatTakesThePlaceOfAnUnconfirmedOneSaysWhich() {
        val u = UnseenReadings()
        fun replaced(vararg c: CaptureView) = u.next(state("p", *c)) { false }.single().replaced?.id?.v
        u.ids(state("p", capture("a"), capture("l", item = "length")))
        assertEquals("a", replaced(capture("l", item = "length"), capture("b")))
        assertEquals(null, replaced(capture("l", item = "length"), capture("b"), capture("c", item = null)))
        assertEquals(null, replaced(capture("l", item = "length"), capture("b"), capture("d", item = "width")), "c is gone, but it was of no dimension")
    }

    @Test fun theMessageSaysWhetherItIsConfirmedAndWhetherItReplacedOne() {
        val open = capture("a"); val old = capture("o")
        assertEquals(R.string.reading_saved_unseen, unseenText(UnseenReadings.Unseen(open, null)))
        assertEquals(R.string.reading_saved_replaced, unseenText(UnseenReadings.Unseen(open, old)))
        for (c in listOf(open.copy(autoConfirmInMs = 900), open.copy(status = CaptureStatus.CONFIRMED))) {
            assertEquals(R.string.reading_saved_timed, unseenText(UnseenReadings.Unseen(c, null)))
            assertEquals(R.string.reading_saved_timed_replaced, unseenText(UnseenReadings.Unseen(c, old)))
        }
    }

    @Test fun onlyScreensThatShowTheReadingKeepQuiet() {
        val height = capture("a"); val none = capture("b", item = null); val both = listOf(height, none)
        for (d in Dest.entries) assertEquals(d == Dest.GUIDED || d == Dest.REVIEW, showsReading(d, PhotoReadingsShown.NONE, both, height), "$d")
        assertTrue(showsReading(Dest.REVIEW, PhotoReadingsShown.NONE, both, none))
        assertFalse(showsReading(Dest.GUIDED, PhotoReadingsShown.NONE, both, none), "Measure still shows the other one")
        assertTrue(showsReading(Dest.GUIDED, PhotoReadingsShown.NONE, listOf(none), none))
        val open = PhotoReadingsShown(setOf(PlanItemId("height")), unassigned = true)
        assertTrue(showsReading(Dest.PROJECTS, open, both, height))
        assertTrue(showsReading(Dest.PROJECTS, open, both, none))
        assertFalse(showsReading(Dest.PROJECTS, open.copy(unassigned = false), both, none))
        assertFalse(showsReading(Dest.PROJECTS, PhotoReadingsShown(setOf(PlanItemId("length")), true), both, height))
        assertFalse(showsReading(Dest.HOME, open, both, height))
    }
}
