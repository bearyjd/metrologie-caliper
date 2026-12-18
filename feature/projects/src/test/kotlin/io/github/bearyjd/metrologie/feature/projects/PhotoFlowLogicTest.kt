package io.github.bearyjd.metrologie.feature.projects

import io.github.bearyjd.metrologie.session.MarkKind
import io.github.bearyjd.metrologie.session.NeedItem
import io.github.bearyjd.metrologie.session.NeedKind
import io.github.bearyjd.metrologie.session.NeedState
import io.github.bearyjd.metrologie.session.OutlineMark
import io.github.bearyjd.metrologie.session.OutlinePoint
import io.github.bearyjd.metrologie.session.OutlineShape
import io.github.bearyjd.metrologie.session.PhotoOutline
import io.github.bearyjd.metrologie.session.ProjectListItem
import io.github.bearyjd.metrologie.session.TappedOutline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The tap screen's reducer and the flow's draft: pure logic, no screen. */
class PhotoFlowLogicTest {
    private fun p(x: Double, y: Double) = OutlinePoint(x, y)
    private val empty = TapEditor(TappedOutline(2000, 1500, emptyList()))
    private val r = 30.0
    private fun TapEditor.tap(x: Double, y: Double) = reduce(this, TapAction.Tap(p(x, y), r))
    private val box = empty.tap(250.0, 400.0).tap(1750.0, 400.0).tap(1750.0, 1100.0).tap(250.0, 1100.0)

    @Test fun tapsAreKeptExactlyWhereTheyWereMadeInOrderAndTheLastOneIsHighlighted() {
        assertEquals(listOf(p(250.0, 400.0), p(1750.0, 400.0), p(1750.0, 1100.0), p(250.0, 1100.0)), box.outline.taps)
        assertEquals(3, box.selected)
        assertTrue(PhotoOutline.shape(box.outline) is OutlineShape.Box)
    }

    @Test fun aTapOnAPointHighlightsItAndTheNextNewPointGoesAfterIt() {
        val sel = box.tap(1755.0, 395.0)
        assertEquals(box.outline, sel.outline); assertEquals(1, sel.selected)
        assertEquals(box.undo.size, sel.undo.size)
        val added = sel.tap(1800.0, 750.0)
        assertEquals(listOf(p(250.0, 400.0), p(1750.0, 400.0), p(1800.0, 750.0), p(1750.0, 1100.0), p(250.0, 1100.0)), added.outline.taps)
        assertEquals(2, added.selected)
    }

    @Test fun undoStepsBackOneActionAtATimeDownToNothing() {
        var s = box
        repeat(4) { assertTrue(s.canUndo); s = reduce(s, TapAction.Undo) }
        assertEquals(empty.outline, s.outline); assertFalse(s.canUndo); assertNull(s.selected)
        assertEquals(s, reduce(s, TapAction.Undo))
        assertEquals(3, reduce(box, TapAction.Undo).outline.taps.size)
        assertEquals(2, reduce(box, TapAction.Undo).selected)
    }

    @Test fun aDragMovesOnePointAndIsOneUndoStep() {
        var s = reduce(box, TapAction.BeginMove(p(1745.0, 1095.0), r))
        assertEquals(2, s.selected)
        s = reduce(s, TapAction.MoveTo(p(1700.0, 1000.0)))
        s = reduce(s, TapAction.MoveTo(p(1650.0, 1050.0)))
        assertEquals(p(1650.0, 1050.0), s.outline.taps[2])
        assertEquals(box.outline.taps.filterIndexed { i, _ -> i != 2 }, s.outline.taps.filterIndexed { i, _ -> i != 2 })
        assertEquals(box.outline, reduce(s, TapAction.Undo).outline)
        // a drag that starts away from every point moves nothing
        val miss = reduce(box, TapAction.BeginMove(p(1000.0, 750.0), r))
        assertEquals(box.outline, miss.outline); assertEquals(box.undo, miss.undo)
        // a point cannot be dragged off the picture
        assertEquals(p(2000.0, 0.0), reduce(s, TapAction.MoveTo(p(2500.0, -30.0))).outline.taps[2])
    }

    @Test fun deleteRemovesTheHighlightedPointAndHighlightsTheOneBefore() {
        val d = reduce(box.tap(1750.0, 400.0), TapAction.DeleteSelected)
        assertEquals(listOf(p(250.0, 400.0), p(1750.0, 1100.0), p(250.0, 1100.0)), d.outline.taps)
        assertEquals(0, d.selected)
        assertEquals(box.outline, reduce(d, TapAction.Undo).outline)
        val one = reduce(empty.tap(10.0, 10.0), TapAction.DeleteSelected)
        assertTrue(one.outline.taps.isEmpty()); assertNull(one.selected)
        assertEquals(empty, reduce(empty, TapAction.DeleteSelected))
    }

    @Test fun marksAreAddedWithOrderedCornersRefusedWhenTinyAndDeletedByIndex() {
        val m = reduce(box, TapAction.AddMark(MarkKind.OPENING_BACK, p(600.0, 700.0), p(400.0, 500.0)))
        assertEquals(listOf(OutlineMark(MarkKind.OPENING_BACK, p(400.0, 500.0), p(600.0, 700.0))), m.outline.marks)
        assertEquals(box.outline.taps, m.outline.taps)
        val tiny = reduce(m, TapAction.AddMark(MarkKind.STANDS_OUT, p(10.0, 10.0), p(12.0, 300.0)))
        assertEquals(TapNote.MARK_TOO_SMALL, tiny.note); assertEquals(1, tiny.outline.marks.size)
        var full = m
        repeat(TappedOutline.MAX_MARKS - 1) { full = reduce(full, TapAction.AddMark(MarkKind.OPENING_SIDE, p(100.0, 100.0), p(200.0, 200.0))) }
        assertEquals(TappedOutline.MAX_MARKS, full.outline.marks.size)
        assertEquals(TapNote.TOO_MANY_MARKS, reduce(full, TapAction.AddMark(MarkKind.OPENING_SIDE, p(100.0, 100.0), p(200.0, 200.0))).note)
        assertTrue(reduce(m, TapAction.DeleteMark(0)).outline.marks.isEmpty())
        assertEquals(m, reduce(m, TapAction.DeleteMark(5)))
        val cleared = reduce(m, TapAction.Clear)
        assertTrue(cleared.outline.taps.isEmpty() && cleared.outline.marks.isEmpty())
        assertEquals(m.outline, reduce(cleared, TapAction.Undo).outline)
    }

    @Test fun thePointCapIsSaidAndAnEdgeChosenForAReadingIsDroppedWhenThePointsChange() {
        var s = empty
        repeat(MAX_TAPS) { i -> s = s.tap(100.0 + 25 * i, 100.0 + (i % 2) * 400) }
        assertEquals(MAX_TAPS, s.outline.taps.size)
        val over = s.tap(1900.0, 1400.0)
        assertEquals(TapNote.TOO_MANY_POINTS, over.note); assertEquals(MAX_TAPS, over.outline.taps.size)
        val chosen = box.copy(outline = box.outline.copy(scaleEdge = 2, checkEdge = 1))
        assertNull(chosen.tap(1000.0, 1300.0).outline.scaleEdge)
        assertNull(reduce(reduce(chosen, TapAction.BeginMove(p(250.0, 400.0), r)), TapAction.MoveTo(p(260.0, 410.0))).outline.checkEdge)
        // a mark does not move an edge
        assertEquals(2, reduce(chosen, TapAction.AddMark(MarkKind.OPENING_BACK, p(400.0, 500.0), p(600.0, 700.0))).outline.scaleEdge)
    }

    @Test fun anotherEdgeGoesRoundTheOutlineAndSkipsTheOtherReadingsEdge() {
        assertEquals(1, nextEdge(0, 5, 6)); assertEquals(0, nextEdge(4, 5, 6)); assertEquals(0, nextEdge(5, null, 6)); assertEquals(0, nextEdge(0, 1, 2))
        val ell = TappedOutline(2000, 1500, listOf(p(300.0, 300.0), p(1500.0, 300.0), p(1500.0, 700.0), p(800.0, 700.0), p(800.0, 1200.0), p(300.0, 1200.0)))
        val shape = PhotoOutline.shape(ell) as OutlineShape.Polygon
        val first = withNextEdge(ell, shape, first = true)
        assertEquals(1, first.scaleEdge); assertEquals(5, first.checkEdge)
        val second = withNextEdge(ell, shape, first = false)
        assertEquals(0, second.scaleEdge); assertEquals(1, second.checkEdge)
        assertEquals(box.outline, withNextEdge(box.outline, PhotoOutline.shape(box.outline), true))
    }

    @Test fun theDraftKeepsTapsMarksAndEdgesAcrossSavedStateAndNeverAPhoto() {
        val o = box.outline.copy(marks = listOf(OutlineMark(MarkKind.STANDS_OUT, p(1650.5, 700.25), p(1750.0, 800.0), 4.5), OutlineMark(MarkKind.OPENING_BACK, p(400.0, 500.0), p(600.0, 700.0))), scaleEdge = 2)
        val d = PhotoDraft(PHOTO_STEP_READINGS, o, "p-0007")
        assertEquals(d, PhotoDraft.decode(d.encode()))
        assertEquals(3, d.encode().size)
        assertEquals(PhotoDraft(PHOTO_STEP_TAP, box.outline, null), PhotoDraft.decode(PhotoDraft(PHOTO_STEP_TAP, box.outline, null).encode()))
        assertEquals(PhotoDraft.EMPTY, PhotoDraft.decode(PhotoDraft.EMPTY.encode()))
        assertTrue(PhotoDraft.EMPTY.isEmpty); assertFalse(d.isEmpty)
    }

    @Test fun aDraftNeverResumesPastWhatItHolds() {
        // no outline: only the photo step; no project yet: not past the tap step (the readings live in the project)
        assertEquals(PHOTO_STEP_PHOTO, PhotoDraft.decode(listOf("3", "", "")).step)
        assertEquals(PHOTO_STEP_TAP, PhotoDraft.decode(PhotoDraft(PHOTO_STEP_MAKE, box.outline, null).encode()).step)
        assertEquals(PHOTO_STEP_MAKE, PhotoDraft.decode(PhotoDraft(99, box.outline, "p1").encode()).step)
        assertEquals(PhotoDraft.forProject(box.outline, "p1"), PhotoDraft(PHOTO_STEP_READINGS, box.outline, "p1"))
    }

    @Test fun malformedSavedStateIsEmpty() {
        assertEquals(PhotoDraft.EMPTY, PhotoDraft.decode(null))
        assertEquals(PhotoDraft.EMPTY, PhotoDraft.decode(listOf("1", "x")))
        assertEquals(PhotoDraft.EMPTY, PhotoDraft.decode(listOf("x", "", "")))
        for (bad in listOf("2000|1500|-|-|1,2 3", "0|1500|-|-|1,2|", "2000|1500|-|-|NaN,2|", "2000|1500|q|-|1,2|", "2000|1500|-|-|1,2|WHAT:1,2:3,4:-", "2000|1500|-|-|1,2", "2000|1500|-|-|1,2|STANDS_OUT:1,2:3,4:Infinity"))
            assertEquals(bad, PhotoDraft.EMPTY, PhotoDraft.decode(listOf("1", bad, "")))
        assertNull(decodeOutline("2000|1500|-|-|" + List(MAX_TAPS + 1) { "1,2" }.joinToString(" ") + "|"))
    }

    @Test fun homeShowsOneCardForAPhotographedPartAndItsProject() {
        val project = ProjectListItem("p1", "Photographed part", "block", "2026-12-18T00:00:00Z", false)
        assertEquals(listOf(ResumeCard.Photo(4)), resumeCards(WizardDraft.EMPTY, project, PhotoDraft(PHOTO_STEP_READINGS, box.outline, "p1")))
        assertEquals(listOf(ResumeCard.Photo(4), ResumeCard.OpenProject("Photographed part")), resumeCards(WizardDraft.EMPTY, project, PhotoDraft(PHOTO_STEP_TAP, box.outline, null)))
        assertEquals(listOf(ResumeCard.OpenProject("Photographed part")), resumeCards(WizardDraft.EMPTY, project))
    }

    @Test fun estimatesAreShownToHalfAMillimetreAndTypedNumbersMustBeAboveZero() {
        assertEquals("10", estimateText(9.99)); assertEquals("8.5", estimateText(8.4)); assertEquals("0", estimateText(0.2)); assertEquals("120", estimateText(120.2))
        assertEquals(4.5, typedMm(" 4,5 ")!!, 0.0); assertNull(typedMm("")); assertNull(typedMm("abc")); assertNull(typedMm("0")); assertNull(typedMm("-2"))
        assertEquals(2, openNeeds(listOf(NeedItem(NeedKind.FIRST_SIDE, NeedState.DONE), NeedItem(NeedKind.SECOND_SIDE, NeedState.NOT_CONFIRMED), NeedItem(NeedKind.HEIGHT, NeedState.MISSING))))
        assertEquals("A", sideLetter(NeedKind.FIRST_SIDE)); assertEquals("B", sideLetter(NeedKind.SECOND_SIDE)); assertNull(sideLetter(NeedKind.HEIGHT))
    }
}
