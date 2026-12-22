package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.Feature
import io.github.bearyjd.metrologie.core.model.FeatureDecision
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.export.BumpoutKind
import io.github.bearyjd.metrologie.export.CaseBumpout
import io.github.bearyjd.metrologie.export.CaseCutout
import io.github.bearyjd.metrologie.export.CaseSketch
import io.github.bearyjd.metrologie.export.CutoutRole
import io.github.bearyjd.metrologie.export.OutlinePointMm
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Changing the saved photo sketch after the project exists: new revisions only, the wizard's checks, and the next export uses it. */
class SketchEditTest {
    private val cam = CaseCutout(CutoutRole.CAMERA, -70.0, -30.0, -45.0, -8.0)
    private val btn = CaseCutout(CutoutRole.BUTTON, 10.0, 33.0, 25.0, 36.0)
    private val port = CaseCutout(CutoutRole.PORT, 72.0, -6.0, 75.0, 6.0)
    private val sk = CaseSketch(11.0, listOf(cam, btn, port))

    private suspend fun Rig.phone(guess: Pair<Double, Double>? = null): String {
        fun p(mm: Double) = VisualPrior(mm, 3.0, ValueSource.USER_ASSUMPTION)
        val priors = guess?.let { mapOf("L" to p(it.first), "W" to p(it.second), "T" to p(8.0)) }.orEmpty()
        return (ok(UserEvent.CreateProject(NewProjectRequest("Phone case", "block", priors = priors))) as CommandResult.Done).message!!
    }

    private suspend fun Rig.measure() {
        connect()
        var guard = 0
        while (state.guidance!!.status == ModelStatus.UNDER_CONSTRAINED && guard++ < 20) {
            val item = assertNotNull(guidance.active)
            if (state.instruments.first { it.id == SIM }.declaredJaw != item.jaw) ok(UserEvent.DeclareJawMode(SIM, item.jaw))
            press(when { item.label.startsWith("length") -> 150.0; item.label.startsWith("width") -> 72.0; else -> 8.0 })
            ok(UserEvent.ConfirmCapture(pending.single { it.planItemId == item.id }.id))
        }
    }

    private suspend fun Rig.edit(to: CaseSketch) = send(UserEvent.EditSketch(assertNotNull(state.sketch), to))
    private fun Rig.records(id: String): List<Feature> = reopen(id).fold().state.features.filter { it.id.v.startsWith("sketch-") }
    private fun Rig.exportFile(id: String, suffix: String): ByteArray {
        val last = assertNotNull(state.export.last)
        return reopen(id).readBlob("${last.directory}/" + last.files.single { it.path.endsWith(suffix) }.path)
    }
    private fun rejected(r: CommandResult, part: String) = assertTrue(r is CommandResult.Rejected && r.reasons.any { part in it }, r.toString())

    @Test fun onlyWhatChangesGetsANewRevisionAndTheOldOnesStay() = runTest {
        val rig = Rig(this)
        val id = rig.phone()
        rig.ok(UserEvent.SaveSketch(sk))
        val before = rig.records(id)
        val wider = btn.copy(x1 = 30.0)
        assertTrue(rig.edit(sk.copy(cutouts = listOf(cam, wider, port))).ok)
        assertEquals(listOf(cam, wider, port), rig.state.sketch!!.cutouts)
        val after = rig.records(id)
        assertEquals(before, after.take(before.size), "nothing is changed in place")
        val new = after.drop(before.size).single()
        assertEquals("sketch-cutout-2" to 2, new.id.v to new.revision)
        assertEquals(ValueClass.ESTIMATED, new.valueClass)
        assertEquals(FeatureDecision.PROPOSED, new.decision)
        assertNull(new.geometryUncertainty)
        assertTrue("typed by the user, not read from the photo" in new.basis && "not measured" in new.basis, new.basis)
        assertNoProblems(rig.problems(id))
        rig.ok(UserEvent.CloseProject)
        rig.ok(UserEvent.OpenProject(id))
        assertEquals(sk.copy(cutouts = listOf(cam, wider, port)), rig.state.sketch)
        assertEquals("no change", (rig.edit(rig.state.sketch!!) as CommandResult.Done).message)
        assertEquals(after, rig.records(id))
    }

    @Test fun aDeletedMarkingIsKeptAsRejectedAndTheOthersKeepTheirBasis() = runTest {
        val rig = Rig(this)
        val id = rig.phone()
        rig.ok(UserEvent.SaveSketch(sk))
        val fromPhoto = rig.records(id).first().basis
        assertTrue(rig.edit(sk.copy(cutouts = listOf(btn, port))).ok)
        val latest = rig.records(id).groupBy { it.id.v }.mapValues { (_, r) -> r.maxBy { it.revision } }
        assertEquals(FeatureDecision.REJECTED, latest.getValue("sketch-cutout-3").decision)
        assertEquals(6 + 1, rig.records(id).size, "corner unchanged; two move to another number; one rejected")
        assertEquals(setOf(fromPhoto), latest.values.map { it.basis }.toSet(), "no number was typed, so no record says so")
        assertEquals(listOf(btn, port), rig.state.sketch!!.cutouts)
        assertNoProblems(rig.problems(id))
    }

    @Test fun undoWritesTheOldRecordsBackAsNewRevisions() = runTest {
        val rig = Rig(this)
        val id = rig.phone()
        rig.ok(UserEvent.SaveSketch(sk))
        val before = rig.records(id)
        val plug = CaseBumpout(BumpoutKind.EDGE, 70.0, 20.0, 80.0, 30.0, 4.5)
        assertTrue(rig.edit(CaseSketch(8.0, listOf(cam), listOf(plug))).ok)
        assertEquals("change of the sketch", rig.state.undo)
        val edited = rig.records(id)
        rig.ok(UserEvent.Undo)
        assertEquals(sk, rig.state.sketch)
        val after = rig.records(id)
        assertEquals(edited, after.take(edited.size))
        fun live(r: List<Feature>) = r.groupBy { it.id.v }.map { (_, v) -> v.maxBy { it.revision } }.filter { it.decision != FeatureDecision.REJECTED }.map { it.copy(revision = 0) }.toSet()
        assertEquals(live(before), live(after), "the records come back as they were, basis included")
        assertEquals("1.1", rig.reopen(id).manifestSnapshot.minReaderVersion, "the history still holds the bump-out")
        assertNoProblems(rig.problems(id))
    }

    @Test fun aDefaultRadiusStaysAssumedThroughAnEditAndBecomesTheUsersWhenTyped() = runTest {
        val rig = Rig(this)
        val id = rig.createPlate()
        val hole = CaseCutout(CutoutRole.CAMERA, -20.0, -10.0, -10.0, 0.0)
        val default = CaseSketch(8.0, listOf(hole), cornerAssumed = true)
        rig.ok(UserEvent.SaveSketch(default))
        assertTrue(rig.edit(default.copy(cutouts = listOf(hole.copy(x1 = -9.0)))).ok)
        assertTrue(rig.state.sketch!!.cornerAssumed, "another number was changed, the default is still one")
        // the same number, typed: the user stands for it now
        assertTrue(rig.edit(rig.state.sketch!!.copy(cornerAssumed = false)).ok)
        assertEquals(false, rig.state.sketch!!.cornerAssumed)
        rig.ok(UserEvent.CloseProject)
        val corner = rig.reopen(id).fold().state.features.filter { it.id.v == "sketch-corner" }
        assertEquals(listOf(ValueClass.ASSUMED, ValueClass.ESTIMATED), corner.map { it.valueClass })
        assertTrue("typed by the user" in corner.last().basis, corner.last().basis)
    }

    @Test fun invalidEditsAreRefusedAndWriteNothing() = runTest {
        val rig = Rig(this)
        rejected(rig.send(UserEvent.EditSketch(sk, sk)), "project")
        val id = rig.phone()
        rejected(rig.send(UserEvent.EditSketch(sk, sk)), "no saved sketch")
        rig.ok(UserEvent.SaveSketch(sk))
        val before = rig.records(id)
        val crossed = CaseCutout.polygon(CutoutRole.CAMERA, listOf(0.0 to 0.0, 9.0 to 9.0, 9.0 to 0.0, 0.0 to 9.0).map { OutlinePointMm(it.first, it.second) })
        val plug = CaseBumpout(BumpoutKind.EDGE, 70.0, 20.0, 80.0, 30.0, 22.27)
        rejected(rig.edit(sk.copy(cornerRadiusMm = Double.NaN)), "corner radius")
        rejected(rig.edit(sk.copy(cutouts = listOf(cam.copy(x1 = Double.NaN)))), "not a number")
        rejected(rig.edit(sk.copy(cutouts = listOf(cam.copy(x1 = cam.x0)))), "smaller than")
        rejected(rig.edit(sk.copy(cutouts = List(13) { cam })), "more than")
        rejected(rig.edit(sk.copy(cutouts = listOf(crossed))), "crosses")
        rejected(rig.edit(sk.copy(bumpouts = listOf(plug))), CaseSketch.UNIT_CHECK_PHRASE)
        rejected(rig.send(UserEvent.EditSketch(sk.copy(cornerRadiusMm = 5.0), sk.copy(cornerRadiusMm = 6.0))), "has changed since")
        assertEquals(sk, rig.state.sketch)
        assertEquals(before, rig.records(id))
        assertNull(rig.state.undo)
    }

    @Test fun aSketchThatDoesNotFitIsRefusedOnceBothSizesAreReadAndOnlyWarnedAboutBefore() = runTest {
        val rig = Rig(this)
        rig.phone(guess = 100.0 to 72.0)
        rig.ok(UserEvent.SaveSketch(CaseSketch(11.0, listOf(btn))))
        assertEquals(SketchSize(100.0, 72.0, determined = false), rig.state.sketchSize)
        val far = CaseSketch(11.0, listOf(btn, port))
        assertTrue(SketchCheck.warnings(far, rig.state.sketchSize).single().contains("outside the phone"))
        assertTrue(rig.edit(far).ok, "the size is a guess: the readings can still change it")
        rig.measure()
        val size = assertNotNull(rig.state.sketchSize)
        assertTrue(size.determined)
        assertEquals(150.0, size.lengthMm, 0.01); assertEquals(72.0, size.widthMm, 0.01)
        val out = far.copy(cutouts = listOf(btn, port.copy(x0 = 90.0, x1 = 95.0)))
        assertEquals(emptyList(), SketchCheck.warnings(out, size))
        rejected(rig.edit(out), "outside the phone")
        assertEquals(far, rig.state.sketch)
        rejected(rig.edit(far.copy(cornerRadiusMm = 40.0)), "corner radius")
    }

    @Test fun aSizeNobodyGaveIsNotShown() = runTest {
        val rig = Rig(this)
        rig.phone()
        assertNull(rig.state.sketchSize)
        rig.ok(UserEvent.SaveSketch(sk))
        assertNull(rig.state.sketchSize, "a template default says nothing about this phone")
    }

    @Test fun theNextExportUsesTheEditedSketchAndSaysItWasEdited() = runTest {
        val rig = Rig(this)
        val id = rig.phone()
        rig.measure()
        rig.ok(UserEvent.SaveSketch(sk))
        rig.ok(UserEvent.Export())
        val first = assertNotNull(rig.state.export.last)
        val oldStl = rig.exportFile(id, "_phone_case.stl")
        val oldScad = rig.exportFile(id, "_phone_case.scad").decodeToString()
        assertTrue("corner = 11;" in oldScad); assertFalse("edited" in oldScad)

        assertTrue(rig.edit(CaseSketch(9.0, listOf(cam.copy(x1 = -40.0), btn))).ok)
        rig.ok(UserEvent.Export())
        val second = assertNotNull(rig.state.export.last)
        val scad = rig.exportFile(id, "_phone_case.scad").decodeToString()
        assertTrue("corner = 9;" in scad && SketchFeatures.EDITED_NOTE in scad, scad.take(900))
        assertTrue(SketchFeatures.EDITED_NOTE in rig.exportFile(id, "export.json").decodeToString())
        assertFalse(oldStl.contentEquals(rig.exportFile(id, "_phone_case.stl")))
        assertFalse(first.directory == second.directory)
        // The earlier bundle is history: it stays as it was written.
        assertContentEquals(oldStl, rig.reopen(id).readBlob("${first.directory}/" + first.files.single { it.path.endsWith("_phone_case.stl") }.path))

        rig.ok(UserEvent.Undo)
        rig.ok(UserEvent.Export())
        assertContentEquals(oldStl, rig.exportFile(id, "_phone_case.stl"))
        assertEquals(oldScad.lines().filter { "corner" in it }, rig.exportFile(id, "_phone_case.scad").decodeToString().lines().filter { "corner" in it })
        assertFalse(SketchFeatures.EDITED_NOTE in rig.exportFile(id, "_phone_case.scad").decodeToString())
    }

    @Test fun aProjectWithATappedOutlineRefusesTheEdit() = runTest {
        val rig = Rig(this)
        rig.phone()
        rig.ok(UserEvent.SaveSketch(sk))
        val taps = listOf(100.0 to 100.0, 900.0 to 100.0, 900.0 to 500.0, 100.0 to 500.0).map { OutlinePoint(it.first, it.second) }
        rig.ok(UserEvent.SaveTappedOutline(TappedOutline(1000, 600, taps)))
        rejected(rig.edit(sk.copy(cornerRadiusMm = 9.0)), "tapped outline")
    }
}
