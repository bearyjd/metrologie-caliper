package io.github.bearyjd.metrologie.feature.projects

import io.github.bearyjd.metrologie.export.CutoutRole
import io.github.bearyjd.metrologie.perception.shape.EdgeSnap
import io.github.bearyjd.metrologie.perception.shape.PhoneFrame
import io.github.bearyjd.metrologie.session.CaseSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SketchReviewTest {
    /** 200 x 100 px picture of an 80 x 40 mm phone: 2.5 px per mm, centre at (100, 50). */
    private val frame = PhoneFrame(ByteArray(200 * 100), 200, 100, 2.5, 0.0, 80.0, 40.0)
    private val size = CaseSize(80.0, 40.0)

    @Test fun aDraggedBoxBecomesMillimetresFromTheCentreInPictureAxes() {
        val c = cutoutOf(CutRole.CAMERA, EdgeSnap.Rect(25.0, 10.0, 75.0, 35.0), frame)
        assertEquals(CutoutRole.CAMERA, c.role)
        assertEquals(listOf(-30.0, -16.0, -10.0, -6.0), listOf(c.x0, c.y0, c.x1, c.y1))
    }

    @Test fun everyScreenRoleMapsToTheExportRoleOfTheSameName() {
        for (r in CutRole.entries) assertEquals(r.name, r.export.name)
    }

    @Test fun aSketchInsideThePhoneHasNoProblems() {
        val c = cutoutOf(CutRole.BUTTON, EdgeSnap.Rect(190.0, 30.0, 200.0, 40.0), frame)
        assertTrue(reviewSketch(8.0, listOf(c), size).problems.isEmpty())
    }

    @Test fun problemsAreReportedSoTheyCanBlockTheConfirmation() {
        val outside = cutoutOf(CutRole.CAMERA, EdgeSnap.Rect(400.0, 10.0, 450.0, 30.0), frame)
        assertTrue(reviewSketch(8.0, listOf(outside), size).problems.isNotEmpty())
        assertTrue(reviewSketch(30.0, emptyList(), size).problems.isNotEmpty())
    }

    @Test fun theReviewedSketchRemembersWhetherTheRadiusCameFromThePhoto() {
        assertTrue(reviewSketch(8.0, emptyList(), size, radiusFitted = true).sketch.cornerRadiusFitted)
        assertTrue(!reviewSketch(8.0, emptyList(), size, radiusFitted = false).sketch.cornerRadiusFitted)
    }

    private fun fit(radiusPx: Double, agree: Boolean, border: Boolean) = io.github.bearyjd.metrologie.perception.shape.PhoneOutlineFit(0.0, 0.0, 0.0, 100.0, 50.0, 1000, radiusPx, agree, touchesBorder = border)

    @Test fun aFailedOrBorderTouchingOutlineGivesTheDefaultRadiusMarkedNotFitted() {
        val none = radiusOf(null, 2.0)
        assertEquals(io.github.bearyjd.metrologie.export.CaseDesign.DEFAULT_CORNER, none.mm, 0.0)
        assertEquals(RadiusBasis.DEFAULT, none.basis)
        assertEquals(RadiusBasis.DEFAULT, radiusOf(fit(20.0, true, true), 2.0).basis)
    }

    @Test fun aFittedRadiusIsInMillimetresAndUnsureOnlyWhenTheTwoEstimatesDisagree() {
        val agree = radiusOf(fit(20.0, true, false), 2.5)
        assertEquals(8.0, agree.mm, 1e-9); assertEquals(RadiusBasis.FITTED, agree.basis)
        assertEquals(RadiusBasis.FITTED_UNSURE, radiusOf(fit(20.0, false, false), 2.5).basis)
    }

    @Test fun anAssumedDefaultRadiusIsNotConfirmedAsEstimatedFromThePhoto() {
        val fitted = reviewStringsFor(RadiusBasis.FITTED)
        assertEquals(fitted, reviewStringsFor(RadiusBasis.FITTED_UNSURE))
        val default = reviewStringsFor(RadiusBasis.DEFAULT)
        assertTrue(default.first != fitted.first && default.second != fitted.second)
    }
}
