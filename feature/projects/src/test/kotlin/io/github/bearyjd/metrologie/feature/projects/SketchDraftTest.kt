package io.github.bearyjd.metrologie.feature.projects

import io.github.bearyjd.metrologie.export.BumpoutKind
import io.github.bearyjd.metrologie.export.CaseBumpout
import io.github.bearyjd.metrologie.export.CaseSketch
import io.github.bearyjd.metrologie.export.OutlinePointMm
import io.github.bearyjd.metrologie.perception.shape.PhoneOutlineFit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** The sketch kept with the wizard draft. "Recreated" is what saved state does on rotation and process death: encode, then decode. */
class SketchDraftTest {
    private val camera = listOf(OutlinePointMm(-60.0, -25.0), OutlinePointMm(-40.125, -25.0), OutlinePointMm(-40.125, -15.1), OutlinePointMm(-60.0, -5.0))
    private val sketch = SketchDraft(
        150.0, 70.0, 8.3, radiusUnsure = true,
        marks = listOf(
            SketchMark(SketchRole.CAMERA, -60.0, -25.0, -40.125, -5.0, camera),
            SketchMark(SketchRole.BUMPOUT, 70.0, -6.0, 80.0, 1.0 / 3.0, protrusion = "22,27", unitChecked = true),
            SketchMark(SketchRole.BUTTON, 10.0, 33.0, 15.0, 35.0),
        ),
    )
    private val draft = WizardDraft(STEP_PHOTO, "Pixel", "150", "70,0", "8.8", typeOnly = true, sketch = sketch)
    private fun recreated(d: WizardDraft) = WizardDraft.decode(d.encode())

    @Test fun theSketchSurvivesBackAndComesOutTheSameAtTheEnd() {
        for (connected in listOf(true, false)) {
            var d = draft
            while (d.step > 0) d = d.goTo(previousStep(d.step, connected))
            assertEquals(sketch, d.sketch)
            while (d.step < STEP_GO) d = d.goTo(nextStep(d.step, connected))
            assertEquals(draft.goTo(STEP_GO), d)
            assertEquals(sketch.toCaseSketch(), d.sketchNow()!!.toCaseSketch())
            assertEquals(sketch, d.goTo(previousStep(STEP_GO, connected)).sketch)
        }
    }

    @Test fun theSketchSurvivesRecreationAndProcessDeathOnEveryStep() {
        for (step in 0 until WIZARD_STEPS) assertEquals(draft.goTo(step), recreated(recreated(draft.goTo(step))))
        // reopened from Home after process death: the photo step, with the sketch
        val home = recreated(draft.goTo(STEP_GO)).let { it.copy(step = resumeStep(it.step)) }
        assertEquals(STEP_PHOTO, home.step); assertEquals(sketch, home.sketch)
        // an outline without any marking is a sketch too
        val bare = draft.copy(sketch = sketch.copy(marks = emptyList()))
        assertEquals(bare, recreated(bare))
        assertFalse(WizardDraft(sketch = sketch).isEmpty)
    }

    @Test fun halfTypedAndOddTextComesBackAsTyped() {
        for (text in listOf("", "2.", " 4,5", "a|b c,d")) {
            val d = draft.copy(sketch = sketch.copy(marks = listOf(sketch.marks[1].copy(protrusion = text, unitChecked = false))))
            assertEquals(text, recreated(d).sketch!!.marks.single().protrusion)
        }
        val none = sketch.copy(marks = listOf(sketch.marks[1].copy(protrusion = "")))
        assertTrue(none.toCaseSketch().bumpouts.single().protrusionMm.isNaN())
        assertFalse(sketchComplete(none.toCaseSketch()))
    }

    @Test fun aDraftFromBeforeTheSketchWasKeptStillLoads() {
        val old = listOf("3", "Pixel 8 Pro", "162,7", "76.5", "8.8", "true")
        assertEquals(WizardDraft(3, "Pixel 8 Pro", "162,7", "76.5", "8.8", typeOnly = true, sketch = null), WizardDraft.decode(old))
        assertEquals("a draft without a sketch is written as before", old, WizardDraft.decode(old).encode())
    }

    @Test fun aMalformedSketchIsLeftOutAndTheTypedEntriesStay() {
        val good = draft.encode()
        val bad = listOf(
            good.dropLast(1), good.take(6) + "150|70|8", good.take(6) + "0|70.0|8.0|false", good.take(6) + "150.0|70.0|NaN|false",
            good.take(7) + listOf("LENS|0.0|0.0|1.0|1.0|false|", ""), good.take(7) + listOf("PORT|0.0|x|1.0|1.0|false|", ""),
            good.take(7) + listOf("CAMERA|0.0|0.0|1.0|1.0|false|1.0,2.0,3.0", ""),
        )
        for (b in bad) assertEquals(b.toString(), draft.copy(sketch = null), WizardDraft.decode(b))
    }

    @Test fun onlyNumbersRolesAndTypedTextAreStored() {
        // The whole content of the draft, so that a photo, its name or its path cannot get in unnoticed (OQ-44).
        assertEquals(
            listOf(
                "3", "Pixel", "150", "70,0", "8.8", "true",
                "150.0|70.0|8.3|true",
                "CAMERA|-60.0|-25.0|-40.125|-5.0|false|-60.0,-25.0 -40.125,-25.0 -40.125,-15.1 -60.0,-5.0", "",
                "BUMPOUT|70.0|-6.0|80.0|0.3333333333333333|true|", "22,27",
                "BUTTON|10.0|33.0|15.0|35.0|false|", "",
            ),
            draft.encode(),
        )
    }

    private fun fit(radiusPx: Double, agree: Boolean = true, border: Boolean = false) = PhoneOutlineFit(
        centreX = 0.0, centreY = 0.0, angleRad = 0.0, longPx = 600.0, shortPx = 280.0, areaPx = 1, cornerRadiusPx = radiusPx, radiusEstimatesAgree = agree, touchesBorder = border,
    )

    @Test fun aCornerRadiusIsAnEstimateOnlyWhenThePhotoShowsOne() {
        assertEquals(SketchRadius(9.0, unsure = false, assumed = false), sketchRadius(fit(36.0), 4.0))
        assertEquals(SketchRadius(9.0, unsure = true, assumed = false), sketchRadius(fit(36.0, agree = false), 4.0))
        for (none in listOf(null, fit(36.0, border = true))) assertEquals(SketchRadius(8.0, unsure = false, assumed = true), sketchRadius(none, 4.0))
    }

    @Test fun aDefaultRadiusStaysADefaultThroughTheDraftAndIntoTheProject() {
        val d = draft.copy(sketch = sketch.copy(radiusMm = 8.0, radiusUnsure = false, radiusAssumed = true))
        assertEquals(d, recreated(recreated(d)))
        assertTrue(d.sketch!!.toCaseSketch().cornerAssumed)
        assertFalse(sketch.toCaseSketch().cornerAssumed)
        val scaled = d.copy(length = "165", width = "63").sketchNow()!!
        assertEquals("a default does not come from the photo, so the scale does not move it", 8.0, scaled.radiusMm, 0.0)
        assertTrue(scaled.radiusAssumed)
        assertNull("an unknown fifth part is not read as a default", WizardDraft.decode(draft.encode().take(6) + "150.0|70.0|8.0|false|x")!!.sketch)
    }

    @Test fun whatIsSavedIntoTheProjectKeepsOrderPointsAndTheTypedNumber() {
        val c = sketch.toCaseSketch()
        assertEquals(8.3, c.cornerRadiusMm, 0.0)
        assertEquals(listOf("CAMERA", "BUTTON"), c.cutouts.map { it.role.name })
        assertEquals(camera, c.cutouts[0].points)
        val b = c.bumpouts.single()
        assertEquals(22.27, b.protrusionMm, 0.0); assertTrue(b.unitChecked)
    }

    @Test fun otherTypedSizesMoveTheMarkingsWithTheScaleAndNotTheTypedNumber() {
        assertSame(sketch, sketch.forSize(150.0, 70.0))
        val s = draft.copy(length = "165", width = "63").sketchNow()!!
        assertEquals(listOf(165.0, 63.0), listOf(s.lengthMm, s.widthMm))
        val button = s.marks[2]
        assertEquals(11.0, button.x0, 1e-9); assertEquals(16.5, button.x1, 1e-9); assertEquals(29.7, button.y0, 1e-9); assertEquals(31.5, button.y1, 1e-9)
        assertEquals(-66.0, s.marks[0].points[0].x, 1e-9); assertEquals(-22.5, s.marks[0].points[0].y, 1e-9)
        assertEquals("22,27", s.marks[1].protrusion)
        // the kept sketch itself is not touched, so typing the old size again gives the old sketch
        assertEquals(sketch, draft.copy(length = "165").copy(length = "150").sketchNow())
        // without a usable size it is kept but not used
        val blank = draft.copy(length = "", width = "")
        assertNull(blank.sketchNow()); assertEquals(sketch, blank.sketch)
        assertNull(draft.copy(length = "0").sketchNow())
    }

    @Test fun thePlugNoticeFromTheStringResourcesIsTheGeneratorsText() {
        val strings = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/values/strings.xml")).getElementsByTagName("string")
        fun text(name: String) = (0 until strings.length).map { strings.item(it) }.single { it.attributes.getNamedItem("name").nodeValue == name }.textContent
        fun notice(y0: Double, y1: Double) = CaseSketch(8.0, emptyList(), listOf(CaseBumpout(BumpoutKind.EDGE, -6.0, y0, 6.0, y1, 4.0))).let { it.nearMisses(150.0, 70.0).single() to it.notices(150.0, 70.0).single() }
        for ((resource, box) in listOf("plug_notice_outside" to (40.232393 to 62.0), "plug_notice_inside" to (15.0 to 29.0))) {
            val (n, generated) = notice(box.first, box.second)
            assertEquals(resource == "plug_notice_inside", n.inside)
            assertEquals(generated.replaceFirstChar { it.uppercase() } + ".", String.format(text(resource), n.number, n.distanceMm))
        }
        // Pinned, so that a change of both at once is seen as well.
        assertEquals(
            "Bump-out 1: the plug box was 5.2 mm from the nearest edge (it lay outside the edge), so the bulge is built at that edge and the width of the box along the edge was used. " +
                "Check that the case bulge is where the plug is. The place and width of the bulge are an estimate from a box dragged on a photo, not a measurement.",
            String.format(text("plug_notice_outside"), 1, "5.2"),
        )
    }
}
