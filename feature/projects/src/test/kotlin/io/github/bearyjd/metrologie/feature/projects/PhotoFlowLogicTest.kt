package io.github.bearyjd.metrologie.feature.projects

import io.github.bearyjd.metrologie.session.MarkKind
import io.github.bearyjd.metrologie.session.NeedItem
import io.github.bearyjd.metrologie.session.NeedKind
import io.github.bearyjd.metrologie.session.NeedState
import io.github.bearyjd.metrologie.session.OutlineAdjustmentInfo
import io.github.bearyjd.metrologie.session.OutlineAdjustmentKind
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
        // ... and goes on moving nothing: the highlighted point (the last tap) stays where it is, and Undo still undoes the tap before
        assertEquals(3, miss.selected); assertNull(miss.dragging)
        val swiped = reduce(reduce(miss, TapAction.MoveTo(p(1000.0, 760.0))), TapAction.MoveTo(p(1000.0, 900.0)))
        assertEquals(box.outline, swiped.outline); assertEquals(box.undo, swiped.undo); assertEquals(3, swiped.selected)
        assertEquals(reduce(box, TapAction.Undo).outline, reduce(reduce(swiped, TapAction.EndMove), TapAction.Undo).outline)
        // a miss after a hit lets go of the point that was held
        val held = reduce(box, TapAction.BeginMove(p(1745.0, 1095.0), r))
        assertEquals(2, held.dragging)
        assertEquals(box.outline, reduce(reduce(held, TapAction.BeginMove(p(1000.0, 750.0), r)), TapAction.MoveTo(p(900.0, 700.0))).outline)
        // once the finger is up nothing follows it
        assertNull(reduce(s, TapAction.EndMove).dragging)
        assertEquals(s.outline, reduce(reduce(s, TapAction.EndMove), TapAction.MoveTo(p(100.0, 100.0))).outline)
        // a tap or Undo never leaves a point held
        assertNull(reduce(held, TapAction.Undo).dragging); assertNull(held.tap(1000.0, 750.0).dragging)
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
        val gone = reduce(chosen.copy(selected = 0), TapAction.DeleteSelected).outline
        assertNull(gone.scaleEdge); assertNull(gone.checkEdge)
        // a point that is only moved renumbers no edge: the chosen edges stay, and Undo gives back the outline as it was
        val dragged = reduce(reduce(chosen, TapAction.BeginMove(p(250.0, 400.0), r)), TapAction.MoveTo(p(260.0, 410.0)))
        assertEquals(2, dragged.outline.scaleEdge); assertEquals(1, dragged.outline.checkEdge)
        assertEquals(chosen.outline, reduce(dragged, TapAction.Undo).outline)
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
        val d = PhotoDraft(PHOTO_STEP_READINGS, o, "p-0007", "photo-token-1")
        assertEquals(d, PhotoDraft.decode(d.encode()))
        // step, taps, project id and the NAME of the picture: no picture data
        assertEquals(4, d.encode().size); assertEquals("photo-token-1", d.encode()[3])
        assertEquals(PhotoDraft(PHOTO_STEP_TAP, box.outline, null), PhotoDraft.decode(PhotoDraft(PHOTO_STEP_TAP, box.outline, null).encode()))
        assertEquals(PhotoDraft.EMPTY, PhotoDraft.decode(PhotoDraft.EMPTY.encode()))
        assertTrue(PhotoDraft.EMPTY.isEmpty); assertFalse(d.isEmpty)
    }

    @Test fun aDraftNeverResumesPastWhatItHolds() {
        // no outline: only the photo step; no project yet: not past the tap step (the readings live in the project)
        assertEquals(PHOTO_STEP_PHOTO, PhotoDraft.decode(listOf("3", "", "", "")).step)
        assertEquals(PHOTO_STEP_TAP, PhotoDraft.decode(PhotoDraft(PHOTO_STEP_MAKE, box.outline, null).encode()).step)
        assertEquals(PHOTO_STEP_MAKE, PhotoDraft.decode(PhotoDraft(99, box.outline, "p1").encode()).step)
        assertEquals(PhotoDraft.forProject(box.outline, "p1"), PhotoDraft(PHOTO_STEP_READINGS, box.outline, "p1"))
    }

    @Test fun malformedSavedStateIsEmpty() {
        assertEquals(PhotoDraft.EMPTY, PhotoDraft.decode(null))
        assertEquals(PhotoDraft.EMPTY, PhotoDraft.decode(listOf("1", "x")))
        assertEquals(PhotoDraft.EMPTY, PhotoDraft.decode(listOf("x", "", "", "")))
        for (bad in listOf("2000|1500|-|-|1,2 3", "0|1500|-|-|1,2|", "2000|1500|-|-|NaN,2|", "2000|1500|q|-|1,2|", "2000|1500|-|-|1,2|WHAT:1,2:3,4:-", "2000|1500|-|-|1,2", "2000|1500|-|-|1,2|STANDS_OUT:1,2:3,4:Infinity"))
            assertEquals(bad, PhotoDraft.EMPTY, PhotoDraft.decode(listOf("1", bad, "", "")))
        assertNull(decodeOutline("2000|1500|-|-|" + List(MAX_TAPS + 1) { "1,2" }.joinToString(" ") + "|"))
    }

    @Test fun homeShowsOneCardForAPhotographedPartAndItsProject() {
        val project = ProjectListItem("p1", "Photographed part", "block", "2026-12-18T00:00:00Z", false)
        assertEquals(listOf(ResumeCard.Photo(4)), resumeCards(WizardDraft.EMPTY, project, PhotoDraft(PHOTO_STEP_READINGS, box.outline, "p1")))
        assertEquals(listOf(ResumeCard.Photo(4), ResumeCard.OpenProject("Photographed part")), resumeCards(WizardDraft.EMPTY, project, PhotoDraft(PHOTO_STEP_TAP, box.outline, null)))
        assertEquals(listOf(ResumeCard.OpenProject("Photographed part")), resumeCards(WizardDraft.EMPTY, project))
    }

    @Test fun aPictureIsShownOnlyToTheDraftItWasTakenFor() {
        val slot = PhotoSlot<String>()
        assertNull(slot.get(null)); assertNull(slot.get("a"))
        slot.put("a", "picture of object A")
        assertEquals("picture of object A", slot.get("a"))
        // a saved project opened from the Library has no picture of its own, whatever picture is still in memory and whatever its size
        assertNull(PhotoDraft.forProject(box.outline, "p-B").photo)
        assertNull(slot.get(PhotoDraft.forProject(box.outline, "p-B").photo))
        assertNull(slot.get("b"))
        // a new photo replaces the old one: the old draft's token no longer gets a picture
        slot.put("b", "picture of object B")
        assertNull(slot.get("a")); assertEquals("picture of object B", slot.get("b"))
        slot.clear(); assertNull(slot.get("b"))
    }

    @Test fun openingASavedProjectNeverReplacesUnsavedWorkWithoutAsking() {
        // nothing in progress, or all of it already in its project: replaced without a question
        assertEquals(PhotoOpen.REPLACE, photoOpen(PhotoDraft.EMPTY, "p2"))
        assertEquals(PhotoOpen.REPLACE, photoOpen(PhotoDraft(PHOTO_STEP_READINGS, box.outline, "p1"), "p2"))
        assertEquals(PhotoOpen.REPLACE, photoOpen(PhotoDraft(PHOTO_STEP_MAKE, box.outline, "p1"), "p2"))
        // taps that never reached Next live only in the draft: ask
        assertEquals(PhotoOpen.ASK, photoOpen(PhotoDraft(PHOTO_STEP_TAP, box.outline, null), "p2"))
        assertEquals(PhotoOpen.ASK, photoOpen(PhotoDraft(PHOTO_STEP_TAP, empty.outline, null, "t"), "p2"))
        // back on the tap step of another project: its points may have changed since the last save
        assertEquals(PhotoOpen.ASK, photoOpen(PhotoDraft(PHOTO_STEP_TAP, box.outline, "p1"), "p2"))
        assertEquals(PhotoOpen.ASK, photoOpen(PhotoDraft(PHOTO_STEP_PHOTO, box.outline, "p1"), "p2"))
        // the draft of the project being opened is continued as it is, picture and unsaved changes included
        assertEquals(PhotoOpen.RESUME, photoOpen(PhotoDraft(PHOTO_STEP_TAP, box.outline, "p2", "t"), "p2"))
        assertTrue(PhotoDraft(PHOTO_STEP_TAP, box.outline, null).hasUnsavedWork); assertFalse(PhotoDraft.EMPTY.hasUnsavedWork)
    }

    @Test fun aChangedOutlineAsksForTheReadingsItMovedAndOnlyForThose() {
        val ell = TappedOutline(2000, 1500, listOf(p(300.0, 300.0), p(1500.0, 300.0), p(1500.0, 700.0), p(800.0, 700.0), p(800.0, 1200.0), p(300.0, 1200.0)))
        val chosen = ell.copy(scaleEdge = 5, checkEdge = 2)
        fun needs(first: NeedState, second: NeedState) = listOf(NeedItem(NeedKind.FIRST_SIDE, first, 5), NeedItem(NeedKind.SECOND_SIDE, second, 2), NeedItem(NeedKind.HEIGHT, NeedState.DONE))
        val done = needs(NeedState.DONE, NeedState.DONE)
        // Back to the tap step and a nudged point: no edge is renumbered, the chosen edges stay chosen and no reading is asked for again
        val nudged = reduce(reduce(TapEditor(chosen), TapAction.BeginMove(p(300.0, 300.0), r)), TapAction.MoveTo(p(305.0, 302.0))).outline
        assertEquals(p(305.0, 302.0), nudged.taps[0])
        assertEquals(5, nudged.scaleEdge); assertEquals(2, nudged.checkEdge)
        assertEquals(emptyList<NeedKind>(), readingsToRetake(chosen, done, nudged))
        // a point more renumbers the edges and drops the chosen ones, so both readings would land on the suggested edges: both are asked for
        val added = reduce(TapEditor(chosen), TapAction.Tap(p(1000.0, 1300.0), r)).outline
        assertEquals(7, added.taps.size); assertNull(added.scaleEdge)
        assertEquals(listOf(NeedKind.FIRST_SIDE, NeedKind.SECOND_SIDE), readingsToRetake(chosen, done, added))
        // a reading waiting to be confirmed is a reading too; a side without one has nothing to take again
        assertEquals(listOf(NeedKind.SECOND_SIDE), readingsToRetake(chosen, needs(NeedState.MISSING, NeedState.NOT_CONFIRMED), added))
        assertEquals(emptyList<NeedKind>(), readingsToRetake(chosen, needs(NeedState.MISSING, NeedState.MISSING), added))
        // a new or a removed point renumbers the edges
        assertEquals(2, readingsToRetake(box.outline, done, box.tap(1000.0, 1300.0).outline).size)
        // nothing saved yet, nothing changed, or only a mark: no reading is touched
        assertEquals(emptyList<NeedKind>(), readingsToRetake(null, done, nudged))
        assertEquals(emptyList<NeedKind>(), readingsToRetake(chosen, done, chosen))
        assertEquals(emptyList<NeedKind>(), readingsToRetake(chosen, done, reduce(TapEditor(chosen), TapAction.AddMark(MarkKind.OPENING_BACK, p(400.0, 500.0), p(600.0, 700.0))).outline))
        // "another edge" for the first reading leaves the second reading where it was taken
        assertEquals(emptyList<NeedKind>(), readingsToRetake(ell, needs(NeedState.MISSING, NeedState.DONE), withNextEdge(ell, PhotoOutline.shape(ell), first = true)))
    }

    @Test fun estimatesAreShownToHalfAMillimetreAndTypedNumbersMustBeAboveZero() {
        assertEquals("10", estimateText(9.99)); assertEquals("8.5", estimateText(8.4)); assertEquals("0", estimateText(0.2)); assertEquals("120", estimateText(120.2))
        assertEquals(4.5, typedMm(" 4,5 ")!!, 0.0); assertNull(typedMm("")); assertNull(typedMm("abc")); assertNull(typedMm("0")); assertNull(typedMm("-2"))
        assertEquals(2, openNeeds(listOf(NeedItem(NeedKind.FIRST_SIDE, NeedState.DONE), NeedItem(NeedKind.SECOND_SIDE, NeedState.NOT_CONFIRMED), NeedItem(NeedKind.HEIGHT, NeedState.MISSING))))
        assertEquals("A", sideLetter(NeedKind.FIRST_SIDE)); assertEquals("B", sideLetter(NeedKind.SECOND_SIDE)); assertNull(sideLetter(NeedKind.HEIGHT))
    }

    @Test fun aTypedNumberAboveTwentyMillimetresIsAskedAboutAndOneOutsideTheLimitsIsRefusedWhereItIsTyped() {
        // Step F6 (ADR-0017, note of 2026-12-19): the owner's plug, 22.27 mm, is asked about, not refused.
        assertEquals(TypedOut.ASK_UNIT, typedOut("22.27")); assertEquals(TypedOut.ASK_UNIT, typedOut("22,27")); assertEquals(TypedOut.ASK_UNIT, typedOut("80"))
        assertEquals(TypedOut.USE, typedOut("20")); assertEquals(TypedOut.USE, typedOut("4.5")); assertEquals(TypedOut.USE, typedOut("0.5"))
        assertEquals(TypedOut.OUT_OF_RANGE, typedOut("0.4")); assertEquals(TypedOut.OUT_OF_RANGE, typedOut("80.1")); assertEquals(TypedOut.OUT_OF_RANGE, typedOut("2227"))
        for (nothing in listOf("", " ", "abc", "NaN", "-3", "0", "Infinity")) assertEquals(nothing, TypedOut.NOTHING, typedOut(nothing))
        assertEquals("20", limitText(20.0)); assertEquals("0.5", limitText(0.5)); assertEquals("80", limitText(80.0))

        // a mark over the visible plug, below the bottom edge of the box: outside the outline
        val marked = reduce(TapEditor(box.outline), TapAction.AddMark(MarkKind.STANDS_OUT, p(900.0, 1105.0), p(1020.0, 1320.0))).outline
        val other = reduce(TapEditor(marked), TapAction.AddMark(MarkKind.OPENING_BACK, p(400.0, 500.0), p(600.0, 700.0))).outline
        val yes = withTypedOut(other, 0, 22.27, confirmedMm = true)
        assertEquals(OutlineMark(MarkKind.STANDS_OUT, p(900.0, 1105.0), p(1020.0, 1320.0), 22.27, true), yes.marks[0])
        assertEquals(other.marks[1], yes.marks[1]); assertEquals(other.taps, yes.taps)
        // without "Yes, use it" the number is stored as typed and stays unconfirmed
        assertFalse(withTypedOut(other, 0, 22.27, confirmedMm = false).marks[0].protrusionChecked)
        // a new number never inherits the answer, and a number that needs no question carries none
        assertEquals(OutlineMark(MarkKind.STANDS_OUT, p(900.0, 1105.0), p(1020.0, 1320.0), 4.5, false), withTypedOut(yes, 0, 4.5, confirmedMm = false).marks[0])
        assertFalse(withTypedOut(yes, 0, 30.0, confirmedMm = false).marks[0].protrusionChecked)
        assertFalse(withTypedOut(other, 0, 4.5, confirmedMm = true).marks[0].protrusionChecked)

        // the draft round trip (Back, rotation, process death) keeps the mark outside the outline and the answer
        for (o in listOf(yes, other, withTypedOut(other, 0, 22.27, confirmedMm = false))) {
            assertEquals(o, decodeOutline(encodeOutline(o)))
            assertEquals(PhotoDraft(PHOTO_STEP_TAP, o, null, "tok"), PhotoDraft.decode(PhotoDraft(PHOTO_STEP_TAP, o, null, "tok").encode()))
        }
        assertTrue(encodeOutline(yes).contains("STANDS_OUT:900.0,1105.0:1020.0,1320.0:22.27:mm"))
        assertFalse(encodeOutline(other).contains(":mm"))
        assertNull(decodeOutline("2000|1500|-|-|1,2|STANDS_OUT:1,2:3,4:22.27:yes"))
    }

    @Test fun theAdjustmentNoticeIsShownOnlyAboveTheSilentLimitAndCarriesTheNumbersWithOneDecimal() {
        // nothing to say: no record, or a disagreement the session marked as needing no notice
        assertNull(adjustmentNotice(null))
        assertNull(adjustmentNotice(OutlineAdjustmentInfo(OutlineAdjustmentKind.PER_AXIS, 2.0, 2.04, false)))
        assertNull(adjustmentNotice(OutlineAdjustmentInfo(OutlineAdjustmentKind.UNIFORM_CHECKED, 2.0, 0.0, false)))
        // the run of 2026-12-19: 6.6 percent apart, taps stretched across edge A
        assertEquals(AdjustmentNotice(AdjustmentNoticeKind.STRETCHED, "6.6", "7.1"), adjustmentNotice(OutlineAdjustmentInfo(OutlineAdjustmentKind.PER_AXIS, 6.639, 7.111, true)))
        assertEquals(AdjustmentNotice(AdjustmentNoticeKind.SQUEEZED, "7.1", "6.7"), adjustmentNotice(OutlineAdjustmentInfo(OutlineAdjustmentKind.PER_AXIS, 7.143, -6.667, true)))
        // a box has no single stretch: the sentence names the two sides instead
        assertEquals(AdjustmentNotice(AdjustmentNoticeKind.BOX, "6.9", null), adjustmentNotice(OutlineAdjustmentInfo(OutlineAdjustmentKind.BOX_BOTH_READINGS, 6.897, null, true)))
        // a number that is not a number is never put on the screen
        assertNull(adjustmentNotice(OutlineAdjustmentInfo(OutlineAdjustmentKind.PER_AXIS, Double.NaN, 1.0, true)))
        assertEquals(AdjustmentNoticeKind.BOX, adjustmentNotice(OutlineAdjustmentInfo(OutlineAdjustmentKind.PER_AXIS, 6.6, Double.NaN, true))!!.kind)
    }

    @Test fun theListShowsAllThreeReadingsAndAQuestionOnlyItsOwn() {
        fun id(v: String) = io.github.bearyjd.metrologie.core.model.PlanItemId(v)
        val o = TappedOutline(1000, 1000, listOf(100.0 to 100.0, 800.0 to 100.0, 800.0 to 500.0, 100.0 to 500.0).map { OutlinePoint(it.first, it.second) })
        val e = PhotoOutline.evaluate(o, io.github.bearyjd.metrologie.session.OutlineReadings())
        val v = io.github.bearyjd.metrologie.session.OutlineView(o, e.copy(needs = e.needs + NeedItem(NeedKind.STANDS_OUT, NeedState.MISSING, markIndex = 0)), id("a"), id("b"), id("h"))
        val all = PhotoReadingsShown(setOf(id("a"), id("b"), id("h")), false)
        assertEquals(all, photoReadingsShown(PHOTO_STEP_READINGS, v, null))
        assertEquals("the last step lists them too", all, photoReadingsShown(PHOTO_STEP_MAKE, v, 0))
        for (step in listOf(PHOTO_STEP_PHOTO, PHOTO_STEP_TAP)) assertEquals(PhotoReadingsShown.NONE, photoReadingsShown(step, v, null))
        assertEquals("another project is open", PhotoReadingsShown.NONE, photoReadingsShown(PHOTO_STEP_READINGS, null, null))
        val own = mapOf(NeedKind.FIRST_SIDE to "a", NeedKind.SECOND_SIDE to "b", NeedKind.HEIGHT to "h", NeedKind.STANDS_OUT to null)
        assertEquals(own.keys, v.evaluation.needs.map { it.kind }.toSet())
        v.evaluation.needs.forEachIndexed { i, n ->
            val item = own[n.kind]
            assertEquals("${n.kind}, no reading: one without a place is offered", if (item == null) PhotoReadingsShown.NONE else PhotoReadingsShown(setOf(id(item)), true), photoReadingsShown(PHOTO_STEP_READINGS, v, i))
            val taken = v.copy(evaluation = v.evaluation.copy(needs = v.evaluation.needs.map { it.copy(state = NeedState.NOT_CONFIRMED) }))
            if (item != null) assertEquals(PhotoReadingsShown(setOf(id(item)), false), photoReadingsShown(PHOTO_STEP_READINGS, taken, i))
        }
    }
}
