package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.FitProfile
import io.github.bearyjd.metrologie.engine.constraints.Templates
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/** A guided block through to a phone-case export with a fit profile and a coupon, as the export screen asks for one. */
class PhoneCaseFitExportSessionTest {
    /** Invented phone: values the fake caliper reads. */
    private val truth = mapOf("L" to 80.12, "W" to 50.02, "T" to 9.40)

    private suspend fun TestScope.measuredBlock(): Rig {
        val template = Templates.byId("block")!!
        val rig = Rig(this)
        rig.ok(UserEvent.CreateProject(NewProjectRequest("Phone", "block", emptyMap())))
        rig.connect()
        var guard = 0
        while (rig.guidance.active != null && guard++ < 30) {
            val item = rig.guidance.active!!
            rig.ok(UserEvent.DeclareJawMode(SIM, item.jaw))
            rig.press(template.technique(item.techniqueId)!!.expr.eval { truth.getValue(it) })
            rig.ok(UserEvent.ConfirmCapture(rig.pending.single { it.planItemId == item.id }.id))
        }
        return rig
    }

    @Test fun aBlockIsAPhoneCaseExportAndAPlateIsNot() = runTest {
        assertTrue(measuredBlock().state.export.readiness.phoneCase)
        val plate = Rig(this)
        plate.createPlate()
        assertFalse(plate.state.export.readiness.phoneCase)
    }

    @Test fun theSummaryNamesTheCouponFileAndItsPieces() = runTest {
        val rig = measuredBlock()
        rig.ok(UserEvent.Export(ExportRequest(fitProfile = FitProfile("p", "m", 0.2), fitCouponMm = listOf(0.1, 0.3))))
        val last = rig.state.export.last!!
        val coupon = last.coupon!!
        assertEquals(listOf(0.1, 0.3), coupon.piecesMm)
        assertTrue(coupon.printFile!!.endsWith("_fit_coupon.stl"), coupon.printFile)
        assertTrue(last.files.any { it.path == coupon.printFile })

        rig.ok(UserEvent.Export(ExportRequest(meshes = false, fitCouponMm = listOf(0.1, 0.3))))
        assertNull(rig.state.export.last!!.coupon!!.printFile)

        rig.ok(UserEvent.Export())
        assertNull(rig.state.export.last!!.coupon)
    }
}
