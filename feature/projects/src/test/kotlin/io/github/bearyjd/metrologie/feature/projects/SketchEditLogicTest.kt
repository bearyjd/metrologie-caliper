package io.github.bearyjd.metrologie.feature.projects

import io.github.bearyjd.metrologie.export.BumpoutKind
import io.github.bearyjd.metrologie.export.CaseBumpout
import io.github.bearyjd.metrologie.export.CaseCutout
import io.github.bearyjd.metrologie.export.CaseSketch
import io.github.bearyjd.metrologie.export.CutoutRole
import io.github.bearyjd.metrologie.export.OutlinePointMm
import io.github.bearyjd.metrologie.session.ProjectListItem
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.session.SketchSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The state of the screen of the saved sketch. */
class SketchEditLogicTest {
    private val shape = CaseCutout.polygon(CutoutRole.CAMERA, listOf(OutlinePointMm(-60.0, -25.0), OutlinePointMm(-40.0, -25.0), OutlinePointMm(-40.0, -15.0), OutlinePointMm(-60.0, -5.0)))
    private val button = CaseCutout(CutoutRole.BUTTON, 10.123456, 33.0, 20.1, 35.0)
    private val plug = CaseBumpout(BumpoutKind.EDGE, 70.0, -6.0, 80.0, 1.0 / 3.0, 22.27, unitChecked = true)
    private val saved = CaseSketch(8.333333, listOf(shape, button), listOf(plug))
    private val editor = SketchEditor(saved)
    private val size = SketchSize(150.0, 70.0, determined = true)
    private fun status(e: SketchEditor, s: SketchSize? = size) = sketchEditStatus(e, e.toCaseSketch(), s)
    private fun recreated(e: SketchEditor) = SketchEditor.decode(e.encode(), e.base)

    @Test fun untouchedNumbersKeepTheirStoredValueNotTheRoundedOne() {
        assertEquals(saved, editor.toCaseSketch())
        assertEquals("8.33", editor.radiusText)
        assertFalse(status(editor).canSave)
        val e = editor.type(1, EditField.CENTRE_Y, "33,5")
        assertEquals(button.copy(y0 = 32.5, y1 = 34.5), e.toCaseSketch().cutouts[1])
        assertEquals(saved.copy(cutouts = listOf(shape, button.copy(y0 = 32.5, y1 = 34.5))), e.toCaseSketch())
        assertTrue(status(e).canSave)
    }

    @Test fun aDefaultRadiusStaysAssumedUntilTheUserTypesOne() {
        val e = SketchEditor(saved.copy(cornerAssumed = true))
        assertTrue(e.toCaseSketch().cornerAssumed)
        assertTrue(e.type(1, EditField.CENTRE_X, "12").toCaseSketch().cornerAssumed)
        assertFalse(e.withRadius("8").toCaseSketch().cornerAssumed)
        assertFalse(editor.toCaseSketch().cornerAssumed)
    }

    @Test fun aSizeIsChangedRoundItsMiddleAndAShapeIsMovedPointByPoint() {
        val b = editor.type(1, EditField.CENTRE_X, "12").type(1, EditField.SIZE_X, "6").toCaseSketch().cutouts[1]
        assertEquals(9.0, b.x0, 1e-9); assertEquals(15.0, b.x1, 1e-9)
        assertEquals(listOf(EditField.CENTRE_X, EditField.CENTRE_Y), editor.fields(editor.marks[0]))
        val moved = editor.type(0, EditField.CENTRE_X, "-48").toCaseSketch().cutouts[0]
        assertEquals(shape.points.map { OutlinePointMm(it.x + 2, it.y) }, moved.points)
    }

    @Test fun anEmptyOrUnreadableFieldIsMarkedAndNothingCanBeSaved() {
        for (text in listOf("", "-", "abc")) {
            val e = editor.type(1, EditField.SIZE_X, text)
            assertEquals(text, e.text(e.marks[1], EditField.SIZE_X))
            assertTrue(e.toCaseSketch().cutouts[1].x0.isNaN())
            assertFalse(e.filled); assertFalse(status(e).canSave)
        }
        assertFalse(status(editor.withRadius("")).canSave)
        val new = editor.add(SketchRole.PORT)
        assertFalse("a new marking has no made-up numbers", new.filled)
        val port = new.type(3, EditField.CENTRE_X, "74").type(3, EditField.CENTRE_Y, "-20").type(3, EditField.SIZE_X, "3").type(3, EditField.SIZE_Y, "8")
        assertTrue(status(port).toString(), status(port).canSave)
        assertEquals(CaseCutout(CutoutRole.PORT, 72.5, -24.0, 75.5, -16.0), port.toCaseSketch().cutouts[2])
        assertEquals("cut-outs and bump-outs are counted apart", listOf(1, 2, 1, 3), port.marks.indices.map(port::number))
    }

    @Test fun theChecksOfTheSessionAreShownBeforeSaving() {
        val far = editor.type(1, EditField.CENTRE_X, "120")
        assertTrue(status(far).errors.single().contains("outside the phone")); assertFalse(status(far).canSave)
        val guess = status(far, size.copy(determined = false))
        assertTrue(guess.canSave); assertTrue(guess.warnings.single().contains("outside the phone"))
        assertTrue(status(far, null).canSave)
        assertFalse(status(editor.type(1, EditField.SIZE_X, "0"), null).canSave)
        assertFalse("a negative size is not turned round", status(editor.type(1, EditField.SIZE_X, "-5"), null).canSave)
    }

    @Test fun aNewPlugNumberNeedsTheUnitAnswerAgain() {
        assertFalse(editor.asksUnit(editor.marks[2]))
        val e = editor.type(2, EditField.PROTRUSION, "25")
        assertTrue(e.asksUnit(e.marks[2])); assertFalse(status(e).canSave)
        val yes = e.confirmUnit(2)
        assertFalse(yes.asksUnit(yes.marks[2])); assertTrue(status(yes).toString(), status(yes).canSave)
        assertEquals(plug.copy(protrusionMm = 25.0), yes.toCaseSketch().bumpouts.single())
        assertTrue(yes.type(2, EditField.PROTRUSION, "26").let { it.asksUnit(it.marks[2]) })
    }

    @Test fun deletingAndAddingKeepWithinTheLimits() {
        val e = editor.delete(0)
        assertEquals(saved.copy(cutouts = listOf(button)), e.toCaseSketch())
        assertFalse(editor.canAdd(SketchRole.BUMPOUT)); assertEquals(editor, editor.add(SketchRole.BUMPOUT))
        assertTrue(editor.delete(2).canAdd(SketchRole.BUMPOUT))
        var full = editor
        repeat(20) { full = full.add(SketchRole.BUTTON) }
        assertEquals(CaseSketch.MAX_CUTOUTS + 1, full.marks.size)
    }

    @Test fun aRecordThatCannotBeReadCanOnlyBeDeleted() {
        val broken = CaseSketch(8.0, listOf(CaseCutout.polygon(CutoutRole.CAMERA, listOf(OutlinePointMm(Double.NaN, Double.NaN))), button))
        val e = SketchEditor(broken)
        assertEquals("", e.text(e.marks[0], EditField.CENTRE_X)); assertFalse(e.filled)
        assertTrue(status(e.delete(0)).canSave)
    }

    @Test fun entriesSurviveRecreationButNeverMoveToAnotherSketch() {
        val e = editor.withRadius("9,5").type(1, EditField.CENTRE_X, "").type(2, EditField.PROTRUSION, "=a|b\n").confirmUnit(2).add(SketchRole.SPEAKER).delete(0)
        assertEquals(e, recreated(recreated(e)))
        assertEquals(editor, recreated(editor))
        val other = saved.copy(cornerRadiusMm = 7.0)
        assertEquals(SketchEditor(other), SketchEditor.decode(e.encode(), other))
        assertEquals(editor, SketchEditor.decode(listOf("x"), saved))
        assertEquals(editor, SketchEditor.decode(e.encode().dropLast(1), saved))
    }

    @Test fun theOpenProjectOffersItsSketchAndNoOtherProjectDoes() {
        val p = ProjectListItem("p", "Phone case", "block", "2026-12-06", false)
        val s = SessionViewState.EMPTY.copy(project = p, projects = listOf(p, p.copy(id = "q")), sketch = saved)
        assertTrue(offersSketch(s, p)); assertFalse(offersSketch(s, p.copy(id = "q")))
        assertNull(editableSketchProject(s.copy(sketch = null)))
        assertNull(editableSketchProject(s.copy(project = null)))
    }
}
