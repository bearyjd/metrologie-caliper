package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.Feature
import io.github.bearyjd.metrologie.core.model.FeatureDecision
import io.github.bearyjd.metrologie.core.model.FeatureGeometry
import io.github.bearyjd.metrologie.core.model.FeatureOrigin
import io.github.bearyjd.metrologie.core.model.ModelJson
import io.github.bearyjd.metrologie.core.model.UncertaintyBasis
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.project.Ledgers
import io.github.bearyjd.metrologie.project.ProjectStore
import io.github.bearyjd.metrologie.project.StoreConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.TimeSource

/** Made-up taps with a known truth: 10 picture pixels per millimetre, photographed from straight above. No real photo is involved. */
internal object Taps {
    const val W = 2000; const val H = 1500
    private fun p(x: Double, y: Double) = OutlinePoint(x, y)

    /** A 150 x 70 mm box with sharp corners. */
    val sharpBox = TappedOutline(W, H, listOf(p(250.0, 400.0), p(1750.0, 400.0), p(1750.0, 1100.0), p(250.0, 1100.0)))

    /** The same box with every corner tapped as a rounding of 10 mm: the two ends of the straight sides and one point on the arc. */
    val roundedBox = TappedOutline(
        W, H,
        listOf(
            p(350.0, 400.0), p(1650.0, 400.0), p(1720.71, 429.29), p(1750.0, 500.0), p(1750.0, 1000.0), p(1720.71, 1070.71),
            p(1650.0, 1100.0), p(350.0, 1100.0), p(279.29, 1070.71), p(250.0, 1000.0), p(250.0, 500.0), p(279.29, 429.29),
        ),
    )

    /** An L: 120 mm along the top (edge 1), 90 mm down the left (edge 6), arms 40 and 50 mm wide. */
    val ell = TappedOutline(W, H, listOf(p(300.0, 300.0), p(1500.0, 300.0), p(1500.0, 700.0), p(800.0, 700.0), p(800.0, 1200.0), p(300.0, 1200.0)))

    fun reading(id: String, mm: Double, c: Confirmation = Confirmation.CONFIRMED_BY_USER, s: ValueSource = ValueSource.MANUAL_ENTRY) = OutlineReading(id, mm, c, s)
}

/** The needs-a-reading reducer on its own: no session, no files. */
class TappedOutlineTest {
    private val l = Taps.reading("m-0001", 150.0); private val w = Taps.reading("m-0002", 70.0); private val t = Taps.reading("m-0003", 9.0)

    @Test fun aBoxIsSaidToBeABoxAndAsksForTheLongSideTheShortSideAndTheHeightInThatOrder() {
        val shape = assertIs<OutlineShape.Box>(PhotoOutline.shape(Taps.sharpBox))
        assertEquals(0, shape.roundedCorners)
        // edge 0 runs along the top (1500 px), edge 1 down the right (700 px): the first reading is the longer pair
        assertEquals(0 to 1, shape.firstEdge % 2 to shape.secondEdge % 2)
        val e = PhotoOutline.evaluate(Taps.sharpBox, OutlineReadings())
        assertEquals(listOf(NeedKind.FIRST_SIDE, NeedKind.SECOND_SIDE, NeedKind.HEIGHT), e.needs.map { it.kind })
        assertTrue(e.needs.all { it.state == NeedState.MISSING && it.valueMm == null })
        assertEquals(3, e.problems.size, e.problems.toString())
        assertTrue(e.problems.all { it.startsWith("A reading is missing: measure") }, e.problems.toString())
        assertFalse(e.ready)
        assertNull(e.derived, "no reading, no size: nothing is derived from pixels alone")
    }

    @Test fun everyMissingOrUnconfirmedReadingKeepsTheCaseFromBeingMade() {
        for (r in listOf(OutlineReadings(l, w, null), OutlineReadings(l, null, t), OutlineReadings(null, w, t))) {
            val e = PhotoOutline.evaluate(Taps.sharpBox, r)
            assertFalse(e.ready, r.toString())
            assertEquals(1, e.needs.count { it.state == NeedState.MISSING })
            assertEquals(1, e.problems.size, e.problems.toString())
        }
        val pending = PhotoOutline.evaluate(Taps.sharpBox, OutlineReadings(l, w, t.copy(confirmation = Confirmation.PROPOSED)))
        assertFalse(pending.ready)
        assertEquals(NeedState.NOT_CONFIRMED, pending.needs.single { it.kind == NeedKind.HEIGHT }.state)
        assertEquals(9.0, pending.needs.single { it.kind == NeedKind.HEIGHT }.valueMm)
        assertTrue(pending.problems.single().contains("not confirmed yet"), pending.problems.toString())
        // a guess is not a reading, however it is confirmed
        val guess = PhotoOutline.evaluate(Taps.sharpBox, OutlineReadings(l.copy(source = ValueSource.USER_ASSUMPTION), w, t))
        assertFalse(guess.ready)
        assertTrue(guess.problems.single().contains("not a caliper reading"), guess.problems.toString())
    }

    @Test fun aBoxWithItsThreeReadingsIsReadyAndItsRadiusIsAnEstimateNeverAMeasurement() {
        val sharp = PhotoOutline.evaluate(Taps.sharpBox, OutlineReadings(l, w, t))
        assertTrue(sharp.ready, sharp.problems.toString())
        val d = assertNotNull(sharp.derived)
        assertEquals(0.0, d.cornerRadiusMm); assertTrue(d.cornerRadiusAssumed, "no rounding tapped: the radius is the ASSUMED default, not an estimate")
        assertEquals(UncertaintyBasis.PLACEHOLDER, d.uncertainty.basis)
        assertEquals(OutlineCasePlan.BoxCase(io.github.bearyjd.metrologie.export.CaseSketch(0.0, emptyList(), emptyList(), cornerAssumed = true)), sharp.plan)

        val round = PhotoOutline.evaluate(Taps.roundedBox, OutlineReadings(l, w, t))
        assertTrue(round.ready, round.problems.toString())
        assertEquals(4, assertIs<OutlineShape.Box>(round.shape).roundedCorners)
        val rd = assertNotNull(round.derived)
        assertFalse(rd.cornerRadiusAssumed)
        assertTrue(abs(rd.cornerRadiusMm!! - 10.0) < 0.05, "tapped on a 10 mm rounding: ${rd.cornerRadiusMm}")
        assertTrue(rd.basis.contains("ESTIMATED") && rd.basis.contains("not measured") && rd.basis.contains("PLACEHOLDER") && rd.basis.contains("m-0001") && rd.basis.contains("m-0002"), rd.basis)
        assertEquals(listOf("m-0001", "m-0002"), rd.readingIds)
        assertTrue(rd.sigmaMm > 0)
    }

    @Test fun readingsThatDisagreeWithTheTapsRefuseWithThePlainTiltMessageAndNothingIsDerived() {
        // 95 mm read against 70 mm tapped: above the upper limit of 15 percent, so the readings and the taps probably describe different sides
        val e = PhotoOutline.evaluate(Taps.sharpBox, OutlineReadings(l, Taps.reading("m-0002", 95.0), t))
        assertFalse(e.ready); assertNull(e.derived); assertNull(e.plan); assertEquals(emptyList(), e.exportNotes)
        assertTrue(e.problems.single().contains("disagree") && e.problems.single().contains("15.0 %") && e.problems.single().contains("Nothing was averaged or adjusted"), e.problems.toString())
        // a picture taken at a slant: opposite sides differ in the picture, whatever the readings are
        val slant = Taps.sharpBox.copy(taps = listOf(OutlinePoint(250.0, 400.0), OutlinePoint(1750.0, 400.0), OutlinePoint(1700.0, 1100.0), OutlinePoint(300.0, 1100.0)))
        assertIs<OutlineShape.Box>(PhotoOutline.shape(slant), "a slight slant is still read as a box, and then refused by the tilt check")
        val s = PhotoOutline.evaluate(slant, OutlineReadings(l, w, t))
        assertFalse(s.ready)
        assertTrue(s.problems.any { it.contains("straight above") }, s.problems.toString())
    }

    @Test fun aBoxWhoseReadingsDisagreeWithTheTapsBelowTheUpperLimitIsFittedToTheReadingsWithANotice() {
        // 75 mm read against 70 mm tapped is 6.9 percent: refused before F5, now the readings win (owner decision, 2026-12-19)
        val e = PhotoOutline.evaluate(Taps.sharpBox, OutlineReadings(l, Taps.reading("m-0002", 75.0), t))
        assertTrue(e.ready, e.problems.toString())
        val d = assertNotNull(e.derived); val adj = assertNotNull(d.adjustment)
        assertEquals(OutlineAdjustmentKind.BOX_BOTH_READINGS, adj.kind); assertTrue(adj.noticeNeeded); assertNull(adj.stretchPercent)
        assertTrue(abs(adj.disagreementPercent - 6.9) < 0.05, "${adj.disagreementPercent}")
        // the case is the two readings; the tapped corners are fitted onto them
        assertEquals(150.0, d.verticesMm.maxOf { it.x } - d.verticesMm.minOf { it.x }, 1e-9); assertEquals(75.0, d.verticesMm.maxOf { it.y } - d.verticesMm.minOf { it.y }, 1e-9)
        val note = e.exportNotes.single()
        assertTrue(note.contains("ADJUSTED TO THE CALIPER READINGS") && note.contains("6.9 %") && note.contains("side A and side B") && note.contains("not a measurement"), note)
        assertTrue(d.basis.contains("ADJUSTED to the two confirmed readings") && d.basis.contains("ESTIMATED") && d.basis.contains("PLACEHOLDER"), d.basis)
        // within the silent limit nothing is said, and the number is still in the record and the basis
        val quiet = PhotoOutline.evaluate(Taps.sharpBox, OutlineReadings(l, Taps.reading("m-0002", 71.0), t))
        assertTrue(quiet.ready); assertEquals(emptyList(), quiet.exportNotes)
        assertFalse(quiet.derived!!.adjustment!!.noticeNeeded); assertTrue(quiet.derived!!.adjustment!!.disagreementPercent in 1.3..1.5)
        assertTrue(quiet.derived!!.basis.contains("two scales 1.4 %"), quiet.derived!!.basis)
    }

    @Test fun readingsAdjustAnOutlineThatIsNotABoxAndEverythingTappedMovesWithTheSameTwoScales() {
        // The L at 10 px per mm: edge A (edge 1) is 120 mm, edge B (edge 6) is tapped 90 mm long. The caliper says 96.4 mm for edge B:
        // 6.6 percent apart, the size of the disagreement in the run of 2026-12-19 that was refused then.
        val marks = listOf(
            OutlineMark(MarkKind.OPENING_BACK, OutlinePoint(400.0, 400.0), OutlinePoint(600.0, 600.0)),
            OutlineMark(MarkKind.STANDS_OUT, OutlinePoint(1400.0, 450.0), OutlinePoint(1500.0, 550.0), 4.5),
        )
        val o = Taps.ell.copy(marks = marks)
        val rawTaps = o.taps.map { it.copy() }
        val a = Taps.reading("m-0001", 120.0); val b = Taps.reading("m-0002", 96.4); val h = Taps.reading("m-0003", 12.0)
        val e = PhotoOutline.evaluate(o, OutlineReadings(a, b, h))
        assertTrue(e.ready, e.problems.toString())
        val plan = assertIs<OutlineCasePlan.PolygonCase>(e.plan)
        val v = plan.outline.vertices
        fun len(i: Int, j: Int) = kotlin.math.sqrt((v[i].x - v[j].x) * (v[i].x - v[j].x) + (v[i].y - v[j].y) * (v[i].y - v[j].y))
        assertEquals(120.0, len(0, 1), 1e-9, "edge A is exactly its reading"); assertEquals(96.4, len(5, 0), 1e-9, "edge B is exactly its reading")
        // one scale along edge A (x here) and one across it (y): 0.1 and 96.4 / 900 mm per picture pixel, about the centre of the taps (900, 750)
        val ky = 96.4 / 900.0
        o.taps.forEachIndexed { i, p -> assertEquals((p.x - 900.0) * 0.1, v[i].x, 1e-9, "x of corner $i"); assertEquals((p.y - 750.0) * ky, v[i].y, 1e-9, "y of corner $i") }
        // the opening and the plug mark moved with the same two scales
        val cut = plan.features.cutouts.single()
        assertEquals(listOf(-50.0, -30.0), listOf(cut.x0, cut.x1).map { kotlin.math.round(it * 1e9) / 1e9 })
        assertEquals(-350.0 * ky, cut.y0, 1e-9); assertEquals(-150.0 * ky, cut.y1, 1e-9)
        val bump = plan.features.bumpouts.single()
        assertEquals(50.0, bump.x0, 1e-9); assertEquals(60.0, bump.x1, 1e-9); assertEquals(-300.0 * ky, bump.y0, 1e-9); assertEquals(-200.0 * ky, bump.y1, 1e-9)
        assertEquals(4.5, bump.protrusionMm, "the typed protrusion is not scaled: it is a number from the caliper")
        // the record of the adjustment, and the notice with the numbers
        val d = assertNotNull(e.derived); val adj = assertNotNull(d.adjustment)
        assertEquals(OutlineAdjustmentKind.PER_AXIS, adj.kind); assertTrue(adj.noticeNeeded)
        assertTrue(abs(adj.disagreementPercent - 6.639) < 0.001 && abs(adj.stretchPercent!! - 7.111) < 0.001, "$adj")
        val note = e.exportNotes.single()
        for (part in listOf("ADJUSTED TO THE CALIPER READINGS", "disagreed by 6.6 %", "stretched by 7.1 % across edge A", "a point is off", "not taken from straight above", "belongs to another edge", "still an estimate", "PLACEHOLDER", "not a measurement")) {
            assertTrue(note.contains(part), "$part missing in: $note")
        }
        // honesty: the adjusted outline is a derived estimate; only the two readings are measured; the raw taps are untouched
        assertTrue(d.basis.contains("ESTIMATED") && d.basis.contains("not measured") && d.basis.contains("ADJUSTED to the two confirmed readings") && d.basis.contains("PLACEHOLDER") && d.basis.contains("6.6 %"), d.basis)
        assertEquals(d.basis, plan.outline.basis); assertTrue(d.sigmaMm > 0)
        assertEquals(rawTaps, o.taps)
        // a reading that makes the taps too long squeezes them, and says so
        val squeezed = PhotoOutline.evaluate(o, OutlineReadings(a, Taps.reading("m-0002", 84.0), h))
        assertTrue(squeezed.ready, squeezed.problems.toString())
        assertTrue(squeezed.exportNotes.single().contains("squeezed by 6.7 % across edge A"), squeezed.exportNotes.toString())
        // within the silent limit: adjusted, reported in the record and the basis, no notice
        val quiet = PhotoOutline.evaluate(o, OutlineReadings(a, Taps.reading("m-0002", 91.0), h))
        assertTrue(quiet.ready); assertEquals(emptyList(), quiet.exportNotes)
        assertEquals(OutlineAdjustmentKind.PER_AXIS, quiet.derived!!.adjustment!!.kind); assertFalse(quiet.derived!!.adjustment!!.noticeNeeded)
        assertEquals(91.0, quiet.derived!!.verticesMm.maxOf { it.y } - quiet.derived!!.verticesMm.minOf { it.y }, 1e-9)
        // one measurement given for both edges is not two readings
        val same = PhotoOutline.evaluate(o, OutlineReadings(a, a, h))
        assertFalse(same.ready); assertNull(same.derived); assertTrue(same.problems.any { it.contains("same measurement") }, same.problems.toString())
        // a reading that is not a number above zero never gives a size
        for (bad in listOf(Double.NaN, 0.0, -5.0, Double.POSITIVE_INFINITY)) {
            val r = PhotoOutline.evaluate(o, OutlineReadings(a, Taps.reading("m-0002", bad), h))
            assertFalse(r.ready, "$bad"); assertNull(r.derived, "$bad"); assertNull(r.plan, "$bad")
        }
    }

    @Test fun aNearSquareBoxWhoseFirstReadingIsTheSmallerOneStillPutsItsFeaturesOnTheRightSide() {
        // 100.5 px/10 by 100 px/10: the top side is the longer in the picture, but the user's reading of it is the smaller number.
        val sq = TappedOutline(Taps.W, Taps.H, listOf(OutlinePoint(500.0, 300.0), OutlinePoint(1505.0, 300.0), OutlinePoint(1505.0, 1300.0), OutlinePoint(500.0, 1300.0)),
            marks = listOf(OutlineMark(MarkKind.OPENING_SIDE, OutlinePoint(900.0, 300.0), OutlinePoint(1100.0, 350.0))))
        val e = PhotoOutline.evaluate(sq, OutlineReadings(Taps.reading("m-0001", 100.0), Taps.reading("m-0002", 100.4), t))
        assertTrue(e.ready, e.problems.toString())
        val cut = assertIs<OutlineCasePlan.BoxCase>(e.plan).sketch.cutouts.single()
        // the mark sits in the middle of a side that runs along the first reading (x), at one end of the second (y): about 20 mm wide, 5 mm deep
        assertTrue(abs((cut.x1 - cut.x0) - 20.0) < 0.5 && abs((cut.y1 - cut.y0) - 5.0) < 0.5, cut.toString())
        assertTrue(abs((cut.x0 + cut.x1) / 2) < 1.0 && abs(abs((cut.y0 + cut.y1) / 2) - 47.7) < 0.5, cut.toString())
    }

    @Test fun marksBecomeFeaturesAndAFeatureThatStandsOutNeedsItsNumber() {
        val marked = Taps.sharpBox.copy(marks = listOf(
            OutlineMark(MarkKind.OPENING_BACK, OutlinePoint(400.0, 500.0), OutlinePoint(600.0, 700.0)),
            OutlineMark(MarkKind.STANDS_OUT, OutlinePoint(1650.0, 700.0), OutlinePoint(1750.0, 800.0)),
        ))
        val missing = PhotoOutline.evaluate(marked, OutlineReadings(l, w, t))
        assertFalse(missing.ready)
        assertEquals(NeedItem(NeedKind.STANDS_OUT, NeedState.MISSING, null, 1, null), missing.needs.last())
        assertTrue(missing.problems.any { it.contains("how far marked feature 2 stands out") }, missing.problems.toString())
        val done = PhotoOutline.evaluate(marked.copy(marks = marked.marks.map { if (it.kind == MarkKind.STANDS_OUT) it.copy(protrusionMm = 4.5) else it }), OutlineReadings(l, w, t))
        assertTrue(done.ready, done.problems.toString())
        val sketch = assertIs<OutlineCasePlan.BoxCase>(done.plan).sketch
        val cam = sketch.cutouts.single()
        assertEquals(io.github.bearyjd.metrologie.export.CutoutRole.CAMERA, cam.role)
        assertTrue(abs(cam.x0 + 60.0) < 1e-6 && abs(cam.x1 + 40.0) < 1e-6 && abs(cam.y0 + 25.0) < 1e-6 && abs(cam.y1 + 5.0) < 1e-6, cam.toString())
        assertEquals(4.5, sketch.bumpouts.single().protrusionMm)
        // a feature that does not fit refuses the case; it is never left out
        val off = PhotoOutline.evaluate(Taps.sharpBox.copy(marks = listOf(OutlineMark(MarkKind.OPENING_SIDE, OutlinePoint(1850.0, 100.0), OutlinePoint(1950.0, 200.0)))), OutlineReadings(l, w, t))
        assertFalse(off.ready); assertNull(off.plan)
        assertTrue(off.problems.single().contains("outside the object"), off.problems.toString())
    }

    // Step F6: the box of the owner's run of 2026-12-19 (side A 155.47 mm, side B 75.5 mm, height 8.3 mm, four sharp corners) at 10 px per mm.
    private val ownerBox = TappedOutline(Taps.W, Taps.H, listOf(OutlinePoint(200.0, 300.0), OutlinePoint(1754.7, 300.0), OutlinePoint(1754.7, 1055.0), OutlinePoint(200.0, 1055.0)))
    private val ownerReadings = OutlineReadings(Taps.reading("m-0001", 155.47), Taps.reading("m-0002", 75.5), Taps.reading("m-0003", 8.3))
    private fun out(x0: Double, y0: Double, x1: Double, y1: Double, mm: Double? = 4.0, checked: Boolean = false) = OutlineMark(MarkKind.STANDS_OUT, OutlinePoint(x0, y0), OutlinePoint(x1, y1), mm, checked)

    @Test fun aMarkDraggedOnlyOverTheVisiblePlugIsAcceptedOnEverySideWithTheFootprintOfAMarkOnTheEdge() {
        // per side: a mark on the object touching the edge, and one only over the plug, outside the outline; both 12 mm wide along the edge
        val sides = listOf(
            "below the bottom edge" to (out(900.0, 1005.0, 1020.0, 1055.0) to out(900.0, 1060.0, 1020.0, 1280.0)),
            "above the top edge" to (out(900.0, 300.0, 1020.0, 350.0) to out(900.0, 80.0, 1020.0, 295.0)),
            "right of the right end" to (out(1704.7, 600.0, 1754.7, 720.0) to out(1760.0, 600.0, 1980.0, 720.0)),
            "left of the left end" to (out(200.0, 600.0, 250.0, 720.0) to out(10.0, 600.0, 195.0, 720.0)),
        )
        for ((name, pair) in sides) {
            val (on, over) = pair
            fun bump(m: OutlineMark): io.github.bearyjd.metrologie.export.CaseBumpout {
                val e = PhotoOutline.evaluate(ownerBox.copy(marks = listOf(m)), ownerReadings)
                assertTrue(e.ready, "$name: ${e.problems}")
                return assertIs<OutlineCasePlan.BoxCase>(e.plan).sketch.bumpouts.single()
            }
            val a = bump(on); val b = bump(over)
            val alongX = name.contains("edge")
            // the footprint is the extent along the edge: the same for both, 12 mm
            if (alongX) { assertEquals(a.x0, b.x0, 1e-9, name); assertEquals(a.x1, b.x1, 1e-9, name); assertEquals(12.0, b.x1 - b.x0, 1e-6, name) }
            else { assertEquals(a.y0, b.y0, 1e-9, name); assertEquals(a.y1, b.y1, 1e-9, name); assertEquals(12.0, b.y1 - b.y0, 1e-6, name) }
            // the mark over the plug is centred outside the object: the refusal of the owner's run
            assertTrue(abs((b.x0 + b.x1) / 2) > 155.47 / 2 || abs((b.y0 + b.y1) / 2) > 75.5 / 2, "$name: $b")
            assertEquals(4.0, b.protrusionMm, "the number is the typed one, never taken from the picture")
        }
        // a mark that meets no edge is refused and told what to do
        for (far in listOf(out(900.0, 1260.0, 1020.0, 1480.0), out(900.0, 600.0, 1020.0, 700.0))) { // 20 mm below the edge: past the near-miss limit of step F7
            val e = PhotoOutline.evaluate(ownerBox.copy(marks = listOf(far)), ownerReadings)
            assertFalse(e.ready); assertNull(e.plan)
            val p = e.problems.single()
            assertTrue(p.startsWith("Bump-out 1 is not at an edge of the object") && p.contains("drag the box over the place where the plug meets the edge of the object") && p.contains("the box may reach past the edge"), p)
        }
    }

    @Test fun aMarkAFewMillimetresOffTheEdgeIsAcceptedWithANoticeAndGivesTheFootprintOfAMarkOnTheEdge() {
        // Step F7, the owner's run of 2026-12-19 after F6: the mark over the plug was 5.2 mm from the edge and was refused. 10 px are 1 mm here.
        fun eval(m: OutlineMark) = PhotoOutline.evaluate(ownerBox.copy(marks = listOf(m)), ownerReadings)
        val on = eval(out(900.0, 1005.0, 1020.0, 1055.0)); val off = eval(out(900.0, 1107.32393, 1020.0, 1280.0))
        assertTrue(on.ready && off.ready, off.problems.toString())
        assertEquals(emptyList(), on.notices, "a mark at the edge needs no notice")
        val n = off.notices.single()
        assertTrue(n.startsWith("Bump-out 1: the plug box was 5.2 mm from the nearest edge (it lay outside the edge)") && n.endsWith("."), n)
        assertTrue(n.contains("the width of the box along the edge was used") && n.contains("Check that the case bulge is where the plug is") && n.contains("an estimate from a box dragged on a photo, not a measurement"), n)
        assertFalse(Regex("""\d\.\d{2,}""").containsMatchIn(n), n)
        val a = assertIs<OutlineCasePlan.BoxCase>(on.plan).sketch.bumpouts.single(); val b = assertIs<OutlineCasePlan.BoxCase>(off.plan).sketch.bumpouts.single()
        assertEquals(a.x0, b.x0, 1e-9); assertEquals(a.x1, b.x1, 1e-9); assertEquals(4.0, b.protrusionMm, "the number is the typed one")
        // the notice is not an export note of the session: the export adds it by itself, once
        assertEquals(emptyList(), off.exportNotes)
        // a mark on the object that ends 8 mm short of the edge: the same, and the notice says which way it missed
        val short = eval(out(900.0, 900.0, 1020.0, 975.0))
        assertTrue(short.ready && short.notices.single().contains("8 mm from the nearest edge (it ended short of the edge)"), short.problems.toString() + short.notices)
        // near a corner, about as near two edges: refused, the edge is not guessed, and no notice is given for a refused mark
        val corner = eval(out(1594.7, 895.0, 1694.7, 995.0)) // ends 6 mm short of the bottom edge and of the right end
        assertFalse(corner.ready); assertEquals(emptyList(), corner.notices)
        assertTrue(corner.problems.single().let { it.startsWith("Bump-out 1 is not at an edge of the object (it is 6 mm from the nearest edge) and another edge is about as near") }, corner.problems.toString())
        // the outline that is not a box follows the same rule: 6 mm above the L's top edge (picture y = 300)
        val r = OutlineReadings(Taps.reading("m-0001", 120.0), Taps.reading("m-0002", 90.0), Taps.reading("m-0003", 12.0))
        val ellOn = PhotoOutline.evaluate(Taps.ell.copy(marks = listOf(out(800.0, 300.0, 1000.0, 350.0))), r)
        val ellOff = PhotoOutline.evaluate(Taps.ell.copy(marks = listOf(out(800.0, 80.0, 1000.0, 240.0))), r)
        assertTrue(ellOn.ready && ellOff.ready, ellOff.problems.toString()); assertEquals(emptyList(), ellOn.notices)
        assertTrue(ellOff.notices.single().startsWith("Bump-out 1: the plug box was 6 mm from the nearest edge (it lay outside the edge)"), ellOff.notices.toString())
        val p = assertIs<OutlineCasePlan.PolygonCase>(ellOn.plan).features.bumpouts.single(); val q = assertIs<OutlineCasePlan.PolygonCase>(ellOff.plan).features.bumpouts.single()
        assertEquals(p.x0, q.x0, 1e-9); assertEquals(p.x1, q.x1, 1e-9)
    }

    @Test fun onABoxTurnedInThePhotoAMarkOverThePlugIsNotWidenedByItsWholeReachAndAMarkAcrossTheObjectIsRefused() {
        // The owner's box turned by 10 degrees about (1000, 700). The plug is 12 mm wide, in the middle of the long edge that is lower
        // in the picture, and stands straight out of it. The mark is the upright picture rectangle around the first [out] mm of it.
        val t = 10.0 * kotlin.math.PI / 180; val c = kotlin.math.cos(t); val s = kotlin.math.sin(t)
        fun pic(u: Double, v: Double) = OutlinePoint(1000.0 + u * c - v * s, 700.0 + u * s + v * c) // u along the length, v across, picture px
        val turnedBox = TappedOutline(Taps.W, Taps.H, listOf(pic(-777.35, -377.5), pic(777.35, -377.5), pic(777.35, 377.5), pic(-777.35, 377.5)))
        fun around(u0: Double, v0: Double, u1: Double, v1: Double): OutlineMark {
            val q = listOf(pic(u0, v0), pic(u1, v0), pic(u1, v1), pic(u0, v1))
            return out(q.minOf { it.x }, q.minOf { it.y }, q.maxOf { it.x }, q.maxOf { it.y })
        }
        fun along(m: OutlineMark): Double {
            val e = PhotoOutline.evaluate(turnedBox.copy(marks = listOf(m)), ownerReadings)
            assertTrue(e.ready, e.problems.toString())
            val b = assertIs<OutlineCasePlan.BoxCase>(e.plan).sketch.bumpouts.single()
            assertTrue(b.x0 <= -6.0 + 1e-6 && b.x1 >= 6.0 - 1e-6, "the plug, 12 mm in the middle of the long edge, is inside the footprint: $b")
            return b.x1 - b.x0
        }
        // The bounding box of the mark in the object's frame is 19.5 mm along the edge for 22 mm out and 22.3 mm for 30 mm out.
        // Only the part near the edge counts now: never less than the plug, clearly less than the bounding box. ESTIMATED either way.
        val w22 = along(around(-60.0, 377.5, 60.0, 597.5)); val w30 = along(around(-60.0, 377.5, 60.0, 677.5))
        assertEquals(16.29, w22, 0.05); assertEquals(17.66, w30, 0.05)
        // a mark from above the object down across it and out below: refused, it does not say which edge
        val acrossAll = PhotoOutline.evaluate(turnedBox.copy(marks = listOf(around(-60.0, -450.0, 60.0, 450.0))), ownerReadings)
        assertFalse(acrossAll.ready); assertNull(acrossAll.plan)
        assertTrue(acrossAll.problems.single().let { it.startsWith("Bump-out 1 is at more than one edge of the object") && it.contains("not across the object") }, acrossAll.problems.toString())
    }

    @Test fun onAnOutlineThatIsNotABoxAMarkOverThePlugIsAcceptedToo() {
        val r = OutlineReadings(Taps.reading("m-0001", 120.0), Taps.reading("m-0002", 90.0), Taps.reading("m-0003", 12.0))
        fun bump(m: OutlineMark): io.github.bearyjd.metrologie.export.CaseBumpout {
            val e = PhotoOutline.evaluate(Taps.ell.copy(marks = listOf(m)), r)
            assertTrue(e.ready, e.problems.toString())
            return assertIs<OutlineCasePlan.PolygonCase>(e.plan).features.bumpouts.single()
        }
        // the L's top edge is at picture y = 300: one mark below it on the object, one above it over the plug
        val on = bump(out(800.0, 300.0, 1000.0, 350.0)); val over = bump(out(800.0, 80.0, 1000.0, 295.0))
        assertEquals(on.x0, over.x0, 1e-9); assertEquals(on.x1, over.x1, 1e-9); assertEquals(20.0, over.x1 - over.x0, 1e-6)
        val far = PhotoOutline.evaluate(Taps.ell.copy(marks = listOf(out(800.0, 40.0, 1000.0, 120.0))), r) // 18 mm above the edge: past the near-miss limit of step F7
        assertFalse(far.ready)
        assertTrue(far.problems.single().let { it.startsWith("Bump-out 1 is not at an edge of the outline") && it.contains("drag the box over the place where the plug meets the edge of the outline") }, far.problems.toString())
    }

    @Test fun aTypedNumberAboveTwentyMillimetresWaitsForTheUnitCheckAndIsNeverAMeasurement() {
        val over = out(1760.0, 600.0, 1980.0, 720.0, 22.27)
        val asked = PhotoOutline.evaluate(ownerBox.copy(marks = listOf(over)), ownerReadings)
        assertFalse(asked.ready); assertNull(asked.plan)
        assertEquals(NeedItem(NeedKind.STANDS_OUT, NeedState.NOT_CONFIRMED, null, 0, 22.27), asked.needs.last())
        val why = asked.problems.single()
        assertTrue(why.contains("typed as 22.27") && why.contains("more than 20 mm") && why.contains(io.github.bearyjd.metrologie.export.CaseSketch.UNIT_CHECK_PHRASE), why)
        val yes = PhotoOutline.evaluate(ownerBox.copy(marks = listOf(over.copy(protrusionChecked = true))), ownerReadings)
        assertTrue(yes.ready, yes.problems.toString())
        assertEquals(NeedState.DONE, yes.needs.last().state)
        val b = assertIs<OutlineCasePlan.BoxCase>(yes.plan).sketch.bumpouts.single()
        assertEquals(22.27, b.protrusionMm); assertTrue(b.unitChecked)
        // 20 mm exactly as before: no question
        val twenty = PhotoOutline.evaluate(ownerBox.copy(marks = listOf(over.copy(protrusionMm = 20.0))), ownerReadings)
        assertTrue(twenty.ready, twenty.problems.toString()); assertEquals(NeedState.DONE, twenty.needs.last().state)
        // refused whatever was confirmed: below the lower limit, above the hard limit
        for (bad in listOf(0.4, 80.5, 2227.0)) for (checked in listOf(false, true)) {
            val e = PhotoOutline.evaluate(ownerBox.copy(marks = listOf(over.copy(protrusionMm = bad, protrusionChecked = checked))), ownerReadings)
            assertFalse(e.ready, "$bad"); assertTrue(e.problems.single().contains("must be between 0.5 and 80 mm"), e.problems.toString())
        }
        // not a number, negative, nothing typed: the line stays open
        for (bad in listOf(Double.NaN, -3.0, null)) {
            val e = PhotoOutline.evaluate(ownerBox.copy(marks = listOf(over.copy(protrusionMm = bad, protrusionChecked = true))), ownerReadings)
            assertFalse(e.ready, "$bad"); assertEquals(NeedState.MISSING, e.needs.last().state, "$bad")
        }
    }

    @Test fun anOutlineThatIsNotABoxSaysWhyAndAsksForTwoEdgesAndTheHeight() {
        val shape = assertIs<OutlineShape.Polygon>(PhotoOutline.shape(Taps.ell))
        assertTrue(shape.whyNotABox.isNotBlank())
        assertEquals(0 to 5, shape.firstEdge to shape.secondEdge, "the longest edge sets the scale, the long edge across it checks it")
        val a = Taps.reading("m-0001", 120.0); val b = Taps.reading("m-0002", 90.0); val h = Taps.reading("m-0003", 12.0)
        val e = PhotoOutline.evaluate(Taps.ell, OutlineReadings(a, b, h))
        assertTrue(e.ready, e.problems.toString())
        val plan = assertIs<OutlineCasePlan.PolygonCase>(e.plan)
        assertEquals(6, plan.outline.vertices.size)
        assertEquals(120.0, plan.outline.vertices.maxOf { it.x } - plan.outline.vertices.minOf { it.x }, 1e-9)
        assertEquals(listOf("m-0001", "m-0002"), plan.outline.scaleReadings.map { it.id }); assertEquals("m-0003", plan.outline.height?.id)
        val d = assertNotNull(e.derived)
        assertNull(d.cornerRadiusMm)
        assertTrue(d.basis.contains("ASSUMED taken from straight above") && d.basis.contains("Proposed in ADR-0018"), d.basis)
        assertEquals(emptyList(), e.exportNotes, "readings that agree with the taps need no notice")
        // above the upper limit (110 mm read against 90 mm tapped is 18.2 percent) the outline is not adjusted: the case is refused
        val bad = PhotoOutline.evaluate(Taps.ell, OutlineReadings(a, Taps.reading("m-0002", 110.0), h))
        assertFalse(bad.ready); assertNull(bad.derived)
        assertTrue(bad.problems.single().contains("disagree with the tapped outline") && bad.problems.single().contains("18.2 %") && bad.problems.single().contains("15.0 %"), bad.problems.toString())
        // another edge can be chosen for either reading
        val chosen = assertIs<OutlineShape.Polygon>(PhotoOutline.shape(Taps.ell.copy(scaleEdge = 5, checkEdge = 2)))
        assertEquals(5 to 2, chosen.firstEdge to chosen.secondEdge)
        val e2 = PhotoOutline.evaluate(Taps.ell.copy(scaleEdge = 5, checkEdge = 2), OutlineReadings(Taps.reading("m-0001", 90.0), Taps.reading("m-0002", 70.0), h))
        assertTrue(e2.ready, e2.problems.toString())
    }

    @Test fun theSecondReadingIsAskedForOnASquareEdgeSoADisagreementAdjustsTheOutlineInsteadOfRefusing() {
        // A house shape at 10 px per mm: base 100 mm (edge 1), walls 30 mm square to it, roof slants 99.9 mm at 60 degrees.
        // Review finding on F5: the longer slant used to be asked for, and a slant only checks, so 6.6 percent was refused.
        fun p(x: Double, y: Double) = OutlinePoint(x, y)
        val house = TappedOutline(Taps.W, Taps.H, listOf(p(300.0, 200.0), p(1300.0, 200.0), p(1300.0, 500.0), p(800.0, 1365.0), p(300.0, 500.0)))
        val shape = assertIs<OutlineShape.Polygon>(PhotoOutline.shape(house))
        assertEquals(0 to 1, shape.firstEdge to shape.secondEdge, "the wall square to the base, not the longer roof slant")
        val e = PhotoOutline.evaluate(house, OutlineReadings(Taps.reading("m-0001", 100.0), Taps.reading("m-0002", 30.0 / 0.934), Taps.reading("m-0003", 12.0)))
        assertTrue(e.ready, e.problems.toString())
        val adj = assertNotNull(assertNotNull(e.derived).adjustment)
        assertEquals(OutlineAdjustmentKind.PER_AXIS, adj.kind); assertEquals(6.6, adj.disagreementPercent, 1e-6)
        assertTrue(e.exportNotes.single().contains("ADJUSTED TO THE CALIPER READINGS"), e.exportNotes.toString())
    }

    @Test fun tapsThatMakeNoOutlineGiveThePlainRefusalAndNoList() {
        val two = PhotoOutline.evaluate(TappedOutline(Taps.W, Taps.H, Taps.sharpBox.taps.take(2)), OutlineReadings(l, w, t))
        assertIs<OutlineShape.Invalid>(two.shape); assertFalse(two.ready); assertTrue(two.needs.isEmpty())
        assertEquals(listOf("Tap at least three different points to make an outline."), two.problems)
        val crossed = Taps.sharpBox.copy(taps = listOf(Taps.sharpBox.taps[0], Taps.sharpBox.taps[2], Taps.sharpBox.taps[1], Taps.sharpBox.taps[3]))
        assertTrue(assertIs<OutlineShape.Invalid>(PhotoOutline.shape(crossed)).message.contains("crosses itself"))
    }
}

/** Which side readings a change of the outline leaves on another edge. Pixels only. */
class MovedSidesTest {
    private fun p(x: Double, y: Double) = OutlinePoint(x, y)
    private val both = setOf(NeedKind.FIRST_SIDE, NeedKind.SECOND_SIDE)
    private fun TappedOutline.moved(i: Int, dx: Double, dy: Double) = copy(taps = taps.mapIndexed { k, t -> if (k == i) p(t.x + dx, t.y + dy) else t })

    @Test fun theSameOutlineAMarkOrANudgedPointLeavesTheReadingsWhereTheyWereTaken() {
        assertEquals(emptySet(), PhotoOutline.movedSides(Taps.sharpBox, Taps.sharpBox))
        assertEquals(emptySet(), PhotoOutline.movedSides(Taps.sharpBox, Taps.sharpBox.copy(marks = listOf(OutlineMark(MarkKind.OPENING_BACK, p(400.0, 500.0), p(600.0, 700.0))))))
        assertEquals(emptySet(), PhotoOutline.movedSides(Taps.sharpBox, Taps.sharpBox.moved(0, 6.0, -4.0)))
        assertEquals(emptySet(), PhotoOutline.movedSides(Taps.ell, Taps.ell.moved(3, 5.0, 5.0)))
        // naming the suggested edges changes nothing
        assertEquals(emptySet(), PhotoOutline.movedSides(Taps.ell, Taps.ell.copy(scaleEdge = 0, checkEdge = 5)))
    }

    @Test fun aNearSquareBoxWhoseOtherPairBecomesTheLongerOneMovesBothSides() {
        val wide = TappedOutline(Taps.W, Taps.H, listOf(p(500.0, 300.0), p(1500.0, 300.0), p(1500.0, 1280.0), p(500.0, 1280.0)))
        val tall = TappedOutline(Taps.W, Taps.H, listOf(p(500.0, 300.0), p(1480.0, 300.0), p(1480.0, 1300.0), p(500.0, 1300.0)))
        val a = assertIs<OutlineShape.Box>(PhotoOutline.shape(wide)); val b = assertIs<OutlineShape.Box>(PhotoOutline.shape(tall))
        assertEquals(a.firstEdge, b.secondEdge, "the fixture swaps the pairs")
        assertEquals(both, PhotoOutline.movedSides(wide, tall))
    }

    @Test fun anotherChosenEdgeMovesOnlyThatSideAndAnyOtherChangeMovesBoth() {
        assertEquals(setOf(NeedKind.FIRST_SIDE), PhotoOutline.movedSides(Taps.ell, Taps.ell.copy(scaleEdge = 1, checkEdge = 5)))
        assertEquals(setOf(NeedKind.SECOND_SIDE), PhotoOutline.movedSides(Taps.ell, Taps.ell.copy(scaleEdge = 0, checkEdge = 1)))
        assertEquals(both, PhotoOutline.movedSides(Taps.ell.copy(scaleEdge = 5, checkEdge = 2), Taps.ell))
        // a point more or less renumbers the edges; a box that is no longer one has other sides; another picture is another outline
        assertEquals(both, PhotoOutline.movedSides(Taps.sharpBox, Taps.sharpBox.copy(taps = Taps.sharpBox.taps + p(100.0, 750.0))))
        assertEquals(both, PhotoOutline.movedSides(Taps.sharpBox, Taps.sharpBox.moved(2, -500.0, 0.0)))
        assertEquals(both, PhotoOutline.movedSides(Taps.sharpBox, Taps.sharpBox.copy(imageWidth = 2400)))
        assertEquals(both, PhotoOutline.movedSides(TappedOutline(0, 0, emptyList()), Taps.sharpBox))
    }
}

/** Taps -> session -> ledger -> export, end to end on the JVM. */
class TappedOutlineSessionTest {
    private suspend fun Rig.project(o: TappedOutline): String {
        val id = (ok(UserEvent.CreateProject(NewProjectRequest("Photographed part", "block"))) as CommandResult.Done).message!!
        ok(UserEvent.SaveTappedOutline(o))
        return id
    }

    /** Types a reading on one of the three items and confirms it, as the flow does. */
    private suspend fun Rig.type(kind: NeedKind, text: String) {
        val v = assertNotNull(state.outline)
        val item = assertNotNull(when (kind) { NeedKind.FIRST_SIDE -> v.firstItem; NeedKind.SECOND_SIDE -> v.secondItem; else -> v.heightItem })
        ok(UserEvent.EnterManualReading(text, item))
        pending.singleOrNull { it.planItemId == item }?.let { ok(UserEvent.ConfirmCapture(it.id)) }
    }

    private fun Rig.exportFile(id: String, suffix: String): ByteArray {
        val last = assertNotNull(state.export.last)
        return reopen(id).readBlob("${last.directory}/${last.files.single { it.path.endsWith(suffix) }.path}")
    }

    @Test fun theTapsAreStoredAsEstimatedFeaturesOutsideTheTemplateAndSurviveReopen() = runTest {
        val rig = Rig(this)
        val o = Taps.roundedBox.copy(marks = listOf(OutlineMark(MarkKind.STANDS_OUT, OutlinePoint(1650.0, 700.0), OutlinePoint(1750.0, 800.0), 4.5), OutlineMark(MarkKind.OPENING_BACK, OutlinePoint(400.0, 500.0), OutlinePoint(600.0, 700.0))))
        val id = rig.project(o)
        assertEquals(o, rig.state.outline?.outline)
        rig.ok(UserEvent.CloseProject)
        assertNull(rig.state.outline)
        val store = rig.reopen(id)
        assertEquals(emptyList(), store.verify().map { it.message })
        val features = store.fold().state.features
        val f = features.single { it.id.v == "tap-outline" }
        assertEquals(ValueClass.ESTIMATED, f.valueClass); assertEquals(FeatureDecision.PROPOSED, f.decision); assertEquals(FeatureOrigin.USER_DRAWN, f.origin)
        assertNull(f.geometry, "taps are picture pixels: they are not written into a millimetre field")
        assertTrue(f.templateRole!!.startsWith("tap-outline:v1;picture=2000x1500;scale=-;check=-;taps=350.0,400.0 1650.0,400.0 "), f.templateRole)
        assertTrue(f.basis.contains("not measured") && f.basis.contains("the photo is not stored"), f.basis)
        assertEquals("tap-mark:v1;kind=STANDS_OUT;protrusion-mm=4.5;box=1650.0,700.0 1750.0,800.0", features.single { it.id.v == "tap-mark-1" }.templateRole)
        // the template instance is untouched: tapping cannot change what "determined" means (ADR-0018 decision 10)
        assertTrue(store.fold().state.templateInstances.single().features.none { it.v.startsWith("tap-") })
        assertTrue(store.blobs("photo").isEmpty(), "no photo is stored (default until OQ-44 is decided)")
        rig.ok(UserEvent.OpenProject(id))
        assertEquals(o, rig.state.outline?.outline)
    }

    @Test fun theOwnersRunAPlugMarkOutsideTheOutlineWith22Point27MillimetresRoundTripsAndMakesTheCaseAfterTheUnitCheck() = runTest {
        // The run of 2026-12-19: box 155.47 x 75.5 x 8.3 mm, the plug marked over the visible plug past the end, 22.27 mm typed.
        val rig = Rig(this)
        val taps = listOf(OutlinePoint(200.0, 300.0), OutlinePoint(1754.7, 300.0), OutlinePoint(1754.7, 1055.0), OutlinePoint(200.0, 1055.0))
        val mark = OutlineMark(MarkKind.STANDS_OUT, OutlinePoint(1760.0, 600.0), OutlinePoint(1980.0, 720.0), 22.27)
        val o = TappedOutline(Taps.W, Taps.H, taps, listOf(mark))
        val id = rig.project(o)
        rig.type(NeedKind.FIRST_SIDE, "155.47"); rig.type(NeedKind.SECOND_SIDE, "75.5"); rig.type(NeedKind.HEIGHT, "8.3")
        // typed, the unit not confirmed yet: the line is open and "Make the case" refuses with the reason; no plain case is made
        assertEquals(NeedState.NOT_CONFIRMED, rig.state.outline!!.evaluation.needs.single { it.kind == NeedKind.STANDS_OUT }.state)
        val refused = rig.send(UserEvent.Export()) as CommandResult.Rejected
        assertTrue(refused.reasons.single().contains(io.github.bearyjd.metrologie.export.CaseSketch.UNIT_CHECK_PHRASE), refused.reasons.toString())
        assertNull(rig.state.export.last)
        // "Yes, use it": the same mark, the same number, with the confirmation. No reading is touched.
        val checked = o.copy(marks = listOf(mark.copy(protrusionChecked = true)))
        rig.ok(UserEvent.SaveTappedOutline(checked))
        assertEquals(3, rig.state.captures.count { it.status == CaptureStatus.CONFIRMED })
        assertTrue(rig.state.outline!!.evaluation.ready, rig.state.outline!!.evaluation.problems.toString())
        // the round trip: the mark outside the outline and the confirmation survive closing and opening
        rig.ok(UserEvent.CloseProject)
        val store = rig.reopen(id)
        assertEquals(emptyList(), store.verify().map { it.message })
        val f = store.fold().state.features.filter { it.id.v == "tap-mark-1" }.maxBy { it.revision }
        assertEquals("tap-mark:v1;kind=STANDS_OUT;protrusion-mm=22.27;box=1760.0,600.0 1980.0,720.0;mm-checked=true", f.templateRole)
        // the plug size is a typed estimate, not a reading: ESTIMATED, the basis says typed and PLACEHOLDER; the ledger holds three readings, not four
        assertEquals(ValueClass.ESTIMATED, f.valueClass)
        assertTrue(f.basis.contains("typed by the user") && f.basis.contains("not captured as a reading") && f.basis.contains("PLACEHOLDER"), f.basis)
        rig.ok(UserEvent.OpenProject(id))
        assertEquals(checked, rig.state.outline?.outline)
        assertEquals(3, rig.state.captures.count { it.status == CaptureStatus.CONFIRMED }, "three caliper readings; the plug number is not one of them")
        rig.ok(UserEvent.Export())
        val last = assertNotNull(rig.state.export.last)
        assertTrue(last.placeholderLabelled)
        val scad = rig.exportFile(id, "_phone_case.scad").decodeToString()
        assertTrue(scad.contains("protrusion typed: 22.27 mm (ESTIMATED)") && scad.contains("TYPED from a caliper reading (not a captured reading)") && scad.contains("Nothing has been printed"), scad.take(1500))
        val stl = rig.exportFile(id, "_phone_case.stl")
        assertTrue(stl.copyOfRange(0, 80).decodeToString().contains("BUMP-OUT ESTIMATED, margin ASSUMED"))
        // the case is longer than the plain one by the typed number plus the ASSUMED clearance, at one end
        val mesh = assertNotNull(io.github.bearyjd.metrologie.export.Stl.parseBinary(stl))
        val lengthX = mesh.bounds().max.x - mesh.bounds().min.x
        val plainLength = 155.47 + 2 * (io.github.bearyjd.metrologie.export.CaseDesign.FIT + io.github.bearyjd.metrologie.export.CaseDesign.WALL)
        assertEquals(plainLength + 22.27 + io.github.bearyjd.metrologie.export.CaseDesign.BUMP_CLEARANCE, lengthX, 0.1)
    }

    @Test fun aMarkStoredWithoutTheConfirmationReadsBackWithoutItAndTheTextOfOlderRecordsIsUnchanged() = runTest {
        val rig = Rig(this)
        val o = Taps.sharpBox.copy(marks = listOf(OutlineMark(MarkKind.STANDS_OUT, OutlinePoint(1650.0, 700.0), OutlinePoint(1750.0, 800.0), 22.27)))
        val id = rig.project(o)
        rig.ok(UserEvent.CloseProject)
        assertEquals("tap-mark:v1;kind=STANDS_OUT;protrusion-mm=22.27;box=1650.0,700.0 1750.0,800.0", rig.reopen(id).fold().state.features.single { it.id.v == "tap-mark-1" }.templateRole)
        rig.ok(UserEvent.OpenProject(id))
        assertFalse(rig.state.outline!!.outline.marks.single().protrusionChecked)
    }

    @Test fun aProjectWithATappedOutlineNeedsAReaderOfFormat12AndAnOlderReaderRefusesIt() = runTest {
        val rig = Rig(this)
        val id = (rig.ok(UserEvent.CreateProject(NewProjectRequest("Photographed part", "block"))) as CommandResult.Done).message!!
        assertEquals("1.0", rig.reopen(id).manifestSnapshot.minReaderVersion, "no outline: any 1.x reader may open it")
        rig.ok(UserEvent.SaveTappedOutline(Taps.sharpBox))
        rig.ok(UserEvent.CloseProject)
        val m = rig.reopen(id).manifestSnapshot
        assertEquals("1.2", m.minReaderVersion); assertEquals("1.4", ModelJson.FORMAT_VERSION)
        // What an older reader does with that manifest is pinned in the project module (StoreTest.aReaderOlderThanTheTappedOutlineFormatRefusesTheProject).
        rig.ok(UserEvent.OpenProject(id)) // this reader opens it
        assertEquals(Taps.sharpBox, rig.state.outline?.outline)
    }

    @Test fun removingAMarkKeepsARejectedRevisionAndAnOutlineThatIsNoneIsRefused() = runTest {
        val rig = Rig(this)
        val mark = OutlineMark(MarkKind.OPENING_BACK, OutlinePoint(400.0, 500.0), OutlinePoint(600.0, 700.0))
        val id = rig.project(Taps.sharpBox.copy(marks = listOf(mark)))
        rig.ok(UserEvent.SaveTappedOutline(Taps.sharpBox))
        assertEquals(emptyList(), rig.state.outline!!.outline.marks)
        assertEquals("no change", (rig.ok(UserEvent.SaveTappedOutline(Taps.sharpBox)) as CommandResult.Done).message)
        val bad = rig.send(UserEvent.SaveTappedOutline(Taps.sharpBox.copy(taps = Taps.sharpBox.taps.take(2))))
        assertEquals(listOf("Tap at least three different points to make an outline."), (bad as CommandResult.Rejected).reasons)
        assertEquals(Taps.sharpBox, rig.state.outline!!.outline, "a refused save changes nothing")
        rig.ok(UserEvent.CloseProject)
        val revs = rig.reopen(id).fold().state.features.filter { it.id.v == "tap-mark-1" }.sortedBy { it.revision }
        assertEquals(listOf(FeatureDecision.PROPOSED, FeatureDecision.REJECTED), revs.map { it.decision })
        // a plate project is not a photographed part
        val plate = Rig(this)
        plate.createPlate()
        assertTrue(plate.send(UserEvent.SaveTappedOutline(Taps.sharpBox)) is CommandResult.Rejected)
    }

    @Test fun exportRefusesWithAPlainMessageWhileAReadingIsMissingOrNotConfirmedAndNeverMakesAPlainCase() = runTest {
        val rig = Rig(this)
        rig.project(Taps.roundedBox)
        val none = rig.send(UserEvent.Export()) as CommandResult.Rejected
        assertEquals(3, none.reasons.size, none.reasons.toString())
        assertTrue(none.reasons.all { it.startsWith("A reading is missing: measure") }, none.reasons.toString())
        assertFalse(rig.state.export.readiness.canExport)
        assertTrue(rig.state.export.readiness.blockers.containsAll(none.reasons))
        rig.type(NeedKind.FIRST_SIDE, "150"); rig.type(NeedKind.SECOND_SIDE, "70")
        val item = rig.state.outline!!.heightItem!!
        rig.ok(UserEvent.EnterManualReading("9", item))
        // typed but not confirmed: a first reading of a dimension waits for a tap, and the export waits with it
        assertEquals(NeedState.NOT_CONFIRMED, rig.state.outline!!.evaluation.needs.single { it.kind == NeedKind.HEIGHT }.state)
        val pendingRefusal = rig.send(UserEvent.Export()) as CommandResult.Rejected
        assertTrue(pendingRefusal.reasons.single().contains("the height of the object is not confirmed yet"), pendingRefusal.reasons.toString())
        assertNull(rig.state.export.last, "nothing was written")
        rig.ok(UserEvent.ConfirmCapture(rig.pending.single { it.planItemId == item }.id))
        assertTrue(rig.state.outline!!.evaluation.ready)
        assertTrue(rig.state.export.readiness.canExport, rig.state.export.readiness.blockers.toString())
    }

    @Test fun aBoxOutlineMakesTheCaseWithTheTappedRadiusFromRealReadingsAndIsLabelledPlaceholder() = runTest {
        val rig = Rig(this)
        val id = rig.project(Taps.roundedBox.copy(marks = listOf(OutlineMark(MarkKind.OPENING_BACK, OutlinePoint(400.0, 500.0), OutlinePoint(600.0, 700.0)))))
        rig.type(NeedKind.FIRST_SIDE, "150"); rig.type(NeedKind.SECOND_SIDE, "70"); rig.type(NeedKind.HEIGHT, "9")
        // the three sizes are ordinary readings with provenance, not numbers kept by the flow
        val readings = rig.state.captures.filter { it.status == CaptureStatus.CONFIRMED }
        assertEquals(listOf(150.0, 70.0, 9.0), readings.map { it.valueMm })
        assertTrue(readings.all { it.method == io.github.bearyjd.metrologie.core.model.CaptureMethod.MANUAL_ENTRY && it.confirmation == Confirmation.CONFIRMED_BY_USER })
        val t0 = TimeSource.Monotonic.markNow()
        rig.ok(UserEvent.Export())
        println("F4-TIMING box outline 150 x 70 x 9 mm, rounded corners, one opening: export ${t0.elapsedNow().inWholeMilliseconds} ms on the JVM")
        val last = assertNotNull(rig.state.export.last)
        assertTrue(last.placeholderLabelled)
        assertTrue(last.statement.contains("tapped on a photo") && last.statement.contains("PLACEHOLDER") && last.statement.contains("no fit or accuracy claim"), last.statement)
        val scad = rig.exportFile(id, "_phone_case.scad").decodeToString()
        val radius = Regex("""corner = ([0-9.]+);""").find(scad)!!.groupValues[1].toDouble()
        assertTrue(abs(radius - 10.0) < 0.05, "corner = $radius")
        assertTrue(scad.contains("ESTIMATED") && scad.contains("CAMERA"), scad.take(800))
        assertTrue(rig.exportFile(id, "_phone_case.stl").size > 84)
        // what was derived is in the ledger as an estimate with PLACEHOLDER uncertainty, naming the readings used
        rig.ok(UserEvent.CloseProject)
        val store = rig.reopen(id)
        assertNoProblemsExceptHistoricSnapshots(rig.problems(id))
        val d = store.fold().state.features.single { it.id.v == "tap-outline-derived" }
        assertEquals(ValueClass.ESTIMATED, d.valueClass); assertEquals(UncertaintyBasis.PLACEHOLDER, d.geometryUncertainty?.basis)
        assertEquals(12, (d.geometry as FeatureGeometry.Outline2D).pointsMm.size)
        assertTrue(d.templateRole!!.startsWith("tap-outline-derived:v1;shape=BOX;corner-radius-mm=10.0") || d.templateRole!!.startsWith("tap-outline-derived:v1;shape=BOX;corner-radius-mm=9.99"), d.templateRole)
        assertTrue(d.templateRole!!.contains(";readings=${readings[0].measurementId.v},${readings[1].measurementId.v};adjustment=BOX_BOTH_READINGS;disagreement-percent="), d.templateRole)
        assertTrue(d.templateRole!!.endsWith(";stretch-percent=-;notice=false"), d.templateRole)
        assertFalse(scad.contains("NOTE:"), "taps and readings agree: no adjustment notice")
        // a second export of the same state writes no second derived record
        rig.ok(UserEvent.OpenProject(id)); rig.ok(UserEvent.Export()); rig.ok(UserEvent.CloseProject)
        assertEquals(1, rig.reopen(id).fold().state.features.count { it.id.v == "tap-outline-derived" })
    }

    @Test fun aBoxTappedWithSharpCornersExportsItsRadiusAsAssumedNeverAsEstimated() = runTest {
        val rig = Rig(this)
        val id = rig.project(Taps.sharpBox)
        rig.type(NeedKind.FIRST_SIDE, "150"); rig.type(NeedKind.SECOND_SIDE, "70"); rig.type(NeedKind.HEIGHT, "9")
        rig.ok(UserEvent.Export())
        val line = rig.exportFile(id, "_phone_case.scad").decodeToString().lines().single { it.startsWith("corner = ") }
        assertTrue("ASSUMED" in line && "ESTIMATED" !in line, line)
    }

    @Test fun aReadingStaysOnTheEdgeItWasTakenOnOrIsTakenAgainNeverMovedToAnotherEdge() = runTest {
        val rig = Rig(this)
        // the user chose the left edge (6) for the first reading and the inner edge (3) for the second, and measured them
        val chosen = Taps.ell.copy(scaleEdge = 5, checkEdge = 2)
        val id = rig.project(chosen)
        rig.type(NeedKind.FIRST_SIDE, "90"); rig.type(NeedKind.SECOND_SIDE, "70"); rig.type(NeedKind.HEIGHT, "12")
        assertTrue(rig.state.outline!!.evaluation.ready, rig.state.outline!!.evaluation.problems.toString())
        fun states() = rig.state.outline!!.evaluation.needs.map { it.state }
        // The same points with the chosen edges dropped (what a moved point does on the tap screen): the suggestion is edges 1 and 6,
        // so the 90 mm reading taken on edge 6 would set the scale on edge 1. Refused, and nothing changes.
        val refused = rig.send(UserEvent.SaveTappedOutline(Taps.ell)) as CommandResult.Rejected
        assertEquals(2, refused.reasons.size, refused.reasons.toString())
        assertTrue(refused.reasons[0].contains("Take the reading for side A again") && refused.reasons[1].contains("Take the reading for side B again"), refused.reasons.toString())
        assertEquals(chosen, rig.state.outline!!.outline)
        assertEquals(listOf(NeedState.DONE, NeedState.DONE, NeedState.DONE), states())
        // a mark, or a point nudged with the edges kept, moves no reading
        val marked = chosen.copy(marks = listOf(OutlineMark(MarkKind.OPENING_BACK, OutlinePoint(400.0, 400.0), OutlinePoint(600.0, 600.0))))
        rig.ok(UserEvent.SaveTappedOutline(marked))
        rig.ok(UserEvent.SaveTappedOutline(chosen.copy(taps = chosen.taps.mapIndexed { i, t -> if (i == 3) OutlinePoint(t.x + 4, t.y + 4) else t })))
        assertEquals(listOf(NeedState.DONE, NeedState.DONE, NeedState.DONE), states())
        // only the side that moves is refused
        val one = rig.send(UserEvent.SaveTappedOutline(chosen.copy(checkEdge = 0))) as CommandResult.Rejected
        assertTrue(one.reasons.single().contains("side B"), one.reasons.toString())
        // The user says "take them again": the two side readings are set aside in the same command, the height stays.
        val before = rig.state.captures.filter { it.status == CaptureStatus.CONFIRMED }.map { it.measurementId.v }
        rig.ok(UserEvent.SaveTappedOutline(Taps.ell, retakeMovedReadings = true))
        assertEquals(Taps.ell.copy(scaleEdge = 0, checkEdge = 5), rig.state.outline!!.outline, "saved with the suggested edges written out")
        assertEquals(listOf(NeedState.MISSING, NeedState.MISSING, NeedState.DONE), states())
        assertNull(rig.state.undo, "an undo could put a reading back on an edge it was not taken on")
        assertTrue(rig.send(UserEvent.Export()) is CommandResult.Rejected)
        // nothing was deleted: the two readings are in the ledger, rejected, with the reason
        rig.ok(UserEvent.CloseProject)
        val ms = rig.reopen(id).fold().state.measurements
        val rejected = ms.filter { it.confirmation == Confirmation.REJECTED }
        assertEquals(listOf(90.0, 70.0), rejected.map { it.value.magnitude.asDouble })
        assertTrue(ms.any { it.id.v == before[0] } && ms.any { it.id.v == before[1] })
        // taken again on the edges now shown, the case can be made and the file names the edges the readings are on
        rig.ok(UserEvent.OpenProject(id))
        rig.type(NeedKind.FIRST_SIDE, "120"); rig.type(NeedKind.SECOND_SIDE, "90")
        assertTrue(rig.state.outline!!.evaluation.ready, rig.state.outline!!.evaluation.problems.toString())
        rig.ok(UserEvent.Export())
        val csv = rig.exportFile(id, "readings.csv").decodeToString()
        assertTrue(csv.contains("outline edge 1 (sets the scale of the tapped outline)") && csv.contains("outline edge 6 (second reading: the tapped outline is adjusted to it, or it only checks the scale)"), csv)
        assertFalse(csv.lines().any { it.contains("outline edge") && (it.contains(before[0]) || it.contains(before[1])) }, csv)
    }

    /**
     * Review of PR #134. Step F4 stored "the suggested edge" as `check=-`; F5 changed which edge is suggested. A wall of 50 mm
     * square to the 120 mm base (edge 2) and a slant of 56 mm at 65 degrees (edge 4): F4 suggested the slant (56 x sin 65 = 50.75
     * is more than 50), F5 suggests the wall.
     */
    private val slanted = TappedOutline(Taps.W, Taps.H, listOf(OutlinePoint(300.0, 300.0), OutlinePoint(1500.0, 300.0), OutlinePoint(1500.0, 800.0), OutlinePoint(536.7, 807.5)))

    @Test fun aSavedOutlineNamesTheEdgesItsReadingsAreTakenOnAndNeverStoresTheSuggestedEdge() = runTest {
        val rig = Rig(this)
        assertEquals(0 to 1, assertIs<OutlineShape.Polygon>(PhotoOutline.shape(slanted)).let { it.firstEdge to it.secondEdge }, "today's suggestion: the wall")
        val id = rig.project(slanted)
        assertEquals(slanted.copy(scaleEdge = 0, checkEdge = 1), rig.state.outline!!.outline)
        // the same outline sent again with the edges left open is the same outline
        assertEquals("no change", (rig.ok(UserEvent.SaveTappedOutline(slanted)) as CommandResult.Done).message)
        rig.ok(UserEvent.CloseProject)
        val role = rig.reopen(id).fold().state.features.single { it.id.v == "tap-outline" }.templateRole!!
        assertTrue(role.startsWith("tap-outline:v1;picture=2000x1500;scale=0;check=1;taps="), role)
    }

    @Test fun aProjectSavedByF4KeepsItsSecondReadingOnTheEdgeF4SuggestedNotOnTodaysSuggestion() = runTest {
        val rig = Rig(this)
        val id = rig.project(slanted)
        rig.type(NeedKind.FIRST_SIDE, "120"); rig.type(NeedKind.SECOND_SIDE, "56"); rig.type(NeedKind.HEIGHT, "12")
        // 56 mm read against the 50 mm wall is 10.7 percent: on the wall it would be taken as a stretch of the whole outline
        assertTrue(rig.state.outline!!.evaluation.derived!!.adjustment!!.noticeNeeded)
        rig.ok(UserEvent.CloseProject)
        // Put the record F4 wrote on top: the same taps with no edge named. The reading of 56 mm was taken on the slant F4 showed.
        val f = rig.reopen(id).fold().state.features.single { it.id.v == "tap-outline" }
        val f4 = f.copy(revision = f.revision + 1, templateRole = f.templateRole!!.replace("scale=0;check=1;", "scale=-;check=-;"))
        assertTrue("scale=-;check=-;" in f4.templateRole!!)
        val store = ProjectStore.open(rig.fs, rig.root / id, StoreConfig(testTool, { rig.clock.now() }))
        store.put(Ledgers.FEATURES, Feature.serializer(), f4.id.v, f4, revision = f4.revision); store.close()
        rig.ok(UserEvent.OpenProject(id))
        val v = rig.state.outline!!
        assertEquals(slanted.copy(scaleEdge = 0, checkEdge = 3), v.outline, "edge B is the slant, as F4 showed it")
        assertEquals(3, v.evaluation.needs.single { it.kind == NeedKind.SECOND_SIDE }.edge)
        assertTrue(v.evaluation.ready, v.evaluation.problems.toString())
        val adj = v.evaluation.derived!!.adjustment!!
        assertEquals(OutlineAdjustmentKind.UNIFORM_CHECKED, adj.kind, "a slant only checks: nothing is stretched")
        assertEquals(0.0, adj.stretchPercent); assertFalse(adj.noticeNeeded); assertTrue(adj.disagreementPercent < 0.1, adj.toString())
        assertTrue("edge 4" in v.evaluation.derived!!.basis, v.evaluation.derived!!.basis)
        // Going over to the wall is a change of edge B: refused while the reading is there, as for any other change of edge.
        val refused = rig.send(UserEvent.SaveTappedOutline(slanted)) as CommandResult.Rejected
        assertTrue(refused.reasons.single().contains("Take the reading for side B again"), refused.reasons.toString())
        // Saved again unchanged (a mark is added), the record names the slant from then on.
        rig.ok(UserEvent.SaveTappedOutline(v.outline.copy(marks = listOf(OutlineMark(MarkKind.OPENING_BACK, OutlinePoint(700.0, 400.0), OutlinePoint(900.0, 600.0))))))
        rig.ok(UserEvent.CloseProject)
        val role = rig.reopen(id).fold().state.features.filter { it.id.v == "tap-outline" }.maxBy { it.revision }.templateRole!!
        assertTrue(role.contains(";scale=0;check=3;"), role)
    }

    @Test fun aNearSquareBoxWhoseSidesSwapInThePictureDoesNotSwapItsReadings() = runTest {
        val rig = Rig(this)
        fun box(w: Double, h: Double) = TappedOutline(Taps.W, Taps.H, listOf(OutlinePoint(500.0, 300.0), OutlinePoint(500.0 + w, 300.0), OutlinePoint(500.0 + w, 300.0 + h), OutlinePoint(500.0, 300.0 + h)))
        rig.project(box(1000.0, 980.0))
        rig.type(NeedKind.FIRST_SIDE, "100"); rig.type(NeedKind.SECOND_SIDE, "98")
        // re-tapped so that the other pair is the longer one in the picture: side A would become the side the 98 was taken on
        val swapped = box(980.0, 1000.0)
        assertEquals(2, (rig.send(UserEvent.SaveTappedOutline(swapped)) as CommandResult.Rejected).reasons.size)
        assertEquals(listOf(100.0, 98.0), rig.state.outline!!.evaluation.needs.take(2).map { it.valueMm })
        // a reading that only waits to be confirmed is bound to its edge all the same
        rig.ok(UserEvent.SaveTappedOutline(swapped, retakeMovedReadings = true))
        val item = rig.state.outline!!.firstItem!!
        rig.ok(UserEvent.EnterManualReading("100", item))
        if (rig.state.outline!!.evaluation.needs[0].state == NeedState.NOT_CONFIRMED) assertTrue(rig.send(UserEvent.SaveTappedOutline(box(1000.0, 980.0))) is CommandResult.Rejected)
        // with no reading on a side the outline is free to change
        rig.ok(UserEvent.SaveTappedOutline(box(1000.0, 980.0), retakeMovedReadings = true))
        rig.ok(UserEvent.SaveTappedOutline(swapped))
        assertEquals(swapped, rig.state.outline!!.outline)
    }

    @Test fun aTiltedBoxOrAWrongReadingRefusesTheExportWithTheReason() = runTest {
        val rig = Rig(this)
        rig.project(Taps.sharpBox)
        rig.type(NeedKind.FIRST_SIDE, "150"); rig.type(NeedKind.SECOND_SIDE, "95"); rig.type(NeedKind.HEIGHT, "9")
        val r = rig.send(UserEvent.Export()) as CommandResult.Rejected
        assertTrue(r.reasons.single().contains("disagree by"), r.reasons.toString())
        assertNull(rig.state.export.last)
        assertEquals(r.reasons, rig.state.export.refusal)
    }

    @Test fun aNearMissMarkOnAnAdjustedOutlineIsExportedWithBothNoticesAndNothingNewIsStored() = runTest {
        // Step F7, the shape of the owner's run: the outline is adjusted by about 7 percent (F5) and the mark over the plug is a few
        // millimetres off the edge. The case is made; the script and the header carry both notices; the ledger format is unchanged.
        val rig = Rig(this)
        val id = rig.project(Taps.ell.copy(marks = listOf(OutlineMark(MarkKind.STANDS_OUT, OutlinePoint(800.0, 80.0), OutlinePoint(1000.0, 240.0), 4.0))))
        rig.type(NeedKind.FIRST_SIDE, "120"); rig.type(NeedKind.SECOND_SIDE, "96.4"); rig.type(NeedKind.HEIGHT, "12")
        val ev = rig.state.outline!!.evaluation
        assertTrue(ev.ready, ev.problems.toString())
        val notice = ev.notices.single()
        assertTrue(Regex("""^Bump-out 1: the plug box was \d+(\.\d)? mm from the nearest edge \(it lay outside the edge\)""").containsMatchIn(notice), notice)
        rig.ok(UserEvent.Export())
        val scad = rig.exportFile(id, "_outline_case.scad").decodeToString()
        val notes = scad.lines().filter { it.startsWith("// NOTE: ") }
        assertEquals(2, notes.size, notes.toString())
        assertTrue(notes[0].contains("ADJUSTED TO THE CALIPER READINGS") && notes[1].startsWith("// NOTE: bump-out 1: the plug box was ") && notes[1].contains("Check that the case bulge is where the plug is"), notes.toString())
        val header = rig.exportFile(id, "export.json").decodeToString()
        assertTrue(header.contains("\"caseNotes\"") && header.contains("the plug box was ") && header.contains("ADJUSTED TO THE CALIPER READINGS"), header)
        assertTrue(assertNotNull(rig.state.export.last).statement.contains("the plug box was "), rig.state.export.last!!.statement)
        assertTrue(rig.exportFile(id, "_outline_case.stl").size > 84)
        // nothing about the notice is stored: the derived record has the fields it had, and the project verifies
        rig.ok(UserEvent.CloseProject)
        val d = rig.reopen(id).fold().state.features.single { it.id.v == "tap-outline-derived" }
        assertFalse(d.templateRole!!.contains("plug box") || d.templateRole!!.contains("near"), d.templateRole)
        assertNoProblemsExceptHistoricSnapshots(rig.problems(id))
    }

    @Test fun readingsThatDisagreeBy6Point6PercentAdjustTheOutlineAndTheExportAndTheLedgerSaySo() = runTest {
        val rig = Rig(this)
        val o = Taps.ell.copy(marks = listOf(OutlineMark(MarkKind.OPENING_BACK, OutlinePoint(400.0, 400.0), OutlinePoint(600.0, 600.0))))
        val id = rig.project(o)
        rig.type(NeedKind.FIRST_SIDE, "120"); rig.type(NeedKind.SECOND_SIDE, "96.4"); rig.type(NeedKind.HEIGHT, "12")
        val ev = rig.state.outline!!.evaluation
        assertTrue(ev.ready, ev.problems.toString())
        val live = assertNotNull(ev.derived?.adjustment)
        assertTrue(live.noticeNeeded && live.kind == OutlineAdjustmentKind.PER_AXIS)
        rig.ok(UserEvent.Export())
        // the export text carries the notice with the numbers, in the script and in the header
        val scad = rig.exportFile(id, "_outline_case.scad").decodeToString()
        val noteLine = scad.lines().single { it.startsWith("// NOTE: ") }
        assertTrue(noteLine.contains("ADJUSTED TO THE CALIPER READINGS") && noteLine.contains("disagreed by 6.6 %") && noteLine.contains("stretched by 7.1 % across edge A") && noteLine.contains("not a measurement"), noteLine)
        assertTrue(scad.contains("// Basis: ESTIMATED from 6 taps on a photo, not measured; ADJUSTED to the two confirmed readings"), scad.take(1500))
        val header = rig.exportFile(id, "export.json").decodeToString()
        assertTrue(header.contains("\"caseNotes\"") && header.contains("ADJUSTED TO THE CALIPER READINGS") && header.contains("stretched by 7.1 % across edge A"), header)
        assertTrue(header.contains("\"valueClass\": \"ESTIMATED\"") && header.contains("\"uncertainty\": \"PLACEHOLDER\"") && header.contains("\"placeholderUncertainty\": true"), header.take(600))
        assertTrue(assertNotNull(rig.state.export.last).placeholderLabelled)
        // persistence round trip: the adjustment record is in the ledger with the derived outline, and reads back as it was written
        rig.ok(UserEvent.CloseProject)
        val store = rig.reopen(id)
        assertNoProblemsExceptHistoricSnapshots(rig.problems(id))
        val features = store.fold().state.features
        assertEquals(live, TapOutlineFeatures.storedAdjustment(features))
        val d = features.single { it.id.v == "tap-outline-derived" }
        assertEquals(ValueClass.ESTIMATED, d.valueClass); assertEquals(UncertaintyBasis.PLACEHOLDER, d.geometryUncertainty?.basis); assertEquals(FeatureDecision.PROPOSED, d.decision)
        assertTrue(d.templateRole!!.contains(";adjustment=PER_AXIS;disagreement-percent=6.639") && d.templateRole!!.endsWith(";notice=true"), d.templateRole)
        assertTrue(d.basis.contains("ADJUSTED to the two confirmed readings") && d.basis.contains("not a measurement"), d.basis)
        val pts = (d.geometry as FeatureGeometry.Outline2D).pointsMm
        assertEquals(96.4, pts.maxOf { it.y } - pts.minOf { it.y }, 1e-9)
        // the raw taps are stored as they were tapped, in picture pixels
        assertEquals(o.copy(scaleEdge = 0, checkEdge = 5), TapOutlineFeatures.current(features), "the taps as saved, with the edges of the two readings named")
        assertTrue(features.single { it.id.v == "tap-outline" }.templateRole!!.endsWith(";taps=300.0,300.0 1500.0,300.0 1500.0,700.0 800.0,700.0 800.0,1200.0 300.0,1200.0"))
        // reopened, the adjustment is recomputed from the taps and the readings and is the same record
        rig.ok(UserEvent.OpenProject(id))
        assertEquals(live, rig.state.outline!!.evaluation.derived?.adjustment)
        // a record written before F5 (no adjustment fields) or one that cannot be read gives no record, never a guessed one
        assertNull(TapOutlineFeatures.storedAdjustment(listOf(d.copy(templateRole = "tap-outline-derived:v1;shape=POLYGON;corner-radius-mm=-;readings=m-1,m-2"))))
        assertNull(TapOutlineFeatures.storedAdjustment(listOf(d.copy(templateRole = d.templateRole!!.replace("disagreement-percent=6", "disagreement-percent=NaN")))))
        assertNull(TapOutlineFeatures.storedAdjustment(emptyList()))
    }

    @Test fun aBoxFittedToReadingsThatDisagreeSaysSoInTheCaseScript() = runTest {
        val rig = Rig(this)
        val id = rig.project(Taps.sharpBox)
        rig.type(NeedKind.FIRST_SIDE, "150"); rig.type(NeedKind.SECOND_SIDE, "75"); rig.type(NeedKind.HEIGHT, "9")
        rig.ok(UserEvent.Export())
        val scad = rig.exportFile(id, "_phone_case.scad").decodeToString()
        val noteLine = scad.lines().single { it.startsWith("// NOTE: ") }
        assertTrue(noteLine.contains("ADJUSTED TO THE CALIPER READINGS") && noteLine.contains("disagreed by 6.9 %") && noteLine.contains("side A and side B"), noteLine)
        assertTrue(rig.exportFile(id, "export.json").decodeToString().contains("\"caseNotes\""))
        rig.ok(UserEvent.CloseProject)
        val stored = assertNotNull(TapOutlineFeatures.storedAdjustment(rig.reopen(id).fold().state.features))
        assertEquals(OutlineAdjustmentKind.BOX_BOTH_READINGS, stored.kind); assertTrue(stored.noticeNeeded); assertNull(stored.stretchPercent)
    }

    @Test fun anLShapedOutlineMakesOnlyTheOutlineCaseAndNamesItsReadingsForWhatTheyAre() = runTest {
        val rig = Rig(this)
        val id = rig.project(Taps.ell)
        rig.type(NeedKind.FIRST_SIDE, "120"); rig.type(NeedKind.SECOND_SIDE, "90"); rig.type(NeedKind.HEIGHT, "12")
        assertTrue(rig.state.outline!!.evaluation.ready, rig.state.outline!!.evaluation.problems.toString())
        val t0 = TimeSource.Monotonic.markNow()
        rig.ok(UserEvent.Export())
        println("F4-TIMING L-shaped outline 120 x 90 x 12 mm, six points: export ${t0.elapsedNow().inWholeMilliseconds} ms on the JVM")
        val last = assertNotNull(rig.state.export.last)
        val names = last.files.map { it.path.substringAfterLast('/') }
        assertEquals(1, names.count { it.endsWith("_outline_case.stl") }); assertEquals(1, names.count { it.endsWith("_outline_case.scad") })
        // no file of a 120 x 90 x 12 block, which is not the object
        // the one 3MF is the case's own (step G1); the block's 3MF is not written
        assertEquals(listOf(true), names.filter { it.endsWith(".3mf") }.map { it.endsWith("_outline_case.3mf") }, names.toString())
        assertTrue(names.none { it.endsWith(".svg") || it.endsWith(".dxf") || it.endsWith("_phone_case.stl") || it.endsWith("_cadquery.py") }, names.toString())
        assertEquals(2, names.count { it.endsWith(".stl") || it.endsWith(".scad") }, names.toString())
        assertTrue(last.placeholderLabelled && last.statement.contains("only the case around the tapped outline"), last.statement)
        val csv = rig.exportFile(id, "readings.csv").decodeToString()
        assertTrue(csv.contains("outline edge 1 (sets the scale of the tapped outline)") && csv.contains("outline edge 6 (second reading: the tapped outline is adjusted to it, or it only checks the scale)") && csv.contains("height of the object"), csv)
        assertFalse(csv.contains("width"), csv)
        val header = rig.exportFile(id, "export.json").decodeToString()
        assertTrue(header.contains("\"caseOutline\"") && header.contains("\"placeholderUncertainty\": true"), header.take(400))
        // the header does not say a 120 x 90 x 12 block was determined: the block only carried the readings, and each one is named for what it is
        val modelEntry = header.substring(header.indexOf("\"model\": {"), header.indexOf("\"placeholderUncertainty\""))
        assertTrue(modelEntry.contains("\"describesObject\": false") && modelEntry.contains("The object is not a part of this template"), modelEntry)
        assertFalse(modelEntry.contains("determined, unverified"), modelEntry)
        fun meaningOf(param: String) = modelEntry.substring(modelEntry.indexOf("\"name\": \"$param\"")).substringAfter("\"meaning\": \"").substringBefore("\"")
        val meanings = listOf("L", "W", "H").map(::meaningOf)
        assertTrue(meanings[0].contains("one edge of the tapped outline") && meanings[0].contains("not a length or a width of the object"), meanings[0])
        assertEquals(meanings[0], meanings[1]); assertEquals("the height of the object, read with the caliper", meanings[2])
        val stl = rig.exportFile(id, "_outline_case.stl")
        assertTrue(stl.copyOfRange(0, 80).decodeToString().contains("OUTLINE ESTIMATED from taps"))
    }

    private fun Rig.derivedRevisions(id: String) = reopen(id).fold().state.features.filter { it.id.v == "tap-outline-derived" }.sortedBy { it.revision }

    @Test fun refusePlaceholderRefusesATappedBoxBeforeAnythingIsWrittenToTheLedger() = runTest {
        val rig = Rig(this)
        val id = rig.project(Taps.roundedBox)
        rig.type(NeedKind.FIRST_SIDE, "150"); rig.type(NeedKind.SECOND_SIDE, "70"); rig.type(NeedKind.HEIGHT, "9")
        assertTrue(rig.state.outline!!.evaluation.ready)
        val refused = rig.send(UserEvent.Export(ExportRequest(refusePlaceholder = true))) as CommandResult.Rejected
        // the tapped outline is itself a reason, whatever budgets the readings carry
        assertTrue(refused.reasons.any { "tapped on a photo" in it && "PLACEHOLDER" in it && "policy REFUSE" in it }, refused.reasons.toString())
        assertNull(rig.state.export.last, "nothing was written")
        rig.ok(UserEvent.CloseProject)
        assertEquals(emptyList(), rig.derivedRevisions(id), "a refused export leaves no derived record")
        // the same project exports once the policy allows it, and then has its one derived record
        rig.ok(UserEvent.OpenProject(id)); rig.ok(UserEvent.Export()); rig.ok(UserEvent.CloseProject)
        assertEquals(listOf(FeatureDecision.PROPOSED), rig.derivedRevisions(id).map { it.decision })
    }

    @Test fun aCancelledExportWithdrawsItsDerivedRecordAndTheNextExportWritesAFreshOne() = runTest {
        val reached = java.util.concurrent.CountDownLatch(1); val open = java.util.concurrent.CountDownLatch(1)
        val first = java.util.concurrent.atomic.AtomicBoolean(true)
        val rig = Rig(this, onExportProgress = { _ ->
            if (first.compareAndSet(true, false)) { reached.countDown(); check(open.await(60, java.util.concurrent.TimeUnit.SECONDS)) { "gate never released" } }
        })
        val id = rig.project(Taps.roundedBox)
        rig.type(NeedKind.FIRST_SIDE, "150"); rig.type(NeedKind.SECOND_SIDE, "70"); rig.type(NeedKind.HEIGHT, "9")
        val pending = async { rig.session.send(UserEvent.Export()) }
        rig.run()
        withContext(Dispatchers.Default) { check(reached.await(60, java.util.concurrent.TimeUnit.SECONDS)) { "export never started" } } // mid-generation: the derived record is in the ledger
        assertTrue(rig.session.send(UserEvent.CancelExport).ok)
        open.countDown()
        assertFalse(pending.await().ok)
        assertNull(rig.state.export.last, "nothing stored for a cancelled export")
        rig.ok(UserEvent.CloseProject)
        // the record of the export that was not made is kept, marked as withdrawn; it is not left reading as the snapshot of an export
        assertEquals(listOf(FeatureDecision.PROPOSED, FeatureDecision.REJECTED), rig.derivedRevisions(id).map { it.decision })
        assertNoProblemsExceptHistoricSnapshots(rig.problems(id))
        rig.ok(UserEvent.OpenProject(id)); rig.ok(UserEvent.Export()); rig.ok(UserEvent.CloseProject)
        val all = rig.derivedRevisions(id)
        assertEquals(listOf(FeatureDecision.PROPOSED, FeatureDecision.REJECTED, FeatureDecision.PROPOSED), all.map { it.decision })
        assertEquals(all[0].geometry, all[2].geometry)
    }
}
