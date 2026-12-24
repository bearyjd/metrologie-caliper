package io.github.bearyjd.metrologie

import io.github.bearyjd.metrologie.core.model.CaptureMethod
import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.PlanItemId
import io.github.bearyjd.metrologie.core.model.TimingQuality
import io.github.bearyjd.metrologie.core.model.ValueSource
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

    private fun UnseenReadings.ids(s: SessionViewState, shown: Boolean = false) = next(s) { shown }.map { it.id.v }

    @Test fun aNewReadingIsNamedOnceAndWhatAProjectHeldWhenOpenedIsNot() {
        val u = UnseenReadings()
        assertEquals(emptyList(), u.ids(state(null)))
        assertEquals(emptyList(), u.ids(state("p", capture("a"))), "it was there when the project was opened")
        assertEquals(listOf("b"), u.ids(state("p", capture("a"), capture("b"))))
        assertEquals(emptyList(), u.ids(state("p", capture("a"), capture("b"))))
        assertEquals(listOf("c", "d"), u.ids(state("p", capture("b"), capture("c"), capture("d", item = null))), "also one that belongs to no dimension")
        assertEquals(emptyList(), u.ids(state("q", capture("z"))), "another project was opened")
    }

    @Test fun aReadingThatWasShownIsNotNamedLaterAndNorIsOneThatComesBack() {
        val u = UnseenReadings()
        u.ids(state("p"))
        assertEquals(emptyList(), u.ids(state("p", capture("a")), shown = true))
        assertEquals(emptyList(), u.ids(state("p", capture("a"))), "the user left the screen that showed it")
        assertEquals(emptyList(), u.ids(state("p")))
        assertEquals(emptyList(), u.ids(state("p", capture("a"))), "undo brought it back")
    }

    @Test fun typedAndConfirmedReadingsAreNotNamed() {
        val u = UnseenReadings()
        u.ids(state("p"))
        assertEquals(emptyList(), u.ids(state("p", capture("a", method = CaptureMethod.MANUAL_ENTRY), capture("b", CaptureStatus.CONFIRMED))))
    }

    @Test fun onlyScreensThatShowTheReadingKeepQuiet() {
        val height = capture("a"); val none = capture("b", item = null)
        for (d in Dest.entries) assertEquals(d == Dest.GUIDED || d == Dest.REVIEW, showsReading(d, emptySet(), height), "$d")
        val items = setOf(PlanItemId("height"))
        assertTrue(showsReading(Dest.PROJECTS, items, height))
        assertFalse(showsReading(Dest.PROJECTS, items, none))
        assertFalse(showsReading(Dest.PROJECTS, setOf(PlanItemId("length")), height))
        assertFalse(showsReading(Dest.HOME, items, height))
    }
}
