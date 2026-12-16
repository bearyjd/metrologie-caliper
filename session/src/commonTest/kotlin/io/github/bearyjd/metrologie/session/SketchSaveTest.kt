package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.FeatureDecision
import io.github.bearyjd.metrologie.core.model.FeatureOrigin
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.export.CaseCutout
import io.github.bearyjd.metrologie.export.CaseSketch
import io.github.bearyjd.metrologie.export.CutoutRole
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
}
