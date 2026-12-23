package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.FeatureDecision
import io.github.bearyjd.metrologie.core.model.FeatureOrigin
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.export.BumpoutKind
import io.github.bearyjd.metrologie.export.CaseBumpout
import io.github.bearyjd.metrologie.export.CaseCutout
import io.github.bearyjd.metrologie.export.CaseSketch
import io.github.bearyjd.metrologie.export.CutoutRole
import io.github.bearyjd.metrologie.export.OutlinePointMm
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SketchSaveTest {
    private val cam = CaseCutout(CutoutRole.CAMERA, -45.0, -25.0, -20.0, -5.0)
    private val btn = CaseCutout(CutoutRole.BUTTON, 58.0, -10.0, 60.0, 5.0)

    @Test fun savedSketchShowsInStateSurvivesReopenAndVerifiesClean() = runTest {
        val rig = Rig(this)
        val id = rig.createPlate()
        assertNull(rig.state.sketch)
        val sk = CaseSketch(9.0, listOf(cam, btn))
        rig.ok(UserEvent.SaveSketch(sk))
        assertEquals(sk, rig.state.sketch)
        rig.ok(UserEvent.CloseProject)
        val store = rig.reopen(id)
        assertEquals(emptyList(), store.verify().map { it.message })
        val saved = store.fold().state.features.filter { it.origin == FeatureOrigin.USER_DRAWN }
        assertEquals(3, saved.size)
        assertTrue(saved.all { it.valueClass == ValueClass.ESTIMATED && it.basis.contains("not measured") })
        assertTrue(saved.all { it.decision == FeatureDecision.PROPOSED && it.geometryUncertainty == null })
        rig.ok(UserEvent.OpenProject(id))
        assertEquals(sk, rig.state.sketch)
    }

    @Test fun aRadiusThatWasNotFoundIsStoredAsAssumedAndComesBackSo() = runTest {
        val rig = Rig(this)
        val id = rig.createPlate()
        val default = CaseSketch(8.0, listOf(cam), cornerAssumed = true)
        rig.ok(UserEvent.SaveSketch(default))
        rig.ok(UserEvent.CloseProject)
        val store = rig.reopen(id)
        assertEquals(emptyList(), store.verify().map { it.message })
        val corner = store.fold().state.features.single { it.id.v == "sketch-corner" }
        assertEquals(ValueClass.ASSUMED, corner.valueClass)
        assertEquals("1.0", store.manifestSnapshot.minReaderVersion, "an older reader may still open it")
        assertTrue("ASSUMED" in corner.basis && "ESTIMATED" !in corner.basis, corner.basis)
        assertEquals(ValueClass.ESTIMATED, store.fold().state.features.single { it.id.v == "sketch-cutout-1" }.valueClass)
        rig.ok(UserEvent.OpenProject(id))
        assertEquals(default, rig.state.sketch)
        // the same number read from a photo is another statement, so saving it is a change
        rig.ok(UserEvent.SaveSketch(default.copy(cornerAssumed = false)))
        assertEquals(false, rig.state.sketch!!.cornerAssumed)
    }

    @Test fun resavingWritesNewRevisionsAndKeepsRemovedCutoutsAsRejected() = runTest {
        val rig = Rig(this)
        val id = rig.createPlate()
        rig.ok(UserEvent.SaveSketch(CaseSketch(9.0, listOf(cam, btn))))
        val one = CaseSketch(7.5, listOf(cam))
        rig.ok(UserEvent.SaveSketch(one))
        assertEquals(one, rig.state.sketch)
        assertEquals("no change", (rig.ok(UserEvent.SaveSketch(one)) as CommandResult.Done).message)
        rig.ok(UserEvent.CloseProject)
        val store = rig.reopen(id)
        assertEquals(emptyList(), store.verify().map { it.message })
        val all = store.fold().state.features.filter { it.id.v.startsWith("sketch-") }
        assertEquals(6, all.size)   // three records per save; nothing is overwritten or deleted
        val gone = all.single { it.id.v == "sketch-cutout-2" && it.revision == 2 }
        assertEquals(FeatureDecision.REJECTED, gone.decision)
        assertEquals(CutoutRole.BUTTON.name, all.first { it.id.v == "sketch-cutout-2" && it.revision == 1 }.templateRole!!.substringAfter(':'))
    }

    @Test fun refusesAnUnusableSketchAndWritesNothing() = runTest {
        val rig = Rig(this)
        rig.createPlate()
        assertFalse(rig.send(UserEvent.SaveSketch(CaseSketch(Double.NaN, emptyList()))).ok)
        assertFalse(rig.send(UserEvent.SaveSketch(CaseSketch(8.0, listOf(CaseCutout(CutoutRole.PORT, 0.0, 0.0, 0.1, 0.1))))).ok)
        assertNull(rig.state.sketch)
        assertFalse(Rig(this).send(UserEvent.SaveSketch(CaseSketch(8.0, emptyList()))).ok)   // no project open
    }

    @Test fun fitToTheProjectBlockIsNotCheckedAtSaveTime() = runTest {
        val rig = Rig(this)
        rig.createPlate()
        val far = CaseSketch(400.0, listOf(CaseCutout(CutoutRole.PORT, 390.0, 0.0, 410.0, 10.0)))
        rig.ok(UserEvent.SaveSketch(far))
        assertEquals(far, rig.state.sketch)
    }

    @Test fun aTappedShapeSurvivesReopenAndRaisesTheMinimumReader() = runTest {
        val rig = Rig(this)
        val id = rig.createPlate()
        rig.ok(UserEvent.SaveSketch(CaseSketch(9.0, listOf(cam))))
        assertEquals("1.0", rig.reopen(id).manifestSnapshot.minReaderVersion, "boxes only: any 1.x reader may open it")
        val ell = CaseCutout.polygon(CutoutRole.CAMERA, listOf(-45.0 to -25.0, -20.0 to -25.0, -20.0 to -15.0, -33.3 to -15.0, -33.3 to -5.0, -45.0 to -5.0).map { OutlinePointMm(it.first, it.second) })
        val four = CaseCutout.polygon(CutoutRole.CAMERA, listOf(0.0 to -9.0, 9.0 to 0.0, 0.0 to 9.0, -9.0 to 0.0).map { OutlinePointMm(it.first, it.second) })
        val sk = CaseSketch(9.0, listOf(ell, btn, four))
        rig.ok(UserEvent.SaveSketch(sk))
        assertEquals("no change", (rig.ok(UserEvent.SaveSketch(sk)) as CommandResult.Done).message)
        rig.ok(UserEvent.CloseProject)
        val store = rig.reopen(id)
        assertEquals(emptyList(), store.verify().map { it.message })
        assertEquals("1.3", store.manifestSnapshot.minReaderVersion)
        val f = store.fold().state.features.filter { it.id.v == "sketch-cutout-1" }.maxBy { it.revision }
        assertEquals("cutout-polygon:CAMERA", f.templateRole)
        assertEquals(ValueClass.ESTIMATED, f.valueClass)
        assertEquals(FeatureDecision.PROPOSED, f.decision)
        rig.ok(UserEvent.OpenProject(id))
        assertEquals(sk, rig.state.sketch, "the points come back in the order tapped, and four points are not read as a box")
        rig.ok(UserEvent.SaveSketch(CaseSketch(9.0, listOf(cam))))
        assertEquals(CaseSketch(9.0, listOf(cam)), rig.state.sketch, "a box can take the place of a shape")
    }

    @Test fun aShapeThatCrossesItselfIsNotSavedAndAnUnreadableOneIsReported() = runTest {
        val rig = Rig(this)
        rig.createPlate()
        val crossed = CaseCutout.polygon(CutoutRole.CAMERA, listOf(0.0 to 0.0, 9.0 to 9.0, 9.0 to 0.0, 0.0 to 9.0).map { OutlinePointMm(it.first, it.second) })
        val r = rig.send(UserEvent.SaveSketch(CaseSketch(9.0, listOf(crossed))))
        assertTrue(r is CommandResult.Rejected && r.toString().contains("crosses or touches itself"), r.toString())
        assertNull(rig.state.sketch)
        val fs = SketchFeatures.revisions(CaseSketch(8.0, listOf(crossed)), emptyList(), io.github.bearyjd.metrologie.core.model.FrameRef.Part("p"))
        for (damaged in listOf(fs.map { if (it.geometry != null) it.copy(templateRole = "cutout-polygon:DOOR") else it }, fs.map { it.copy(geometry = null) }))
            assertTrue(SketchFeatures.current(damaged)!!.problems(150.0, 70.0).single().contains("not a number"))
    }

    private val plug = CaseBumpout(BumpoutKind.EDGE, -5.0, 20.0, 5.0, 25.0, 4.5)

    @Test fun aBumpoutSurvivesReopenIsLabelledEstimatedAndRaisesTheMinimumReader() = runTest {
        val rig = Rig(this)
        val id = rig.createPlate()
        rig.ok(UserEvent.SaveSketch(CaseSketch(9.0, listOf(cam))))
        assertEquals("1.0", rig.reopen(id).manifestSnapshot.minReaderVersion, "no bump-out: any 1.x reader may open it")
        val sk = CaseSketch(9.0, listOf(cam), listOf(plug))
        rig.ok(UserEvent.SaveSketch(sk))
        assertEquals(sk, rig.state.sketch)
        rig.ok(UserEvent.CloseProject)
        val store = rig.reopen(id)
        assertEquals(emptyList(), store.verify().map { it.message })
        assertEquals("1.1", store.manifestSnapshot.minReaderVersion)
        val f = store.fold().state.features.single { it.id.v == "sketch-bumpout-1" }
        assertEquals(ValueClass.ESTIMATED, f.valueClass)
        assertEquals(FeatureDecision.PROPOSED, f.decision)
        assertTrue(f.basis.contains("typed by the user") && f.basis.contains("not captured as a reading") && f.basis.contains("PLACEHOLDER"), f.basis)
        assertEquals("bumpout:EDGE:protrusion-mm:4.5", f.templateRole)
        rig.ok(UserEvent.OpenProject(id))
        assertEquals(sk, rig.state.sketch)
        // Step F6: a number above 20 mm with the unit confirmed round-trips with its confirmation; the record without one is the old text.
        val big = sk.copy(bumpouts = sk.bumpouts.map { it.copy(protrusionMm = 22.27, unitChecked = true) })
        rig.ok(UserEvent.SaveSketch(big))
        rig.ok(UserEvent.CloseProject)
        val again = rig.reopen(id).fold().state.features.filter { it.id.v == "sketch-bumpout-1" }.maxBy { it.revision }
        assertEquals("bumpout:EDGE:protrusion-mm:22.27:mm-checked", again.templateRole)
        assertEquals(ValueClass.ESTIMATED, again.valueClass)
        rig.ok(UserEvent.OpenProject(id))
        assertEquals(big, rig.state.sketch)
    }

    @Test fun removingTheBumpoutKeepsARejectedRevisionAndTheReaderGuard() = runTest {
        val rig = Rig(this)
        val id = rig.createPlate()
        rig.ok(UserEvent.SaveSketch(CaseSketch(9.0, listOf(cam), listOf(plug))))
        rig.ok(UserEvent.SaveSketch(CaseSketch(9.0, listOf(cam))))
        assertEquals(emptyList(), rig.state.sketch!!.bumpouts)
        rig.ok(UserEvent.CloseProject)
        val store = rig.reopen(id)
        val revs = store.fold().state.features.filter { it.id.v == "sketch-bumpout-1" }.sortedBy { it.revision }
        assertEquals(listOf(FeatureDecision.PROPOSED, FeatureDecision.REJECTED), revs.map { it.decision })
        assertEquals("1.1", store.manifestSnapshot.minReaderVersion, "the guard is never lowered: the history still holds the bump-out")
    }

    @Test fun badBumpoutsAreRejectedAtSaveTimeButEdgePlacementIsLeftToExport() = runTest {
        val rig = Rig(this)
        rig.createPlate()
        assertFalse(rig.send(UserEvent.SaveSketch(CaseSketch(9.0, emptyList(), listOf(plug.copy(protrusionMm = 40.0))))).ok)
        assertNull(rig.state.sketch)
        // Step F6: 40 mm is refused only until the user has confirmed the unit; above the hard limit it is refused whatever was confirmed.
        assertFalse(rig.send(UserEvent.SaveSketch(CaseSketch(9.0, emptyList(), listOf(plug.copy(protrusionMm = 99.0, unitChecked = true))))).ok)
        val checked = CaseSketch(9.0, emptyList(), listOf(plug.copy(protrusionMm = 22.27, unitChecked = true)))
        assertFalse(rig.send(UserEvent.SaveSketch(CaseSketch(9.0, emptyList(), listOf(plug.copy(protrusionMm = 22.27))))).ok)
        rig.ok(UserEvent.SaveSketch(checked))
        assertEquals(checked, rig.state.sketch)
        rig.ok(UserEvent.SaveSketch(CaseSketch(9.0, emptyList(), listOf(plug.copy(y0 = 0.0, y1 = 5.0)))))   // not at an edge of the (unknown) phone: export decides
        assertEquals(1, rig.state.sketch!!.bumpouts.size)
    }

    @Test fun unreadableBumpoutRecordIsRefusedNotDropped() {
        val frame = io.github.bearyjd.metrologie.core.model.FrameRef.Part("p")
        val bump = CaseBumpout(BumpoutKind.EDGE, 30.0, -5.0, 35.0, 5.0, 4.5)
        val fs = SketchFeatures.revisions(CaseSketch(8.0, emptyList(), listOf(bump)), emptyList(), frame)
        assertEquals(listOf(bump), SketchFeatures.current(fs)!!.bumpouts)
        for (role in listOf("bumpout:BACK2:protrusion-mm:5", "bumpout:EDGE:protrusion-mm:abc", "bumpout:EDGE:other:5")) {
            val damaged = fs.map { if (it.id.v.startsWith(SketchFeatures.BUMPOUT_PREFIX)) it.copy(templateRole = role) else it }
            val cur = SketchFeatures.current(damaged)!!
            assertEquals(1, cur.bumpouts.size, role)
            assertTrue(cur.problems(150.0, 70.0).isNotEmpty(), role)
        }
    }
}
