package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.FitProfile
import io.github.bearyjd.metrologie.engine.constraints.Templates
import io.github.bearyjd.metrologie.export.CaseCutout
import io.github.bearyjd.metrologie.export.CaseSketch
import io.github.bearyjd.metrologie.export.CutoutRole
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

    private suspend fun TestScope.measuredBlock(truth: Map<String, Double> = this@PhoneCaseFitExportSessionTest.truth): Rig {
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

    private val sketch = CaseSketch(9.0, listOf(CaseCutout(CutoutRole.CAMERA, -30.0, -20.0, -10.0, -5.0)))

    private suspend fun Rig.exportedText(suffix: String): String {
        val id = state.export.last!!.exportId
        val dir = root / state.project!!.id / "exports" / id
        return fs.read(fs.list(dir).single { it.name.endsWith(suffix) }) { readUtf8() }
    }

    @Test fun theMeasuredLengthAndWidthAreOfferedForScalingAPhoto() = runTest {
        val size = measuredBlock().state.export.readiness.caseSize!!
        assertEquals(80.12, size.lengthMm, 0.05)
        assertEquals(50.02, size.widthMm, 0.05)
        val fresh = Rig(this)
        fresh.ok(UserEvent.CreateProject(NewProjectRequest("Phone", "block", emptyMap())))
        assertNull(fresh.state.export.readiness.caseSize, "nothing measured yet: no scale")
        val plate = Rig(this)
        plate.createPlate()
        assertNull(plate.state.export.readiness.caseSize)
    }

    @Test fun noScaleIsOfferedWhenTheWidthIsTheLongerSide() = runTest {
        // The photo is straightened with its long side along x, so the sketch's x axis must be the case's length.
        assertNull(measuredBlock(mapOf("L" to 50.02, "W" to 80.12, "T" to 9.40)).state.export.readiness.caseSize)
    }

    @Test fun aConfirmedSketchReachesTheScriptsAndExportJsonAsEstimated() = runTest {
        val rig = measuredBlock()
        rig.ok(UserEvent.Export(ExportRequest(caseSketch = sketch, caseSketchConfirmed = true)))
        assertTrue("ESTIMATED from a photo" in rig.exportedText("_phone_case.scad"))
        val header = rig.exportedText("export.json")
        assertTrue("\"confirmedByUser\": true" in header && "\"cornerRadiusClass\": \"ESTIMATED\"" in header, header)
        assertTrue("no camera, button or port openings" !in header)
        assertTrue("1 cut-out from your photo sketch" in rig.state.export.last!!.statement, rig.state.export.last!!.statement)
    }

    @Test fun anUnconfirmedSketchIsLeftOutAndTheExportSaysSo() = runTest {
        val rig = measuredBlock()
        rig.ok(UserEvent.Export(ExportRequest(caseSketch = sketch)))
        val scad = rig.exportedText("_phone_case.scad")
        assertTrue("no camera, button or port openings" in scad && "ESTIMATED from a photo" !in scad)
        assertTrue("\"cutouts\"" !in rig.exportedText("export.json"))
        assertTrue("not confirmed" in rig.state.export.last!!.statement, rig.state.export.last!!.statement)
    }

    @Test fun aSketchOutsideThePhoneOrWithoutMeasuredSizesIsRefused() = runTest {
        val rig = measuredBlock()
        val off = CaseSketch(9.0, listOf(CaseCutout(CutoutRole.CAMERA, 200.0, 0.0, 210.0, 5.0)))
        assertFalse(rig.send(UserEvent.Export(ExportRequest(caseSketch = off, caseSketchConfirmed = true))).ok)
        val fresh = Rig(this)
        fresh.ok(UserEvent.CreateProject(NewProjectRequest("Phone", "block", emptyMap())))
        assertFalse(fresh.send(UserEvent.Export(ExportRequest(caseSketch = sketch, caseSketchConfirmed = true))).ok)
    }
}
