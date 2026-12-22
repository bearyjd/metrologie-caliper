package io.github.bearyjd.metrologie.feature.projects

import io.github.bearyjd.metrologie.core.model.ExportProfile
import io.github.bearyjd.metrologie.session.CommandResult
import io.github.bearyjd.metrologie.session.DiscreteOption
import io.github.bearyjd.metrologie.session.ProjectListItem
import io.github.bearyjd.metrologie.session.TemplateOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectsLogicTest {
    private val plate = TemplateOption("plate", "Plate", listOf(DiscreteOption("nx", "x", 1, 4, 2), DiscreteOption("ny", "y", 1, 3, 2)), true)
    private val block = TemplateOption("block", "Block", exportable = true)

    @Test fun nameIsCollapsedAndControlCharsDropped() {
        assertEquals("A b", normaliseName("  A \t  b\u0000 "))
        assertEquals(MAX_NAME_LENGTH, normaliseName("x".repeat(500)).length)
    }

    @Test fun blankNameIsInvalid() {
        assertFalse(isValidName("   \n"))
        assertTrue(isValidName(" a "))
    }

    @Test fun requestNeedsNameAndTemplate() {
        assertNull(buildRequest("", plate, emptyMap()))
        assertNull(buildRequest("Part", null, emptyMap()))
    }

    @Test fun requestClampsDiscreteToTemplateRange() {
        val r = buildRequest(" Part ", plate, mapOf("nx" to 99, "ny" to 0, "bogus" to 5))!!
        assertEquals("Part", r.partName)
        assertEquals("plate", r.templateId)
        assertEquals(mapOf("nx" to 4, "ny" to 1), r.discrete)
    }

    @Test fun requestUsesDefaultsWhenNotSet() {
        assertEquals(mapOf("nx" to 2, "ny" to 2), buildRequest("P", plate, emptyMap())!!.discrete)
        assertEquals(emptyMap<String, Int>(), buildRequest("P", block, emptyMap())!!.discrete)
    }

    @Test fun adjustStaysInRange() {
        val start = initialDiscrete(plate)
        assertEquals(4, adjustDiscrete(plate, start, "nx", 10)["nx"])
        assertEquals(1, adjustDiscrete(plate, start, "nx", -10)["nx"])
        assertEquals(start, adjustDiscrete(plate, start, "unknown", 1))
    }

    @Test fun selectionKeepsCurrentElseFirst() {
        val all = listOf(plate, block)
        assertEquals("block", selectedTemplate(all, "block")?.id)
        assertEquals("plate", selectedTemplate(all, "gone")?.id)
        assertNull(selectedTemplate(emptyList(), null))
    }

    @Test fun rowsMarkOpenAndResolveTemplateLabel() {
        val a = ProjectListItem("a", "A", "plate", "t", false)
        val b = ProjectListItem("b", "B", null, "t", true)
        val rows = projectRows(listOf(a, b), a, listOf(plate))
        assertEquals(listOf("a", "b"), rows.map { it.project.id })
        assertEquals(listOf(true, false), rows.map { it.isOpen })
        assertEquals("Plate", rows[0].templateLabel)
        assertNull(rows[1].templateLabel)
    }

    @Test fun concreteVariantIdsResolveToTheirFamilyLabel() {
        val family = TemplateOption("plate_rect_holes", "Rectangular plate with holes", emptyList(), exportable = true)
        val shaft = TemplateOption("stepped_shaft", "Stepped shaft", emptyList(), exportable = false)
        val hollow = TemplateOption("cylinder_hollow", "Hollow cylinder", emptyList(), exportable = false)
        val all = listOf(family, shaft, hollow)
        assertEquals("Rectangular plate with holes", templateLabelFor("plate_rect_holes_2x2", all))
        assertEquals("Stepped shaft", templateLabelFor("stepped_shaft_3", all))
        assertEquals("Hollow cylinder", templateLabelFor("cylinder_hollow", all))
        assertNull(templateLabelFor("plate_rect_holes_x", all))
        assertNull(templateLabelFor("unknown_2x2", all))
        assertNull(templateLabelFor(null, all))
    }

    @Test fun resultTextShowsRejectionReasonsVerbatim() {
        assertEquals("a; b", resultText(CommandResult.Rejected(listOf("a", " ", "b"))))
        assertNull(resultText(CommandResult.Done()))
        assertEquals("id", resultText(CommandResult.Done("id")))
    }

    @Test fun shareOffersOnlyFullAndShareAndShareStripsIdentifiers() {
        assertEquals(listOf(ExportProfile.FULL, ExportProfile.SHARE), shareProfiles)
        assertTrue(strippedBy(ExportProfile.FULL).isEmpty())
        assertTrue("instrument.serial" in strippedBy(ExportProfile.SHARE))
        assertTrue("photo.exif" in strippedBy(ExportProfile.SHARE))
        assertTrue("exports" in strippedBy(ExportProfile.SHARE))
    }
}

class CaseSketchOfTest {
    @Test fun ordersReversedDragsAndKeepsRoleAndRadius() {
        val s = caseSketchOf(9.5, listOf(io.github.bearyjd.metrologie.export.CaseCutout(io.github.bearyjd.metrologie.export.CutoutRole.PORT, 5.0, 3.0, -5.0, -3.0)))
        org.junit.Assert.assertEquals(9.5, s.cornerRadiusMm, 0.0)
        val c = s.cutouts.single()
        org.junit.Assert.assertEquals(listOf(-5.0, -3.0, 5.0, 3.0), listOf(c.x0, c.y0, c.x1, c.y1))
        org.junit.Assert.assertEquals(io.github.bearyjd.metrologie.export.CutoutRole.PORT, c.role)
    }
}

class TappedShapeTest {
    private fun pts(vararg xy: Double) = (0 until xy.size / 2).map { io.github.bearyjd.metrologie.export.OutlinePointMm(xy[2 * it], xy[2 * it + 1]) }

    @Test fun aFinishedShapeReachesTheSketchWithItsPointsAsTapped() {
        var p = emptyList<io.github.bearyjd.metrologie.export.OutlinePointMm>()
        val taps = pts(-60.0, -25.0, -40.0, -25.0, -40.0, -15.0, -50.0, -15.0, -60.0, -5.0)
        for (t in taps) { p = addShapePoint(p, t); p = addShapePoint(p, t.copy(x = t.x + 0.1)) } // every tap a double tap
        assertEquals(taps, p)
        val r = finishShape(p, 150.0, 70.0)
        assertNull(r.message)
        val c = caseSketchOf(8.0, listOf(r.cutout!!)).cutouts.single()
        assertEquals(taps, c.points)
        assertEquals(listOf(-60.0, -25.0, -40.0, -5.0), listOf(c.x0, c.y0, c.x1, c.y1))
        assertTrue(sketchComplete(caseSketchOf(8.0, listOf(c))))
    }

    @Test fun aShapeThatCannotBeUsedSaysWhyInAPlainSentence() {
        fun message(vararg xy: Double) = finishShape(pts(*xy), 150.0, 70.0).also { assertNull(it.cutout) }.message!!
        assertEquals("The shape needs at least 3 points (it has 2).", message(0.0, 0.0, 9.0, 9.0))
        assertEquals("The shape crosses or touches itself (the line after point 1 and the line after point 3); tap the points in order, going round the opening once.", message(0.0, 0.0, 9.0, 9.0, 9.0, 0.0, 0.0, 9.0))
        assertEquals("The shape is too small: it covers less than 1 square mm.", message(0.0, 0.0, 1.0, 0.0, 0.5, 1.0))
        assertTrue(message(60.0, 0.0, 90.0, 0.0, 70.0, 20.0).startsWith("The shape sticks out of the phone"))
    }

    @Test fun aShapeIsCheckedAgainstTheCutOutsAlreadyMarked() {
        val first = finishShape(pts(-12.0, -9.0, 0.0, -9.0, 0.5, 3.0, -11.5, 3.0), 150.0, 70.0).cutout!!
        val near = pts(2.1, -9.0, 12.0, -9.0, 12.0, 3.0, 2.6, 3.0)
        val r = finishShape(near, 150.0, 70.0, listOf(first))
        assertNull(r.cutout)
        assertEquals("Cut-outs 1 and 2 (CAMERA) overlap or leave a strip of case thinner than 0.9 mm between them: tap one shape round both, or move them apart.", r.message)
        val both = caseSketchOf(8.0, listOf(first, finishShape(near, 150.0, 70.0).cutout!!))
        assertFalse(sketchComplete(both))
        // Two shapes that already clash do not stop a third one that is fine; the message about them stays on the screen.
        assertNull(finishShape(pts(40.0, 0.0, 50.0, 0.0, 45.0, 9.0), 150.0, 70.0, both.cutouts).message)
        assertEquals(listOf(r.message), cutoutMessages(both, 150.0, 70.0))
    }

    @Test fun aSketchThatWouldCutThePieceAtTheEdgeLooseCannotBeUsed() {
        val role = io.github.bearyjd.metrologie.export.CutoutRole.BUTTON
        val buttons = listOf(-10.0, 5.0).map { io.github.bearyjd.metrologie.export.CaseCutout(role, it, 33.0, it + 5, 35.0) }
        val over = pts(-14.0, 20.0, 14.0, 20.0, 14.0, 36.5, -14.0, 36.5)
        val said = "Cut-outs at the edge of the phone would together cut a piece of the case loose: move one of them, or keep the shape inside the edge."
        assertEquals(said, finishShape(over, 150.0, 70.0, buttons).message)
        // The buttons can also be marked after the shape: Done stays off and the reason is shown.
        val s = caseSketchOf(8.0, listOf(finishShape(over, 150.0, 70.0).cutout!!) + buttons)
        assertEquals(listOf(said), cutoutMessages(s, 150.0, 70.0))
        assertFalse(sketchComplete(s, 150.0, 70.0))
        assertTrue(sketchComplete(s.copy(cutouts = s.cutouts.dropLast(1)), 150.0, 70.0))
    }
}

class SketchHandOffTest {
    private val sketch = io.github.bearyjd.metrologie.export.CaseSketch(9.0, emptyList())

    @Test fun sketchSurvivesLeavingThePhotoStepForward() {
        // The photo composable is disposed on this move; the wizard must still hold the sketch for onCreate.
        assertEquals(sketch, sketchAfterMove(sketch, STEP_PHOTO, nextStep(STEP_PHOTO, true)))
    }

    @Test fun sketchIsDroppedOnBackAndOnRevisit() {
        assertNull(sketchAfterMove(sketch, STEP_PHOTO, previousStep(STEP_PHOTO, true)))
        assertNull(sketchAfterMove(sketch, STEP_PHOTO, previousStep(STEP_PHOTO, false)))
        assertNull(sketchAfterMove(sketch, STEP_GO, previousStep(STEP_GO, true)))
        assertNull(sketchAfterMove(sketch, STEP_SIZE, nextStep(STEP_SIZE, true)))
    }

    @Test fun ordersABumpoutAndKeepsTheTypedProtrusionAsGiven() {
        val s = caseSketchOf(8.0, emptyList(), listOf(io.github.bearyjd.metrologie.export.CaseBumpout(io.github.bearyjd.metrologie.export.BumpoutKind.EDGE, 5.0, 35.0, -5.0, 30.0, 4.5)))
        val b = s.bumpouts.single()
        org.junit.Assert.assertEquals(listOf(-5.0, 30.0, 5.0, 35.0, 4.5), listOf(b.x0, b.y0, b.x1, b.y1, b.protrusionMm))
    }

    @Test fun sketchIsIncompleteWhileABumpoutHasNoNumber() {
        val ok = io.github.bearyjd.metrologie.export.CaseBumpout(io.github.bearyjd.metrologie.export.BumpoutKind.EDGE, 0.0, 0.0, 1.0, 1.0, 4.5)
        org.junit.Assert.assertTrue(sketchComplete(null))
        org.junit.Assert.assertTrue(sketchComplete(io.github.bearyjd.metrologie.export.CaseSketch(5.0, emptyList(), listOf(ok))))
        org.junit.Assert.assertFalse(sketchComplete(io.github.bearyjd.metrologie.export.CaseSketch(5.0, emptyList(), listOf(ok, ok.copy(protrusionMm = Double.NaN)))))
        org.junit.Assert.assertFalse(sketchComplete(io.github.bearyjd.metrologie.export.CaseSketch(5.0, emptyList(), listOf(ok.copy(protrusionMm = 45.0)))))
        org.junit.Assert.assertFalse(sketchComplete(io.github.bearyjd.metrologie.export.CaseSketch(5.0, emptyList(), listOf(ok.copy(protrusionMm = 0.2)))))
        val cut = io.github.bearyjd.metrologie.export.CaseCutout(io.github.bearyjd.metrologie.export.CutoutRole.PORT, 0.0, 0.0, 1.0, 1.0)
        org.junit.Assert.assertFalse(sketchComplete(io.github.bearyjd.metrologie.export.CaseSketch(5.0, listOf(cut), listOf(ok))))
    }

    @Test fun typedProtrusionAcceptsPointOrCommaAndNothingElse() {
        org.junit.Assert.assertEquals(4.5, typedProtrusionMm("4.5")!!, 0.0)
        org.junit.Assert.assertEquals(4.5, typedProtrusionMm(" 4,5 ")!!, 0.0)
        for (bad in listOf("", " ", "abc", "NaN", "Infinity", "4 mm")) org.junit.Assert.assertNull(bad, typedProtrusionMm(bad))
    }
}
