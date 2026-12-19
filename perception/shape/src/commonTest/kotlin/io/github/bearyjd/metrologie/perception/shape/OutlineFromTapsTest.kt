package io.github.bearyjd.metrologie.perception.shape

import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.UncertaintyBasis
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.core.model.ValueSource
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Synthetic taps only: points computed from a known shape through a pinhole camera, with made-up tap noise. No real photo, no real
 * finger. These tests show the arithmetic is right; they say nothing about accuracy on a device (ADR-0018 decision 11).
 */
class OutlineFromTapsTest {
    private val w = 4000
    private val h = 4000

    /** A pinhole view of the table plane: [pxPerMm] at the centre, turned by [rotDeg] in the plane, tipped by [tiltDeg] about the picture's x axis. */
    private class View(val pxPerMm: Double, val rotDeg: Double = 0.0, val tiltDeg: Double = 0.0, val cx: Double = 2000.0, val cy: Double = 2000.0, val distanceMm: Double = 400.0) {
        fun tap(xMm: Double, yMm: Double): TapPoint {
            val r = rotDeg * PI / 180; val t = tiltDeg * PI / 180
            val xr = xMm * cos(r) - yMm * sin(r); val yr = xMm * sin(r) + yMm * cos(r)
            val k = distanceMm / (distanceMm + yr * sin(t))
            return TapPoint(cx + pxPerMm * xr * k, cy + pxPerMm * yr * cos(t) * k)
        }
    }

    private fun rectMm(len: Double, wid: Double) = listOf(-len / 2 to -wid / 2, len / 2 to -wid / 2, len / 2 to wid / 2, -len / 2 to wid / 2)

    /** A rounded rectangle tapped clockwise: at each corner the two ends of the straight sides and [between] taps on the rounding. */
    private fun roundedMm(len: Double, wid: Double, r: Double, between: Int): List<Pair<Double, Double>> {
        val centres = listOf(-len / 2 + r to -wid / 2 + r, len / 2 - r to -wid / 2 + r, len / 2 - r to wid / 2 - r, -len / 2 + r to wid / 2 - r)
        return centres.flatMapIndexed { i, (cx, cy) ->
            (0..between + 1).map { j -> val a = (180.0 + 90.0 * i + 90.0 * j / (between + 1)) * PI / 180; cx + r * cos(a) to cy + r * sin(a) }
        }
    }

    private fun List<Pair<Double, Double>>.through(v: View, noisePx: Double = 0.0, seed: Int = 7): List<TapPoint> {
        val rnd = Random(seed)
        return map { (x, y) -> v.tap(x, y).let { TapPoint(it.x + (rnd.nextDouble() * 2 - 1) * noisePx, it.y + (rnd.nextDouble() * 2 - 1) * noisePx) } }
    }

    private fun outline(taps: List<TapPoint>, iw: Int = w, ih: Int = h): TapOutline = assertIs<OutlineResult.Ok>(OutlineFromTaps.build(taps, iw, ih), "taps=$taps").outline
    private fun refusal(taps: List<TapPoint>, iw: Int = w, ih: Int = h): OutlineRefusal = assertIs<OutlineResult.Refused>(OutlineFromTaps.build(taps, iw, ih)).reason
    private fun reading(id: String, mm: Double, c: Confirmation = Confirmation.CONFIRMED_BY_USER, s: ValueSource = ValueSource.INSTRUMENT) = CaliperReading(id, mm, c, s)
    private fun box(o: TapOutline): BoxShape.Box = assertIs<BoxShape.Box>(BoxFit.classify(o))
    private fun d(a: PointMm, b: PointMm) = sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y))

    /** Readings in the order the box's sides ask for them: the first is along side 0. */
    private fun estimate(b: BoxShape.Box, len: CaliperReading?, wid: CaliperReading?, picture: GrayPicture? = null): TapScaleResult<BoxEstimate> =
        if (b.sidePx(0) >= b.sidePx(1)) BoxFromTaps.estimate(b, len, wid, picture) else BoxFromTaps.estimate(b, wid, len, picture)

    // ---- outline ----

    @Test fun fourTapsMakeAClockwiseOutlineFromAnyStartAndDirection() {
        val base = rectMm(150.0, 70.0).through(View(20.0, rotDeg = 25.0))
        for (taps in listOf(base, base.reversed(), base.drop(2) + base.take(2), (base.drop(1) + base.take(1)).reversed())) {
            val o = outline(taps)
            assertEquals(4, o.vertices.size)
            assertEquals(taps, o.taps, "the taps are kept exactly as tapped")
            assertEquals(taps[0], o.vertices[0], "the first tap stays first")
            assertTrue(signedArea2(o.vertices) > 0, "clockwise on screen")
            assertEquals(signedArea2(taps) < 0, o.reversed)
            assertEquals(o.vertices, o.tapIndexOfVertex.map { taps[it] })
            assertTrue(abs(o.areaPx - 150.0 * 70.0 * 400.0) < 1.0, "area ${o.areaPx}")
        }
    }

    @Test fun doubleTapsAndPointsOnAStraightEdgeAreLeftOutButKept() {
        val c = rectMm(150.0, 70.0).through(View(20.0))
        val midTop = TapPoint((c[0].x + c[1].x) / 2, c[0].y + 4.0) // 4 px off a 3000 px edge: well under the 3 degree bend
        val taps = listOf(c[0], midTop, c[1], TapPoint(c[1].x + 1.0, c[1].y + 1.0), c[2], c[3], TapPoint(c[0].x + 2.0, c[0].y))
        val o = outline(taps)
        assertEquals(listOf(c[0], c[1], c[2], c[3]), o.vertices)
        assertEquals(listOf(0, 2, 4, 5), o.tapIndexOfVertex)
        assertEquals(
            listOf(DroppedTap(1, DroppedTapReason.ON_A_STRAIGHT_LINE), DroppedTap(3, DroppedTapReason.SAME_SPOT_AS_NEIGHBOUR), DroppedTap(6, DroppedTapReason.SAME_SPOT_AS_NEIGHBOUR)),
            o.droppedTaps,
        )
        assertEquals(7, o.taps.size)
    }

    @Test fun badTapsAreRefusedWithAReasonAndAPlainMessage() {
        val c = rectMm(150.0, 70.0).through(View(20.0))
        assertEquals(OutlineRefusal.TOO_FEW_POINTS, refusal(emptyList()))
        assertEquals(OutlineRefusal.TOO_FEW_POINTS, refusal(c.take(2)))
        assertEquals(OutlineRefusal.TOO_FEW_POINTS, refusal(listOf(c[0], c[0], c[1], c[1])), "four taps on two spots are two points")
        assertEquals(OutlineRefusal.TOO_MANY_POINTS, refusal(List(65) { TapPoint(2000 + 1000 * cos(it * 2 * PI / 65), 1500 + 1000 * sin(it * 2 * PI / 65)) }))
        assertEquals(64, outline(List(64) { TapPoint(2000 + 1000 * cos(it * 2 * PI / 64), 1500 + 1000 * sin(it * 2 * PI / 64)) }).vertices.size)
        assertEquals(OutlineRefusal.POINT_OUTSIDE_PICTURE, refusal(listOf(c[0], c[1], TapPoint(4001.0, 100.0))))
        assertEquals(OutlineRefusal.POINT_OUTSIDE_PICTURE, refusal(listOf(c[0], c[1], TapPoint(Double.NaN, 100.0))))
        assertEquals(OutlineRefusal.BAD_PICTURE_SIZE, refusal(c, iw = 0))
        assertEquals(OutlineRefusal.SELF_CROSSING, refusal(listOf(c[0], c[2], c[1], c[3])), "bow-tie")
        assertEquals(OutlineRefusal.SELF_CROSSING, refusal(listOf(c[0], c[1], c[2], c[3], TapPoint(2000.0, 100.0), TapPoint(2100.0, 2900.0))), "a later edge cuts through the box")
        assertEquals(OutlineRefusal.REPEATED_POINT, refusal(listOf(c[0], c[1], c[2], c[1], c[3])))
        assertEquals(OutlineRefusal.ALL_ON_ONE_LINE, refusal(listOf(TapPoint(100.0, 100.0), TapPoint(1000.0, 1000.0), TapPoint(2000.0, 2000.0), TapPoint(2900.0, 2900.0))))
        assertEquals(OutlineRefusal.ALL_ON_ONE_LINE, refusal(listOf(TapPoint(100.0, 100.0), TapPoint(2000.0, 2000.0), TapPoint(1000.0, 1000.0))))
        assertEquals(OutlineRefusal.DOUBLES_BACK, refusal(listOf(c[0], c[1], c[2], c[3], TapPoint(2000.0, 1500.0), TapPoint(c[3].x + 1.0, c[3].y - 40.0))))
        assertEquals(OutlineRefusal.EDGE_TOO_SHORT, refusal(listOf(c[0], c[1], TapPoint(c[1].x + 8.0, c[1].y + 8.0), c[2], c[3])), "11 px apart: not one spot, not an edge")
        assertEquals(OutlineRefusal.AREA_TOO_SMALL, refusal(listOf(TapPoint(100.0, 100.0), TapPoint(180.0, 100.0), TapPoint(180.0, 180.0), TapPoint(100.0, 180.0))), "80 px square in a 4000 x 4000 picture")
        for (r in OutlineRefusal.entries) assertTrue(r.message.length > 20 && r.message.endsWith("."), "$r needs a plain sentence")
        for (r in TapEditRefusal.entries) assertTrue(r.message.length > 20 && r.message.endsWith("."), "$r needs a plain sentence")
        for (r in NotABoxReason.entries) assertTrue(r.message.length > 20 && r.message.endsWith("."), "$r needs a plain sentence")
    }

    @Test fun editsReturnNewListsAndLeaveTheOldOneAlone() {
        val c = rectMm(150.0, 70.0).through(View(20.0))
        val before = c.toList()
        val moved = assertIs<TapEdit.Done>(OutlineFromTaps.move(c, 2, TapPoint(3000.0, 2500.0))).taps
        assertEquals(TapPoint(3000.0, 2500.0), moved[2]); assertEquals(before, c)
        val apex = TapPoint(2000.0, 300.0)
        val inserted = assertIs<TapEdit.Done>(OutlineFromTaps.insertOnEdge(c, 0, apex)).taps
        assertEquals(listOf(c[0], apex, c[1], c[2], c[3]), inserted); assertEquals(before, c)
        assertEquals(5, outline(inserted).vertices.size)
        val closing = assertIs<TapEdit.Done>(OutlineFromTaps.insertOnEdge(c, 3, TapPoint(200.0, 1500.0))).taps
        assertEquals(TapPoint(200.0, 1500.0), closing[4], "a point on the closing edge goes after the last tap")
        val deleted = assertIs<TapEdit.Done>(OutlineFromTaps.delete(inserted, 1)).taps
        assertEquals(c, deleted, "delete undoes insert")
        assertEquals(OutlineRefusal.TOO_FEW_POINTS, refusal(assertIs<TapEdit.Done>(OutlineFromTaps.delete(c.take(3), 0)).taps), "an edit may leave too few points; build says so")
        assertEquals(TapEditRefusal.NO_SUCH_POINT, assertIs<TapEdit.Refused>(OutlineFromTaps.move(c, 4, apex)).reason)
        assertEquals(TapEditRefusal.NO_SUCH_POINT, assertIs<TapEdit.Refused>(OutlineFromTaps.delete(c, -1)).reason)
        assertEquals(TapEditRefusal.NO_SUCH_POINT, assertIs<TapEdit.Refused>(OutlineFromTaps.insertOnEdge(c, 4, apex)).reason)
        assertEquals(TapEditRefusal.NOT_ON_THE_PICTURE, assertIs<TapEdit.Refused>(OutlineFromTaps.move(c, 0, TapPoint(Double.NaN, 1.0))).reason)
        assertEquals(TapEditRefusal.TOO_MANY_POINTS, assertIs<TapEdit.Refused>(OutlineFromTaps.insertOnEdge(List(64) { TapPoint(it.toDouble(), 0.0) }, 0, apex)).reason)
        assertEquals(0, OutlineFromTaps.nearestEdge(c, apex)); assertEquals(3, OutlineFromTaps.nearestEdge(c, TapPoint(300.0, 1500.0)))
        assertNull(OutlineFromTaps.nearestEdge(c.take(1), apex))
    }

    // ---- box or not ----

    @Test fun boxIsRecognisedAndOtherPolygonsComeBackUnchanged() {
        val v = View(20.0, rotDeg = 35.0)
        val b = box(outline(rectMm(150.0, 70.0).through(v, noisePx = 2.0)))
        assertTrue(abs(b.aspectFromTaps - 150.0 / 70.0) < 0.01 || abs(b.aspectFromTaps - 70.0 / 150.0) < 0.01, "aspect ${b.aspectFromTaps}")
        assertTrue(b.cornerTaps.none { it.rounded })

        val trapezoid = outline(listOf(-75.0 to -35.0, 75.0 to -35.0, 45.0 to 35.0, -45.0 to 35.0).through(v))
        val notBox = assertIs<BoxShape.NotABox>(BoxFit.classify(trapezoid))
        assertEquals(NotABoxReason.CORNERS_NOT_SQUARE, notBox.reason); assertSame(trapezoid, notBox.outline)

        val taper = outline(listOf(-75.0 to -35.0, 75.0 to -35.0, 66.0 to 35.0, -66.0 to 35.0).through(v)) // corners 7.3 degrees off square, sides 150 against 132
        assertEquals(NotABoxReason.OPPOSITE_SIDES_UNEQUAL, assertIs<BoxShape.NotABox>(BoxFit.classify(taper)).reason)

        val lShape = outline(listOf(-60.0 to -40.0, 60.0 to -40.0, 60.0 to 0.0, 0.0 to 0.0, 0.0 to 40.0, -60.0 to 40.0).through(v))
        val l = assertIs<BoxShape.NotABox>(BoxFit.classify(lShape))
        assertEquals(NotABoxReason.NOT_FOUR_STRAIGHT_SIDES, l.reason); assertSame(lShape, l.outline); assertEquals(6, l.outline.vertices.size)

        val hexagon = outline(List(6) { 50 * cos(it * PI / 3) to 50 * sin(it * PI / 3) }.through(v))
        assertEquals(NotABoxReason.NOT_FOUR_STRAIGHT_SIDES, assertIs<BoxShape.NotABox>(BoxFit.classify(hexagon)).reason)
        val triangle = outline(listOf(-50.0 to -30.0, 50.0 to -30.0, 0.0 to 40.0).through(v))
        assertIs<BoxShape.NotABox>(BoxFit.classify(triangle))
    }

    /** A 150 x 70 mm box with one more tap on its top side at [xMm], [offMm] outside the side (negative: inside, a dent). */
    private fun bentTopMm(offMm: Double, xMm: Double = 0.0) = listOf(-75.0 to -35.0, xMm to -35.0 - offMm, 75.0 to -35.0, 75.0 to 35.0, -75.0 to 35.0)

    @Test fun aDentOrAPeakTappedInTheMiddleOfASideIsACornerAndNotABox() {
        // Found in review of PR #131: a run of edges within 8 degrees of the side direction was merged into one side without
        // looking at the vertices inside it, so these pentagons came back as boxes with the tapped corner inside or outside the box.
        for (rot in listOf(0.0, 10.0)) for (off in listOf(-12.0, -8.0, -5.0, -3.0, -2.5, 2.5, 3.0, 5.0, 8.0, 12.0)) for (x in listOf(0.0, -40.0)) {
            for ((noise, seed) in listOf(0.0 to 7, 2.0 to 1, 2.0 to 2, 2.0 to 3)) {
                val what = "rot=$rot off=$off x=$x noise=$noise seed=$seed"
                val o = outline(bentTopMm(off, x).through(View(20.0, rotDeg = rot), noisePx = noise, seed = seed))
                assertEquals(5, o.vertices.size, "$what: the tapped corner bends by more than the straight-line tolerance, so it is a vertex")
                val not = assertIs<BoxShape.NotABox>(BoxFit.classify(o), what)
                assertSame(o, not.outline, "$what: the polygon comes back unchanged")
                assertEquals(o.taps, not.outline.vertices, what)
                assertTrue(not.message.isNotBlank() && not.message == not.reason.message, what)
                // Up to 8 mm the two halves are both within the side-direction tolerance, so the run is found and refused as bent.
                if (abs(off) <= 8.0 && x == 0.0) assertEquals(NotABoxReason.SIDE_NOT_STRAIGHT, not.reason, what)
            }
        }
    }

    @Test fun aVertexInsideASideIsPassedOverOnlyWithinTheStatedDistanceAndNeverWhenItIsADent() {
        assertEquals(0.0025, BoxFit.SIDE_STRAIGHTNESS_FRACTION)
        val c = rectMm(150.0, 70.0).through(View(20.0))
        // 100 px along the 3000 px top side from its left end; y down, so minus is outside the box.
        fun withTap(offPx: Double) = outline(listOf(c[0], TapPoint(c[0].x + 100.0, c[0].y - offPx), c[1], c[2], c[3]))
        val near = withTap(6.0) // bends 3.6 degrees: kept as a vertex; 5.8 px from the line between the side's ends, limit 10 px
        assertEquals(5, near.vertices.size)
        val b = box(near)
        assertTrue(b.cornerTaps.none { it.rounded }); assertEquals(c[0], b.corners[0])
        val far = assertIs<BoxShape.NotABox>(BoxFit.classify(withTap(14.0))) // 13.5 px from the line
        assertEquals(NotABoxReason.SIDE_NOT_STRAIGHT, far.reason)
        val dent = assertIs<BoxShape.NotABox>(BoxFit.classify(withTap(-6.0))) // the same distance, but inward
        assertEquals(NotABoxReason.SIDE_NOT_STRAIGHT, dent.reason); assertEquals(5, dent.outline.vertices.size)
    }

    /**
     * A 150 x 70 mm box tapped clockwise from its top left corner with [k] more taps spread evenly along side [side] (0: top), on a
     * shallow curve from one corner to the next that is [offMm] outside the side at its middle (negative: inside; 0: on the side).
     */
    private fun bulgedSideMm(k: Int, offMm: Double, side: Int = 0): List<Pair<Double, Double>> {
        val c = rectMm(150.0, 70.0)
        return c.flatMapIndexed { i, a ->
            if (i != side) return@flatMapIndexed listOf(a)
            val b = c[(i + 1) % 4]; val dx = b.first - a.first; val dy = b.second - a.second; val len = sqrt(dx * dx + dy * dy)
            listOf(a) + (1..k).map { j -> val t = j / (k + 1.0); val o = offMm * 4 * t * (1 - t); a.first + dx * t + dy / len * o to a.second + dy * t - dx / len * o }
        }
    }

    @Test fun tapsLeftOutOfTheVerticesStillHaveToLieOnTheSide() {
        // Found in review of PR #131 (head 2a87c10): the outline builder leaves out a tap that bends by less than 3 degrees, which in
        // the middle of a 3000 px side can be 39 px off it, and of many taps along a shallow bulge it leaves out all but one. The box
        // test saw only the vertices that were left, so these came back as boxes.
        val cases = listOf(1 to 1.9, 1 to 1.5, 1 to 1.0, 3 to 1.0, 20 to 1.0, 40 to 1.0, 20 to 2.0, 40 to 2.0) // 1.9 mm is 38 px, 2 mm is 40 px
        for (rot in listOf(0.0, 10.0)) for ((k, mm) in cases) for (off in listOf(mm, -mm)) for (side in listOf(0, 1)) for (backwards in listOf(false, true)) {
            for ((noise, seed) in listOf(0.0 to 7, 2.0 to 1, 2.0 to 2)) {
                val what = "rot=$rot taps=$k off=$off side=$side backwards=$backwards noise=$noise seed=$seed"
                val taps = bulgedSideMm(k, off, side).through(View(20.0, rotDeg = rot), noisePx = noise, seed = seed).let { if (backwards) it.reversed() else it }
                val o = outline(taps)
                if (noise == 0.0 && k == 1 && side == 0) assertEquals(4, o.vertices.size, "$what: the tap bends the long side by less than 3 degrees and is left out of the vertices")
                val not = assertIs<BoxShape.NotABox>(BoxFit.classify(o), what)
                // With noise on taps 34 px apart the edges zigzag and the outline can fail an earlier test; it is never a box.
                if (noise == 0.0 || k <= 3) assertEquals(NotABoxReason.SIDE_NOT_STRAIGHT, not.reason, what)
                assertSame(o, not.outline, what); assertEquals(taps, not.outline.taps, "$what: every tap is still there")
            }
        }
        // The one-tap dent of 38 px without noise, spelled out: four vertices, the fifth tap left out, and still not a box.
        val dent = outline(bulgedSideMm(1, -1.9).through(View(20.0)))
        assertEquals(listOf(DroppedTap(1, DroppedTapReason.ON_A_STRAIGHT_LINE)), dent.droppedTaps)
        assertEquals(listOf(dent.taps[1]), dent.tapsBetween(0, 1)); assertEquals(emptyList(), dent.tapsBetween(1, 2))
        assertEquals(NotABoxReason.SIDE_NOT_STRAIGHT, assertIs<BoxShape.NotABox>(BoxFit.classify(dent)).reason)
    }

    @Test fun aBoxWithEvenlySpacedExtraTapsAlongItsSidesAndTapNoiseIsStillABox() {
        // Taps on the true sides, evenly spaced (at least 350 px apart here), each moved by up to 1, 2 or 3 px in x and in y.
        // Synthetic noise, not a finger. Taps close together are another matter: see the next test.
        val len = reading("r-len", 150.0); val wid = reading("r-wid", 70.0)
        for (rot in listOf(0.0, 10.0, 35.0)) for (k in 0..3) for (noise in listOf(1.0, 2.0, 3.0)) for (seed in 1..10) for (backwards in listOf(false, true)) {
            val what = "rot=$rot taps per side=$k noise=$noise seed=$seed backwards=$backwards"
            val mm = (0 until 4).fold(rectMm(150.0, 70.0)) { acc, side -> bulgedSideMm(k, 0.0, side).let { one -> acc.flatMap { p -> if (p == rectMm(150.0, 70.0)[side]) one.subList(side, side + k + 1) else listOf(p) } } }
            assertEquals(4 + 4 * k, mm.size)
            val o = outline(mm.through(View(20.0, rotDeg = rot), noisePx = noise, seed = seed).let { if (backwards) it.reversed() else it })
            val b = assertIs<BoxShape.Box>(BoxFit.classify(o), "$what: ${(BoxFit.classify(o) as? BoxShape.NotABox)?.reason}")
            assertTrue(b.cornerTaps.none { it.rounded }, what)
            val e = assertIs<TapScaleResult.Ok<BoxEstimate>>(estimate(b, len, wid), what).value
            assertEquals(150.0, e.length.valueMm); assertEquals(70.0, e.width.valueMm)
        }
        // Rounded corners with one tap on each rounding and two more taps along each straight part.
        val rounded = roundedMm(150.0, 70.0, 10.0, 1)
        val withSideTaps = rounded.flatMapIndexed { i, p ->
            val q = rounded[(i + 1) % rounded.size]
            if (i % 3 == 2) listOf(p, (2 * p.first + q.first) / 3 to (2 * p.second + q.second) / 3, (p.first + 2 * q.first) / 3 to (p.second + 2 * q.second) / 3) else listOf(p)
        }
        for (rot in listOf(0.0, 10.0)) for (seed in 1..10) {
            val b = assertIs<BoxShape.Box>(BoxFit.classify(outline(withSideTaps.through(View(20.0, rotDeg = rot), noisePx = 2.0, seed = seed))), "rot=$rot seed=$seed")
            assertEquals(4, b.cornerTaps.count { it.rounded })
        }
    }

    @Test fun twoTapsCloseTogetherOnASideCanKinkInwardAndTheHonestBoxIsThenRefusedNotGuessed() {
        // Known limit, pinned so it is documented and not accidental (review of PR #131): a vertex inside a side must bend outward,
        // with no tolerance. Two taps 35 px apart on the top side, the second 2 px low, turn the outline inward by 3.2 degrees
        // at the first one. The answer is a refusal with the outline as tapped, never a wrong box.
        val taps = listOf(TapPoint(500.0, 1300.0), TapPoint(1500.0, 1300.0), TapPoint(1535.0, 1302.0), TapPoint(3500.0, 1300.0), TapPoint(3500.0, 2700.0), TapPoint(500.0, 2700.0))
        for (t in listOf(taps, taps.reversed())) {
            val o = outline(t)
            val not = assertIs<BoxShape.NotABox>(BoxFit.classify(o))
            assertEquals(NotABoxReason.SIDE_NOT_STRAIGHT, not.reason); assertSame(o, not.outline); assertEquals(t, not.outline.taps)
        }
        // Without the close tap it is a box.
        box(outline(taps.filterIndexed { i, _ -> i != 2 }))
    }

    @Test fun aLeftOutTapOffASideOfABoxWithRoundedCornersIsNotABox() {
        // The side of a box with rounded corners is one edge between the ends of two roundings (the reading that takes the
        // longest edge alone). A tap 30 px off its middle bends it by less than 3 degrees and is left out of the vertices.
        for (between in 1..2) for (rot in listOf(0.0, 10.0)) for (off in listOf(1.5, -1.5)) for (side in listOf(0, 1)) for (backwards in listOf(false, true)) {
            val what = "taps on a rounding=$between rot=$rot off=$off side=$side backwards=$backwards"
            val mm = roundedMm(150.0, 70.0, 10.0, between).toMutableList()
            val at = (between + 2) * (side + 1) - 1 // the last tap of a rounding: where straight side [side] begins
            val a = mm[at]; val b = mm[at + 1]
            val straight = roundedMm(150.0, 70.0, 10.0, between).through(View(20.0, rotDeg = rot)).let { if (backwards) it.reversed() else it }
            assertEquals(4, box(outline(straight)).cornerTaps.count { it.rounded }, what)
            // Side 0 runs along x at the top (outside is up, y smaller); side 1 runs along y at the right (outside is x larger).
            mm.add(at + 1, if (side == 0) (a.first + b.first) / 2 to a.second - off else a.first + off to (a.second + b.second) / 2)
            val taps = mm.through(View(20.0, rotDeg = rot)).let { if (backwards) it.reversed() else it }
            val o = outline(taps)
            if (side == 0) assertEquals(straight.size, o.vertices.size, "$what: the tap is left out of the vertices")
            val not = assertIs<BoxShape.NotABox>(BoxFit.classify(o), what)
            // With two taps on each rounding another reading of the outline fails the one-curve test, and that reason is reported first.
            assertTrue(not.reason == NotABoxReason.SIDE_NOT_STRAIGHT || (between == 2 && not.reason == NotABoxReason.ON_ONE_CURVE), "$what: ${not.reason}")
            assertSame(o, not.outline, what)
        }
    }

    @Test fun aPeakTappedJustBeforeARoundingCanBeTakenIntoTheRoundingAndTheRadiusThereIsThenWrong() {
        // Known limit, pinned so it is stated and not denied (review of PR #131). The rounding tolerances (25 and 15 percent of the
        // radius) are wider than the 10 px straightness limit, so a tap just before a rounding and well off the side can pass as
        // the start of a larger rounding. The outline is then a box whose ESTIMATED radius at that corner is too large.
        val len = reading("r-len", 150.0); val wid = reading("r-wid", 70.0)
        for ((beforePx, outPx, wrongMm) in listOf(Triple(60.0, 20.0, 11.55), Triple(80.0, 30.0, 12.65))) {
            val taps = roundedMm(150.0, 70.0, 10.0, 1).through(View(20.0)).toMutableList()
            val end = taps[3] // where the top side ends and the top right rounding begins
            taps.add(3, TapPoint(end.x - beforePx, end.y - outPx))
            val e = assertIs<TapScaleResult.Ok<BoxEstimate>>(estimate(box(outline(taps)), len, wid)).value
            val r = assertIs<CornerRadius.FromArcTaps>(e.cornerRadius)
            assertTrue(r.perCornerMm.count { it != null && abs(it - wrongMm) < 0.01 } == 1, "${r.perCornerMm}")
            assertTrue(r.perCornerMm.count { it != null && abs(it - 10.0) < 0.3 } == 3, "${r.perCornerMm}")
            assertEquals(ValueClass.ESTIMATED, r.valueClass); assertTrue(r.estimate.uncertainty.isPlaceholder)
        }
    }

    // ---- no size without confirmed readings ----

    @Test fun oneReadingGivenForBothSidesIsNotTwoMeasurements() {
        // A near-square box: the same reading passed twice would pass the tilt check and come back as a "measured" width.
        val square = box(outline(rectMm(70.0, 70.5).through(View(20.0, rotDeg = 10.0))))
        val r = reading("r-1", 70.0)
        val same = assertIs<TapScaleResult.NeedsReading>(BoxFromTaps.estimate(square, r, r))
        assertEquals(square.sideEdges[1], same.wanted.edge); assertTrue(same.wanted.overallSize)
        assertTrue("r-1" in same.message && "same measurement" in same.message, same.message)
        // Identity is the reading's id, not the object and not the value.
        assertIs<TapScaleResult.NeedsReading>(BoxFromTaps.estimate(square, r, r.copy()))
        assertIs<TapScaleResult.NeedsReading>(BoxFromTaps.estimate(square, r, reading("r-1", 70.5)), "one id is one measurement, whatever value is passed with it")
        // Two different measurements may have the same value.
        val e = assertIs<TapScaleResult.Ok<BoxEstimate>>(BoxFromTaps.estimate(square, r, reading("r-2", 70.0))).value
        assertEquals(setOf("r-1", "r-2"), setOf(e.length.id, e.width.id)); assertEquals(70.0, e.width.valueMm)
        // On a box that is not square the same reading twice is still "a reading is missing", not "the readings disagree".
        val b = box(outline(rectMm(150.0, 70.0).through(View(20.0))))
        assertEquals(b.sideEdges[1], assertIs<TapScaleResult.NeedsReading>(BoxFromTaps.estimate(b, reading("r-len", 150.0), reading("r-len", 150.0))).wanted.edge)

        // The four-reference-corner path uses the same rule.
        val house = outline(listOf(-35.0 to -35.0, 0.0 to -55.0, 35.0 to -35.0, 35.0 to 35.0, -35.0 to 35.0).through(View(20.0)))
        val ref = listOf(0, 2, 3, 4)
        val w = assertIs<TapScaleResult.NeedsReading>(OutlineScale.fromReferenceRectangle(house, ref, r, r)).wanted
        assertEquals(2, w.fromVertex); assertEquals(3, w.toVertex)
        assertIs<TapScaleResult.Ok<ScaledOutline>>(OutlineScale.fromReferenceRectangle(house, ref, r, reading("r-2", 70.0)))
    }

    @Test fun theScaleReadingGivenAgainAsTheCheckChecksNothing() {
        // An L whose edges 1 (first) and 6 (last) are both 80 mm and square to each other.
        val o = outline(listOf(-40.0 to -40.0, 40.0 to -40.0, 40.0 to 0.0, 0.0 to 0.0, 0.0 to 40.0, -40.0 to 40.0).through(View(20.0, rotDeg = 15.0)))
        val a = reading("a", 80.0)
        val same = assertIs<TapScaleResult.NeedsReading>(OutlineScale.fromStraightAbove(o, 0, a, 5, a))
        assertEquals(5, same.wanted.edge); assertTrue("checks nothing" in same.message && "reading a" in same.message, same.message)
        assertIs<TapScaleResult.NeedsReading>(OutlineScale.fromStraightAbove(o, 0, a, 5, a.copy()))
        val ok = assertIs<TapScaleResult.Ok<ScaledOutline>>(OutlineScale.fromStraightAbove(o, 0, a, 5, reading("b", 80.0))).value
        assertEquals(listOf("a", "b"), ok.readingIds, "two different measurements with the same value are accepted")

        // A check reading with no edge named is not used and the answer says so; it is never matched to a suggested edge.
        val noEdge = assertIs<TapScaleResult.NeedsReading>(OutlineScale.fromStraightAbove(o, 0, a, null, reading("b", 80.0)))
        assertEquals(OutlineScale.suggestCheckEdge(o, 0), noEdge.wanted.edge); assertTrue("was not used" in noEdge.message, noEdge.message)
        assertEquals(noEdge, OutlineScale.fromStraightAbove(o, 0, a, null, reading("b", 999.0)), "the unused reading's value plays no part")
        val none = assertIs<TapScaleResult.NeedsReading>(OutlineScale.fromStraightAbove(o, 0, a, null, null))
        assertEquals(noEdge.wanted, none.wanted); assertTrue("was not used" !in none.message, none.message)
    }

    @Test fun withoutConfirmedCaliperReadingsThereIsNoSizeOnlyTheNameOfWhatToMeasure() {
        val b = box(outline(rectMm(150.0, 70.0).through(View(20.0, rotDeg = 10.0))))
        val good = reading("r-len", 150.0); val goodW = reading("r-wid", 70.0)
        fun wantedEdge(first: CaliperReading?, second: CaliperReading?): Int? = assertIs<TapScaleResult.NeedsReading>(BoxFromTaps.estimate(b, first, second)).also {
            assertTrue(it.wanted.overallSize); assertTrue(it.message.isNotBlank())
        }.wanted.edge
        assertEquals(b.sideEdges[0], wantedEdge(null, null))
        assertEquals(b.sideEdges[1], wantedEdge(good, null))
        assertEquals(b.sideEdges[0], wantedEdge(null, goodW))
        assertEquals(b.sideEdges[1], wantedEdge(good, reading("p", 70.0, Confirmation.PROPOSED)), "a proposed reading is not confirmed")
        assertEquals(b.sideEdges[1], wantedEdge(good, reading("x", 70.0, Confirmation.REJECTED)))
        assertEquals(b.sideEdges[1], wantedEdge(good, reading("s", 70.0, Confirmation.SUPERSEDED)))
        assertEquals(b.sideEdges[0], wantedEdge(reading("t", 150.0, s = ValueSource.TEMPLATE_DEFAULT), goodW), "a template default never sets the scale")
        assertEquals(b.sideEdges[0], wantedEdge(reading("g", 150.0, s = ValueSource.USER_ASSUMPTION), goodW), "a typed guess never sets the scale")
        assertEquals(b.sideEdges[0], wantedEdge(reading("v", 150.0, s = ValueSource.VISION), goodW))
        assertEquals(b.sideEdges[0], wantedEdge(reading("d", 150.0, s = ValueSource.DEPTH), goodW))
        assertEquals(b.sideEdges[0], wantedEdge(reading("z", 0.0), goodW))
        assertEquals(b.sideEdges[0], wantedEdge(reading("n", Double.NaN), goodW))
        assertIs<TapScaleResult.Ok<BoxEstimate>>(BoxFromTaps.estimate(b, good, goodW))
        assertIs<TapScaleResult.Ok<BoxEstimate>>(BoxFromTaps.estimate(b, reading("m", 150.0, Confirmation.AUTO_ACCEPTED, ValueSource.MANUAL_ENTRY), goodW))

        val l = outline(listOf(-60.0 to -40.0, 60.0 to -40.0, 60.0 to 0.0, 0.0 to 0.0, 0.0 to 40.0, -60.0 to 40.0).through(View(20.0)))
        assertEquals(0, assertIs<TapScaleResult.NeedsReading>(OutlineScale.fromStraightAbove(l, 0, null, null, null)).wanted.edge)
        assertEquals(0, assertIs<TapScaleResult.NeedsReading>(OutlineScale.fromStraightAbove(l, 0, reading("p", 120.0, Confirmation.PROPOSED), 5, reading("c", 80.0))).wanted.edge)
        assertEquals(5, assertIs<TapScaleResult.NeedsReading>(OutlineScale.fromStraightAbove(l, 0, reading("a", 120.0), null, null)).wanted.edge, "the check edge is suggested: long and across")
        assertEquals(5, assertIs<TapScaleResult.NeedsReading>(OutlineScale.fromStraightAbove(l, 0, reading("a", 120.0), 5, null)).wanted.edge)
        assertIs<TapScaleResult.NeedsReading>(OutlineScale.fromReferenceRectangle(l, listOf(0, 1, 4, 5), reading("a", 120.0), null))
    }

    // ---- the box ----

    @Test fun boxFromStraightAboveWithNoisyTapsKeepsTheReadingsAndLabelsEverythingEstimated() {
        val len = reading("r-len", 150.0); val wid = reading("r-wid", 70.0, Confirmation.AUTO_ACCEPTED, ValueSource.MANUAL_ENTRY)
        for (rot in listOf(0.0, 25.0, 70.0, 160.0)) for (seed in 1..5) {
            val b = box(outline(rectMm(150.0, 70.0).through(View(20.0, rotDeg = rot), noisePx = 3.0, seed = seed)))
            val e = assertIs<TapScaleResult.Ok<BoxEstimate>>(estimate(b, len, wid), "rot=$rot seed=$seed").value
            assertSame(len, e.length); assertSame(wid, e.width)
            assertTrue(e.tilt.passes && e.tilt.oppositeSidesPercent < 1.0 && e.tilt.twoScalesPercent < 1.0, "rot=$rot ${e.tilt}")
            assertTrue(abs(e.tilt.pxPerMm - 20.0) < 0.15, "${e.tilt}")
            assertEquals(ValueClass.ESTIMATED, e.valueClass)
            assertTrue(e.uncertainty.isPlaceholder && e.uncertainty.basis == UncertaintyBasis.PLACEHOLDER && e.uncertainty.standard > 0)
            assertTrue("r-len" in e.basis && "r-wid" in e.basis && "ESTIMATED" in e.basis && "PLACEHOLDER" in e.basis, e.basis)
            // The corners land on the rectangle of the two readings by construction; that is the mapping, not a result.
            assertTrue(e.cornersMm.all { abs(abs(it.x) - 75.0) < 1e-6 && abs(abs(it.y) - 35.0) < 1e-6 }, "${e.cornersMm}")
            val r = assertIs<CornerRadius.AssumedDefault>(e.cornerRadius, "four sharp taps and no picture: nothing says what the rounding is")
            assertEquals(ValueClass.ASSUMED, r.valueClass); assertEquals(0.0, r.valueMm); assertTrue("ASSUMED" in r.basis)
            assertNull(e.frame)
        }
    }

    @Test fun tiltedViewTripsTheCheckOnTheRawTapsAndStraightAbovePassesIt() {
        val len = reading("r-len", 150.0); val wid = reading("r-wid", 70.0)
        val flat = box(outline(rectMm(150.0, 70.0).through(View(20.0, rotDeg = 20.0))))
        val ok = assertIs<TapScaleResult.Ok<BoxEstimate>>(estimate(flat, len, wid)).value
        assertTrue(ok.tilt.oppositeSidesPercent < 1e-6 && ok.tilt.twoScalesPercent < 1e-6, "${ok.tilt}")

        // Tipped 15 degrees about the long axis at 400 mm: the near long side is about 4.5 % longer than the far one in the picture.
        val tilted = box(outline(rectMm(150.0, 70.0).through(View(20.0, tiltDeg = 15.0))))
        val refused = assertIs<TapScaleResult.Refused>(estimate(tilted, len, wid))
        assertEquals(ScaleRefusal.OPPOSITE_SIDES_DIFFER, refused.reason)
        assertTrue(refused.disagreementPercent!! in 4.0..5.0, "${refused.disagreementPercent}")
        assertTrue("straight above" in refused.message && "%" in refused.message, refused.message)
        assertEquals(refused.disagreementPercent, assertNotNull(TiltCheck.oppositeSidesPercent(tilted.corners)), "number (a) needs no reading")
        assertNull(TiltCheck.oppositeSidesPercent(tilted.corners.take(3)))
        // The same homography would have straightened it: this is a guard, and the gate is ASSUMED.
        assertEquals(3.0, TiltCheck.MAX_OPPOSITE_SIDES_PERCENT); assertEquals(PhoneFrame.MAX_SKEW_PERCENT, TiltCheck.MAX_TWO_SCALES_PERCENT)
    }

    @Test fun wrongOrSwappedReadingTripsTheTwoScalesComparison() {
        val b = box(outline(rectMm(150.0, 70.0).through(View(20.0, rotDeg = 20.0), noisePx = 2.0)))
        // Above the upper limit the readings and the taps probably describe different sides: refused, as before F5.
        val wrong = assertIs<TapScaleResult.Refused>(estimate(b, reading("r-len", 150.0), reading("r-wid", 85.0)))
        assertEquals(ScaleRefusal.READINGS_AND_TAPS_DISAGREE, wrong.reason)
        assertTrue(abs(wrong.disagreementPercent!! - 19.4) < 0.6, "${wrong.disagreementPercent}") // 85 against 70 is 19.4 % as a symmetric difference
        assertTrue("Nothing was averaged" in wrong.message && "15.0 %" in wrong.message, wrong.message)
        // Between the silent limit and the upper limit the box is fitted to both readings and says a notice is needed (owner decision, 2026-12-19).
        val fitted = assertIs<TapScaleResult.Ok<BoxEstimate>>(estimate(b, reading("r-len", 150.0), reading("r-wid", 77.0))).value
        assertEquals(AdjustmentKind.BOX_BOTH_READINGS, fitted.adjustment.kind); assertEquals(AdjustmentLevel.NOTICE, fitted.adjustment.level)
        assertTrue(abs(fitted.adjustment.disagreementPercent - 9.5) < 0.6, "${fitted.adjustment}") // 77 against 70
        assertTrue(abs(d(fitted.cornersMm[0], fitted.cornersMm[1]) - 150.0) < 1e-6 && abs(d(fitted.cornersMm[1], fitted.cornersMm[2]) - 77.0) < 1e-6, "the sides are the readings")
        assertTrue("ADJUSTED to the two confirmed readings" in fitted.basis && "not a measurement" in fitted.basis && "PLACEHOLDER" in fitted.basis, fitted.basis)
        assertEquals(ValueClass.ESTIMATED, fitted.valueClass); assertTrue(fitted.uncertainty.isPlaceholder)
        assertNotNull(wrong.tilt)
        val swapped = assertIs<TapScaleResult.Refused>(estimate(b, reading("r-len", 70.0), reading("r-wid", 150.0)))
        assertEquals(ScaleRefusal.READINGS_AND_TAPS_DISAGREE, swapped.reason)
        // Just inside the gate passes and is reported, not hidden.
        val near = assertIs<TapScaleResult.Ok<BoxEstimate>>(estimate(b, reading("r-len", 150.0), reading("r-wid", 71.5))).value
        assertTrue(near.tilt.twoScalesPercent > 1.5 && near.tilt.twoScalesPercent <= 3.0, "${near.tilt}")
        assertEquals(AdjustmentLevel.SILENT, near.adjustment.level); assertTrue("ADJUSTED" !in near.basis, near.basis)
    }

    @Test fun roundedCornersTappedAtTheEndsOfTheSidesGiveAnEstimatedRadius() {
        val len = reading("r-len", 150.0); val wid = reading("r-wid", 70.0)
        for (between in 1..4) for (rot in listOf(0.0, 40.0, 115.0)) {
            val exact = box(outline(roundedMm(150.0, 70.0, 10.0, between).through(View(20.0, rotDeg = rot))))
            assertEquals(4, exact.cornerTaps.count { it.rounded }); assertTrue(exact.cornerTaps.all { it.arcPoints.size == between })
            val e = assertIs<TapScaleResult.Ok<BoxEstimate>>(estimate(exact, len, wid), "between=$between rot=$rot").value
            val r = assertIs<CornerRadius.FromArcTaps>(e.cornerRadius)
            assertTrue(abs(r.valueMm - 10.0) < 1e-6, "between=$between rot=$rot r=${r.valueMm}")
            assertEquals(4, r.cornersUsed); assertTrue(r.spreadMm < 1e-6)
            assertEquals(0, r.sharpCorners); assertTrue(r.perCornerMm.size == 4 && r.perCornerMm.all { abs(it!! - 10.0) < 1e-6 } && "ASSUMED" !in r.basis, r.basis)
            assertEquals(ValueClass.ESTIMATED, r.valueClass); assertEquals(ValueClass.ESTIMATED, r.estimate.valueClass)
            assertTrue(r.estimate.uncertainty.isPlaceholder && "r-len" in r.basis && "r-wid" in r.basis && "not measured" in r.basis, r.basis)
            assertEquals(4 * (between + 2), e.outlineMm.size)

            // 3 px of tap noise at 20 px per mm is 0.15 mm per coordinate; the mean over the corners stays within 0.5 mm here.
            // With three or four taps on a rounding this much noise can put the first short chord within 8 degrees of the side; the
            // chord is still not taken into the side.
            val noisy = box(outline(roundedMm(150.0, 70.0, 10.0, between).through(View(20.0, rotDeg = rot), noisePx = 3.0, seed = between + 3)))
            val rn = assertIs<CornerRadius.FromArcTaps>(assertIs<TapScaleResult.Ok<BoxEstimate>>(estimate(noisy, len, wid)).value.cornerRadius)
            assertTrue(abs(rn.valueMm - 10.0) < 0.5, "noisy between=$between rot=$rot r=${rn.valueMm}")
        }
        // Five to eight taps on each rounding: the first chord is then within 8 degrees of the side. It is not taken into the side.
        for (between in 5..8) for (rot in listOf(0.0, 40.0)) {
            val many = box(outline(roundedMm(150.0, 70.0, 10.0, between).through(View(20.0, rotDeg = rot))))
            assertTrue(many.cornerTaps.all { it.arcPoints.size == between }, "between=$between rot=$rot ${many.cornerTaps.map { it.arcPoints.size }}")
            val r = assertIs<TapScaleResult.Ok<BoxEstimate>>(estimate(many, len, wid)).value.cornerRadius
            assertTrue(abs(r.valueMm - 10.0) < 1e-6, "between=$between rot=$rot r=${r.valueMm}")
        }
        // Only one corner tapped as a rounding (8 mm, one tap on it): that corner alone gives the radius, and the result says the
        // other three were tapped sharp, so the radius is not evidence about them.
        val q = 8.0 * (1 - sqrt(0.5))
        val mixed = listOf(-75.0 to -35.0, 75.0 to -35.0, 75.0 to 27.0, 75.0 - q to 35.0 - q, 67.0 to 35.0, -75.0 to 35.0).through(View(20.0, rotDeg = 12.0))
        val mixedBox = box(outline(mixed))
        assertEquals(listOf(false, false, true, false), mixedBox.cornerTaps.map { it.rounded })
        val one = assertIs<CornerRadius.FromArcTaps>(assertIs<TapScaleResult.Ok<BoxEstimate>>(estimate(mixedBox, len, wid)).value.cornerRadius)
        assertEquals(1, one.cornersUsed); assertEquals(3, one.sharpCorners)
        assertEquals(listOf(true, true, false, true), one.perCornerMm.map { it == null }, "no radius is reported for a corner tapped as one point")
        assertTrue(abs(one.valueMm - 8.0) < 1e-6 && abs(one.perCornerMm[2]!! - 8.0) < 1e-6, "${one.valueMm}")
        assertTrue("1 of 4" in one.basis && "other 3 were tapped as one point (sharp)" in one.basis && "ASSUMED" in one.basis, one.basis)
    }

    @Test fun aStraightCutAcrossACornerIsNotARoundingAndTheOutlineIsKeptAsTapped() {
        for (rot in listOf(0.0, 12.0, 100.0)) {
            val v = View(20.0, rotDeg = rot)
            fun notARounding(mm: List<Pair<Double, Double>>, why: String) {
                val o = outline(mm.through(v))
                val n = assertIs<BoxShape.NotABox>(BoxFit.classify(o), "$why rot=$rot")
                assertEquals(NotABoxReason.CORNER_NOT_A_ROUNDING, n.reason, "$why rot=$rot"); assertSame(o, n.outline); assertEquals(mm.size, n.outline.vertices.size)
            }
            notARounding(listOf(-75.0 to -35.0, 75.0 to -35.0, 75.0 to 27.0, 67.0 to 35.0, -75.0 to 35.0), "a rectangle with one corner cut straight (8 mm legs)")
            for ((l, w, r) in listOf(Triple(150.0, 70.0, 10.0), Triple(40.0, 40.0, 14.0), Triple(60.0, 50.0, 20.0), Triple(40.0, 40.0, 5.0))) {
                notARounding(roundedMm(l, w, r, between = 0), "two taps a corner with nothing between them, $l x $w cut $r")
            }
            // A tap near the middle of the cut, 1 mm outside it (far enough not to be dropped as on a straight line): still a cut. A
            // rounding of 8 mm would pass 2.34 mm outside the middle of the cut; this tap is 17 % of the radius short of it.
            notARounding(listOf(-75.0 to -35.0, 75.0 to -35.0, 75.0 to 27.0, 71.7 to 31.7, 67.0 to 35.0, -75.0 to 35.0), "a cut with a tap near its middle")
            // The ends of the "rounding" are 4 mm and 12 mm from the corner: not a quarter circle.
            notARounding(listOf(-75.0 to -35.0, 75.0 to -35.0, 75.0 to 31.0, 72.0 to 33.5, 63.0 to 35.0, -75.0 to 35.0), "lopsided corner")
            // A notch: the corner goes inward.
            notARounding(listOf(-75.0 to -35.0, 75.0 to -35.0, 75.0 to 27.0, 69.0 to 29.0, 67.0 to 35.0, -75.0 to 35.0), "corner tapped inward")
        }
    }

    @Test fun largeRoundingOnANearSquareBoxIsNotReadAsABoxTurnedOnItsChords() {
        // On some of these a chord of the rounding is longer than the straight part of any side (40 x 40 with 16 mm corners and one
        // tap on each rounding: chords of 12.2 mm against 8 mm of straight), so the longest outline edge is not a side.
        var chordWasLongest = 0
        for ((l, w, r) in listOf(Triple(40.0, 40.0, 14.0), Triple(40.0, 40.0, 16.0), Triple(60.0, 50.0, 20.0), Triple(44.0, 40.0, 19.0))) {
            for (between in 1..3) for (rot in listOf(0.0, 30.0, 45.0, 100.0)) {
                val view = View(20.0, rotDeg = rot)
                val mm = roundedMm(l, w, r, between)
                val o = outline(mm.through(view))
                val longest = (0 until o.edgeCount).maxByOrNull { o.edgeLengthPx(it) }!!
                val b = box(o)
                val what = "$l x $w r=$r between=$between rot=$rot"
                if (longest !in b.sideEdges) chordWasLongest++
                val truth = rectMm(l, w).through(view)
                assertTrue(b.corners.all { c -> truth.any { dist(c, it) < 1e-6 } }, "$what corners ${b.corners} against $truth")
                assertEquals(4, b.cornerTaps.count { it.rounded }); assertTrue(b.cornerTaps.all { it.arcPoints.size == between }, what)
                val e = assertIs<TapScaleResult.Ok<BoxEstimate>>(estimate(b, reading("r-len", l), reading("r-wid", w)), what).value
                assertTrue(e.tilt.twoScalesPercent < 1e-6, "$what ${e.tilt}")
                val radius = assertIs<CornerRadius.FromArcTaps>(e.cornerRadius)
                assertTrue(abs(radius.valueMm - r) < 1e-6 && radius.spreadMm < 1e-6, "$what radius ${radius.valueMm}")
            }
            // With tap noise the same boxes are still read the right way round. A short straight gives a poor side direction, so
            // the corners are less well fixed and the estimate may be refused by the tilt check: a refusal, not a wrong size.
            for (seed in 1..6) {
                val view = View(20.0, rotDeg = 20.0 * seed)
                val truth = rectMm(l, w).through(view)
                val straightMm = minOf(l, w) - 2 * r
                // 3 px of noise only with at least 8 mm of straight on each side; less than that is a known limit (STATUS.md "F2").
                for (noise in if (straightMm >= 8.0) listOf(1.0, 3.0) else listOf(1.0)) {
                    val what = "$l x $w r=$r seed=$seed noise=$noise"
                    val shape = BoxFit.classify(outline(roundedMm(l, w, r, 2).through(view, noisePx = noise, seed = seed)))
                    if (shape is BoxShape.NotABox && straightMm < 8.0) {
                        // 2 mm of straight between 19 mm roundings is 0.2 mm from one circle: with tap error the taps may fit
                        // that circle as well as the box, and then no straight side is shown. A refusal, not a wrong box.
                        assertTrue(shape.reason == NotABoxReason.ON_ONE_CURVE || shape.reason == NotABoxReason.SIDES_UNCLEAR, "$what ${shape.reason}")
                        continue
                    }
                    val b = assertIs<BoxShape.Box>(shape, what)
                    assertTrue(b.corners.all { c -> truth.any { dist(c, it) < (if (straightMm >= 8.0) 15.0 * noise else 40.0) } }, "$what corners ${b.corners} against $truth")
                    when (val e = estimate(b, reading("r-len", l), reading("r-wid", w))) {
                        is TapScaleResult.Ok -> assertTrue(abs(e.value.cornerRadius.valueMm - r) < (if (straightMm >= 8.0) 0.4 * noise else 1.0), "$what radius ${e.value.cornerRadius.valueMm}")
                        is TapScaleResult.Refused -> {
                            assertTrue(e.reason == ScaleRefusal.OPPOSITE_SIDES_DIFFER || e.reason == ScaleRefusal.READINGS_AND_TAPS_DISAGREE, "$what ${e.reason}")
                            assertTrue(noise > 1.0 || straightMm < 8.0, "$what: refused with ${e.reason}")
                        }
                        is TapScaleResult.NeedsReading -> throw AssertionError("$what: both readings were given")
                    }
                }
            }
        }
        // A 40 x 40 box with 19 mm corners is a circle but for 2 mm of straight on each side. Exact taps are read correctly (above
        // for 44 x 40); a rounding with no straight at all leaves nothing to say which way the box lies, and that is said.
        val circle = outline(List(16) { 20 * cos(it * PI / 8) to 20 * sin(it * PI / 8) }.through(View(20.0, rotDeg = 5.0)))
        val unclear = assertIs<BoxShape.NotABox>(BoxFit.classify(circle))
        assertEquals(NotABoxReason.ON_ONE_CURVE, unclear.reason); assertSame(circle, unclear.outline)
        assertTrue(chordWasLongest >= 8, "the case this test is for must occur: $chordWasLongest")
    }

    /** [k] taps evenly on a half circle of radius [r] centred at ([cx], 0), from angle [fromDeg] clockwise on screen, both ends included. */
    private fun halfCircleMm(cx: Double, r: Double, fromDeg: Double, k: Int) = (0 until k).map { val a = (fromDeg + 180.0 * it / (k - 1)) * PI / 180; cx + r * cos(a) to r * sin(a) }

    /** A 50 mm straight body with two sharp corners and a half-round end of 20 mm radius carrying [k] taps. */
    private fun dShapeMm(k: Int) = listOf(-50.0 to 20.0, -50.0 to -20.0) + halfCircleMm(0.0, 20.0, -90.0, k)

    /** Two half circles of 20 mm radius, [k] taps each, joined by 40 mm of straight. */
    private fun stadiumMm(k: Int) = halfCircleMm(20.0, 20.0, -90.0, k) + halfCircleMm(-20.0, 20.0, 90.0, k)

    private fun ellipseMm(n: Int, a: Double, b: Double, phase: Double = 0.0) = List(n) { val t = 2 * PI * (it + phase) / n; a / 2 * cos(t) to b / 2 * sin(t) }

    @Test fun aHalfRoundEndIsNotTwoRoundedCornersWhateverTheNumberOfTaps() {
        // With an even number of taps on a half circle its middle chord is square to the straight sides, and the two arcs either
        // side of it pass the rounding tolerances (8 taps: ends 22.6 % apart against 25 %). Found in review of PR #131: this came
        // back as a box with a 17.25 mm radius and a straight end the object does not have, and only for some tap counts.
        var middleChordReadings = 0
        for (k in 5..24) for (rot in listOf(0.0, 17.0, 45.0, 200.0)) for ((name, mm) in listOf("D" to dShapeMm(k), "stadium" to stadiumMm(k))) {
            val o = outline(mm.through(View(20.0, rotDeg = rot)))
            val n = assertIs<BoxShape.NotABox>(BoxFit.classify(o), "$name k=$k rot=$rot")
            assertSame(o, n.outline)
            if (n.reason == NotABoxReason.ON_ONE_CURVE) middleChordReadings++
        }
        assertEquals(NotABoxReason.ON_ONE_CURVE, assertIs<BoxShape.NotABox>(BoxFit.classify(outline(dShapeMm(8).through(View(20.0))))).reason, "the case from the review")
        assertEquals(NotABoxReason.ON_ONE_CURVE, assertIs<BoxShape.NotABox>(BoxFit.classify(outline(stadiumMm(10).through(View(20.0))))).reason)
        assertTrue(middleChordReadings >= 100, "the case this test is for must occur: $middleChordReadings")
        // With made-up tap noise the answer is still never a box. (Which reason is given can change: noise can also dent the arc.)
        for (k in listOf(8, 10, 14, 20)) for (noise in listOf(1.0, 2.0, 3.0)) for (seed in 1..25) for ((name, mm) in listOf("D" to dShapeMm(k), "stadium" to stadiumMm(k))) {
            val o = OutlineFromTaps.build(mm.through(View(20.0, rotDeg = 14.4 * seed), noisePx = noise, seed = seed), w, h)
            if (o is OutlineResult.Ok) assertIs<BoxShape.NotABox>(BoxFit.classify(o.outline), "$name k=$k noise=$noise seed=$seed")
        }
    }

    @Test fun anOvalIsNotABoxTurnedOnItsCorner() {
        // Four chords of an evenly tapped ellipse can be square to each other, and the arcs between them pass the rounding
        // tolerances. Found in review of PR #131: 16 taps on a 96 x 60 mm ellipse came back as a box on its corner, and the
        // estimate then blamed the readings (READINGS_AND_TAPS_DISAGREE) for what was a wrong reading of the shape.
        var onOneCurve = 0
        for (n in listOf(12, 14, 16, 18, 20, 24, 28, 32, 40)) for (ratio in listOf(1.0, 1.2, 1.4, 1.6, 1.8, 2.0, 2.5)) for (phase in listOf(0.0, 0.5)) for (rot in listOf(0.0, 23.0)) {
            val o = outline(ellipseMm(n, 60.0 * ratio, 60.0, phase).through(View(20.0, rotDeg = rot)))
            val shape = assertIs<BoxShape.NotABox>(BoxFit.classify(o), "ellipse n=$n ratio=$ratio phase=$phase rot=$rot")
            assertSame(o, shape.outline)
            if (shape.reason == NotABoxReason.ON_ONE_CURVE) onOneCurve++
        }
        for ((n, ratio) in listOf(16 to 1.6, 20 to 2.0)) { // the two cases from the review
            assertEquals(NotABoxReason.ON_ONE_CURVE, assertIs<BoxShape.NotABox>(BoxFit.classify(outline(ellipseMm(n, 60.0 * ratio, 60.0).through(View(20.0))))).reason, "n=$n ratio=$ratio")
        }
        assertTrue(onOneCurve >= 100, "the case this test is for must occur: $onOneCurve")
        for ((n, ratio) in listOf(16 to 1.6, 20 to 2.0, 24 to 1.3, 32 to 1.6)) for (noise in listOf(1.0, 2.0, 3.0)) for (seed in 1..25) {
            val o = OutlineFromTaps.build(ellipseMm(n, 60.0 * ratio, 60.0).through(View(20.0, rotDeg = 14.4 * seed), noisePx = noise, seed = seed), w, h)
            if (o is OutlineResult.Ok) assertIs<BoxShape.NotABox>(BoxFit.classify(o.outline), "ellipse n=$n ratio=$ratio noise=$noise seed=$seed")
        }
    }

    @Test fun oneCurveFitsAreExactOnTheirOwnCurveAndFarFromABox() {
        val v = View(20.0, rotDeg = 31.0)
        assertTrue(CurveFit.circleMisfitPx(halfCircleMm(0.0, 20.0, -90.0, 8).through(v))!! < 1e-6)
        assertTrue(CurveFit.ellipseMisfitPx(ellipseMm(16, 96.0, 60.0).through(v))!! < 1e-6)
        assertNull(CurveFit.circleMisfitPx(halfCircleMm(0.0, 20.0, -90.0, 3).through(v)), "three points always lie on a circle")
        assertNull(CurveFit.ellipseMisfitPx(ellipseMm(7, 96.0, 60.0).through(v)), "too few points to say anything")
        assertNull(CurveFit.circleMisfitPx(List(5) { it * 10.0 to it * 5.0 }.through(v)), "points on a line")
        // A 150 x 70 mm box with 10 mm corners: its taps are more than a millimetre (20 px) from any one ellipse, and one short
        // side with its two roundings as far from any one circle.
        val phone = roundedMm(150.0, 70.0, 10.0, 2).through(v)
        assertTrue(CurveFit.ellipseMisfitPx(phone)!! > 20.0)
        assertTrue(CurveFit.circleMisfitPx(phone.subList(4, 12))!! > 20.0)
    }

    // ---- the straightened picture ----

    private val pw = 560
    private val ph = 420

    /** Rounded rectangle of [len] x [wid] mm with corner radius [r] at [scale] px/mm turned by [deg], dark on light, with a darker box at (+30, -10) mm. */
    private fun photo(len: Double, wid: Double, r: Double, scale: Double, deg: Double): ByteArray {
        val t = deg * PI / 180; val c = cos(t); val s = sin(t)
        return ByteArray(pw * ph) { i ->
            val dx = i % pw - pw / 2.0; val dy = i / pw - ph / 2.0
            val u = (dx * c + dy * s) / scale; val v = (-dx * s + dy * c) / scale
            val qx = abs(u) - (len / 2 - r); val qy = abs(v) - (wid / 2 - r)
            val inside = abs(u) <= len / 2 && abs(v) <= wid / 2 && !(qx > 0 && qy > 0 && qx * qx + qy * qy > r * r)
            val cam = abs(u - 30) <= 10 && abs(v + 10) <= 5
            (if (inside) (if (cam) 10 else 70) else 220).toByte()
        }
    }

    @Test fun straightenedBoxEqualsPhoneFrameFromCornersForTheSameTapsAndReadings() {
        val g = photo(150.0, 70.0, 0.0, 2.0, 25.0)
        val base = rectMm(150.0, 70.0).through(View(2.0, rotDeg = 25.0, cx = pw / 2.0, cy = ph / 2.0), noisePx = 0.5)
        val len = reading("r-len", 150.0); val wid = reading("r-wid", 70.0)
        for (taps in listOf(base, base.reversed(), base.drop(2) + base.take(2), base.drop(1) + base.take(1))) {
            val expected = assertNotNull(PhoneFrame.fromCorners(g, pw, ph, taps.map { it.x to it.y }, 150.0, 70.0))
            val e = assertIs<TapScaleResult.Ok<BoxEstimate>>(estimate(box(outline(taps, pw, ph)), len, wid, GrayPicture(g, pw, ph))).value
            val f = assertNotNull(e.frame)
            assertTrue(f.gray.contentEquals(expected.gray), "same pixels as PhoneFrame.fromCorners")
            assertEquals(listOf(expected.width, expected.height), listOf(f.width, f.height))
            assertEquals(listOf(expected.pxPerMm, expected.lengthMm, expected.widthMm), listOf(f.pxPerMm, f.lengthMm, f.widthMm))
            // The millimetre mapping of points agrees with the picture: the dark box is at (+30, -10) mm or turned by 180 degrees.
            var sx = 0.0; var sy = 0.0; var n = 0
            for (y in 0 until f.height) for (x in 0 until f.width) if ((f.gray[y * f.width + x].toInt() and 0xFF) < 40) { sx += x; sy += y; n++ }
            val mx = f.xMm(sx / n); val my = f.yMm(sy / n)
            assertTrue((abs(mx - 30) < 2 && abs(my + 10) < 2) || (abs(mx + 30) < 2 && abs(my - 10) < 2), "dark box at ($mx, $my) mm")
        }
        // A picture of another size than the one tapped is not used.
        val other = assertIs<TapScaleResult.Ok<BoxEstimate>>(estimate(box(outline(base, pw, ph)), len, wid, GrayPicture(ByteArray(100), 10, 10))).value
        assertNull(other.frame)
    }

    @Test fun anOutputResolutionThatCannotBeUsedGivesNoStraightenedPictureAndNoCrash() {
        val g = photo(150.0, 70.0, 10.0, 2.0, 25.0)
        val taps = rectMm(150.0, 70.0).through(View(2.0, rotDeg = 25.0, cx = pw / 2.0, cy = ph / 2.0))
        val b = box(outline(taps, pw, ph)); val len = reading("r-len", 150.0); val wid = reading("r-wid", 70.0)
        fun est(res: Double) = assertIs<TapScaleResult.Ok<BoxEstimate>>(if (b.sidePx(0) >= b.sidePx(1)) BoxFromTaps.estimate(b, len, wid, GrayPicture(g, pw, ph), res) else BoxFromTaps.estimate(b, wid, len, GrayPicture(g, pw, ph), res), "res=$res").value
        // 1e5 px per mm asks for 1.4e14 pixels; 9.75 asks for 1619 x 839 and is fine; 1000 asks for 166000 x 86000.
        for (bad in listOf(Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NaN, 1e5, 1000.0, 0.0, -4.0, Double.MIN_VALUE)) {
            val e = est(bad)
            assertNull(e.frame, "res=$bad"); assertIs<CornerRadius.AssumedDefault>(e.cornerRadius, "res=$bad: nothing is detected without a straightened picture")
            assertEquals(150.0, e.length.valueMm); assertEquals(4, e.cornersMm.size)
            assertNull(PhoneFrame.fromCorners(g, pw, ph, taps.map { it.x to it.y }, 150.0, 70.0, bad), "res=$bad")
        }
        val fine = assertNotNull(est(9.75).frame)
        assertTrue(fine.width.toLong() * fine.height <= PhoneFrame.MAX_OUTPUT_PIXELS); assertEquals(16_000_000, PhoneFrame.MAX_OUTPUT_PIXELS)
        // Just under and just over the cap: 166 x 86 mm with the margin, so 16e6 pixels is at about 33.48 px per mm.
        assertNotNull(PhoneFrame.fromCorners(g, pw, ph, taps.map { it.x to it.y }, 150.0, 70.0, 33.4))
        assertNull(PhoneFrame.fromCorners(g, pw, ph, taps.map { it.x to it.y }, 150.0, 70.0, 33.6))
        // A reading so large that the picture would be over the cap at the default resolution is no crash either.
        assertNull(PhoneFrame.fromCorners(g, pw, ph, taps.map { it.x to it.y }, 1e9, 70.0))
    }

    @Test fun aBoxThatClassifyDidNotMakeIsRefusedAndNotComputedFrom() {
        val o = outline(roundedMm(150.0, 70.0, 10.0, 2).through(View(20.0, rotDeg = 10.0)))
        val b = box(o); val len = reading("r-len", 150.0); val wid = reading("r-wid", 70.0)
        assertIs<TapScaleResult.Ok<BoxEstimate>>(estimate(b, len, wid))
        assertIs<TapScaleResult.Ok<BoxEstimate>>(estimate(b.copy(), len, wid), "an equal box is the same box")
        val moved = b.corners.toMutableList().also { it[0] = TapPoint(it[0].x + 300.0, it[0].y) }
        val forged = listOf(
            "three corners" to BoxShape.Box(o, b.corners.take(3), b.sideEdges, b.cornerTaps),
            "one side edge" to BoxShape.Box(o, b.corners, listOf(0), b.cornerTaps),
            "side edge out of range" to BoxShape.Box(o, b.corners, listOf(0, 99, 6, 9), b.cornerTaps),
            "no corner taps" to BoxShape.Box(o, b.corners, b.sideEdges, emptyList()),
            "a corner moved" to b.copy(corners = moved),
            "nothing at all" to BoxShape.Box(o, emptyList(), emptyList(), emptyList()),
        )
        for ((what, box) in forged) for ((f, s) in listOf(len to wid, null to null)) {
            val r = assertIs<TapScaleResult.Refused>(BoxFromTaps.estimate(box, f, s), what)
            assertEquals(ScaleRefusal.NOT_A_CLASSIFIED_BOX, r.reason, what); assertTrue(r.message.isNotBlank())
        }
        // A box laid over an outline that is not a box is refused the same way.
        val l = outline(lMm.through(View(20.0)))
        assertEquals(ScaleRefusal.NOT_A_CLASSIFIED_BOX, assertIs<TapScaleResult.Refused>(BoxFromTaps.estimate(BoxShape.Box(l, b.corners, b.sideEdges, b.cornerTaps), len, wid)).reason)
    }

    @Test fun fourPointsOnOneSpotHaveNoTiltNumbers() {
        val p = TapPoint(100.0, 100.0); val q = TapPoint(200.0, 100.0)
        assertNull(TiltCheck.oppositeSidesPercent(listOf(p, p, p, p))); assertNull(TiltCheck.onRawTaps(listOf(p, p, p, p), 150.0, 70.0))
        assertNull(TiltCheck.oppositeSidesPercent(listOf(p, p, q, q)), "two sides of no length"); assertNull(TiltCheck.onRawTaps(listOf(p, p, q, q), 150.0, 70.0))
        val c = rectMm(150.0, 70.0).through(View(20.0))
        assertEquals(0.0, assertNotNull(TiltCheck.oppositeSidesPercent(c)), 1e-9); assertTrue(assertNotNull(TiltCheck.onRawTaps(c, 150.0, 70.0)).passes)
    }

    @Test fun withoutArcTapsTheRadiusIsProposedFromThePictureAndNeverApplied() {
        val g = photo(150.0, 70.0, 10.0, 2.0, 25.0)
        val taps = rectMm(150.0, 70.0).through(View(2.0, rotDeg = 25.0, cx = pw / 2.0, cy = ph / 2.0))
        val e = assertIs<TapScaleResult.Ok<BoxEstimate>>(estimate(box(outline(taps, pw, ph)), reading("r-len", 150.0), reading("r-wid", 70.0), GrayPicture(g, pw, ph))).value
        val r = assertIs<CornerRadius.FromPictureDetection>(e.cornerRadius)
        assertEquals(Confirmation.PROPOSED, r.confirmation); assertEquals(ValueClass.ESTIMATED, r.valueClass)
        assertTrue(abs(r.valueMm - 10.0) < 2.0, "synthetic picture, radius ${r.valueMm} mm")
        assertTrue("PROPOSED" in r.basis && "not measured" in r.basis && "not tapped" in r.basis && r.estimate.uncertainty.isPlaceholder, r.basis)
        // The value was detected, not tapped: its placeholder uncertainty is the detection's own, in the detector's picture
        // (the straightened one), and is not the tap term that the tap-derived positions carry.
        val u = r.estimate.uncertainty; val frame = assertNotNull(e.frame)
        assertEquals("outline-detect-0", u.modelVersion); assertEquals(UncertaintyBasis.PLACEHOLDER, u.basis)
        assertEquals(1, u.terms.size); assertTrue("automatic outline detection" in u.terms[0].name && "tap" !in u.terms[0].name, u.terms[0].name)
        assertTrue(abs(u.standard - PLACEHOLDER_OUTLINE_SIGMA_PX / (sqrt(2.0) - 1.0) / frame.pxPerMm) < 1e-12, "${u.standard}")
        assertEquals("tap-0", e.uncertainty.modelVersion); assertTrue("tap position" in e.uncertainty.terms[0].name)
        // A radius from taps on the rounding keeps the tap term.
        val tapped = assertIs<TapScaleResult.Ok<BoxEstimate>>(estimate(box(outline(roundedMm(150.0, 70.0, 10.0, 2).through(View(20.0)))), reading("r-len", 150.0), reading("r-wid", 70.0))).value
        assertEquals("tap-0", assertIs<CornerRadius.FromArcTaps>(tapped.cornerRadius).estimate.uncertainty.modelVersion)
    }

    // ---- general polygon (Proposed in ADR-0018, not accepted) ----

    private val lMm = listOf(-60.0 to -40.0, 60.0 to -40.0, 60.0 to 0.0, 0.0 to 0.0, 0.0 to 40.0, -60.0 to 40.0)

    @Test fun polygonScaleRoundTripFromOneReadingWithASecondAsCheck() {
        for (rot in listOf(0.0, 33.0, 200.0)) {
            val o = outline(lMm.through(View(17.0, rotDeg = rot), noisePx = 2.0))
            assertEquals(0, OutlineScale.suggestScaleEdge(o)); assertEquals(5, OutlineScale.suggestCheckEdge(o, 0))
            val s = assertIs<TapScaleResult.Ok<ScaledOutline>>(OutlineScale.fromStraightAbove(o, 0, reading("a", 120.0), 5, reading("b", 80.0))).value
            for (i in lMm.indices) for (j in lMm.indices) {
                val truth = sqrt((lMm[i].first - lMm[j].first).let { it * it } + (lMm[i].second - lMm[j].second).let { it * it })
                assertTrue(abs(d(s.verticesMm[i], s.verticesMm[j]) - truth) < 0.6, "rot=$rot $i-$j: ${d(s.verticesMm[i], s.verticesMm[j])} against $truth")
            }
            assertTrue(abs(d(s.verticesMm[0], s.verticesMm[1]) - 120.0) < 1e-9 && abs(d(s.verticesMm[5], s.verticesMm[0]) - 80.0) < 1e-9, "both edges are exactly their readings (F5)")
            assertEquals(AdjustmentKind.PER_AXIS, s.adjustment!!.kind); assertEquals(AdjustmentLevel.SILENT, s.adjustment!!.level)
            assertEquals(ValueClass.ESTIMATED, s.valueClass); assertTrue(s.uncertainty.isPlaceholder && s.straightAboveAssumed)
            assertTrue(s.checkDisagreementPercent!! < 1.0); assertEquals(listOf("a", "b"), s.readingIds)
            assertTrue("reading a" in s.basis && "reading b" in s.basis && "ASSUMED taken from straight above" in s.basis && "Proposed" in s.basis, s.basis)
        }
    }

    @Test fun polygonCheckReadingThatDisagreesRefusesWithThePercent() {
        val o = outline(lMm.through(View(17.0, rotDeg = 33.0)))
        // Above the upper limit: refused with the number, as before F5 (the limit moved from 3 to 15 percent for edges that are square).
        val bad = assertIs<TapScaleResult.Refused>(OutlineScale.fromStraightAbove(o, 0, reading("a", 120.0), 5, reading("b", 100.0)))
        assertEquals(ScaleRefusal.READINGS_AND_TAPS_DISAGREE, bad.reason)
        assertTrue(abs(bad.disagreementPercent!! - 20.0) < 0.01, "${bad.disagreementPercent}") // 80 tapped against 100 read
        assertTrue("20.0 %" in bad.message && "15.0 %" in bad.message && "different edges" in bad.message, bad.message)
        // 80 tapped against 84 read (4.76 %) was refused before F5; now the outline is adjusted and a notice is needed.
        val adjusted = assertIs<TapScaleResult.Ok<ScaledOutline>>(OutlineScale.fromStraightAbove(o, 0, reading("a", 120.0), 5, reading("b", 84.0))).value
        assertTrue(abs(adjusted.adjustment!!.disagreementPercent - 4.76) < 0.01); assertEquals(AdjustmentLevel.NOTICE, adjusted.adjustment!!.level)
        assertIs<TapScaleResult.Ok<ScaledOutline>>(OutlineScale.fromStraightAbove(o, 0, reading("a", 120.0), 5, reading("b", 82.0)))
        // A photo squashed 10 % across (not from straight above) shows up between an edge along and an edge across.
        val squashed = outline(lMm.map { (x, y) -> x to y * 0.9 }.through(View(17.0)))
        // Before F5 that refused; now the taps are stretched back across the scale edge, and every true distance comes back.
        val unsquashed = assertIs<TapScaleResult.Ok<ScaledOutline>>(OutlineScale.fromStraightAbove(squashed, 0, reading("a", 120.0), 5, reading("b", 80.0))).value
        assertTrue(abs(unsquashed.adjustment!!.stretchPercent!! - 100.0 / 9.0) < 1e-6, "${unsquashed.adjustment}")
        for (i in lMm.indices) for (j in lMm.indices) {
            val truth = sqrt((lMm[i].first - lMm[j].first).let { it * it } + (lMm[i].second - lMm[j].second).let { it * it })
            assertTrue(abs(d(unsquashed.verticesMm[i], unsquashed.verticesMm[j]) - truth) < 1e-6, "$i-$j")
        }
        // ... and does not show up in an edge that runs the same way, which is why such a check edge is refused.
        assertEquals(ScaleRefusal.CHECK_EDGE_TOO_PARALLEL, assertIs<TapScaleResult.Refused>(OutlineScale.fromStraightAbove(squashed, 0, reading("a", 120.0), 2, reading("b", 60.0))).reason)
        assertEquals(ScaleRefusal.CHECK_ON_SAME_EDGE, assertIs<TapScaleResult.Refused>(OutlineScale.fromStraightAbove(o, 0, reading("a", 120.0), 0, reading("b", 120.0))).reason)
        assertEquals(ScaleRefusal.NO_SUCH_EDGE, assertIs<TapScaleResult.Refused>(OutlineScale.fromStraightAbove(o, 6, reading("a", 120.0), 5, reading("b", 80.0))).reason)
        assertEquals(3.0, OutlineScale.MAX_CHECK_DISAGREEMENT_PERCENT)
    }

    @Test fun polygonIsStraightenedFromFourReferenceCornersAndTheRestGoThroughTheSameMapping() {
        // A house: a 100 x 60 mm rectangle (vertices 0, 2, 3, 4) with a roof point (vertex 1) 25 mm above the middle of one long side.
        val house = listOf(-50.0 to -30.0, 0.0 to -55.0, 50.0 to -30.0, 50.0 to 30.0, -50.0 to 30.0)
        val ref = listOf(0, 2, 3, 4)
        val long = reading("long", 100.0); val short = reading("short", 60.0)
        for ((rot, tilt) in listOf(0.0 to 0.0, 40.0 to 0.0, 40.0 to 6.0, 130.0 to -5.0)) {
            val o = outline(house.through(View(20.0, rotDeg = rot, tiltDeg = tilt)))
            assertEquals(5, o.vertices.size)
            val s = assertIs<TapScaleResult.Ok<ScaledOutline>>(OutlineScale.fromReferenceRectangle(o, ref, long, short), "rot=$rot tilt=$tilt").value
            // A homography through four coplanar corners is exact for every point of that plane, tilted or not.
            for (i in house.indices) for (j in house.indices) {
                val truth = sqrt((house[i].first - house[j].first).let { it * it } + (house[i].second - house[j].second).let { it * it })
                assertTrue(abs(d(s.verticesMm[i], s.verticesMm[j]) - truth) < 1e-6, "rot=$rot tilt=$tilt $i-$j")
            }
            assertTrue(!s.straightAboveAssumed && s.tilt!!.passes && s.checkDisagreementPercent == null)
            assertEquals(ValueClass.ESTIMATED, s.valueClass); assertTrue(s.uncertainty.isPlaceholder)
            assertTrue("reading short" in s.basis && "reading long" in s.basis && "same homography" in s.basis, s.basis)
        }
        val steep = outline(house.through(View(20.0, tiltDeg = 20.0)))
        assertEquals(ScaleRefusal.OPPOSITE_SIDES_DIFFER, assertIs<TapScaleResult.Refused>(OutlineScale.fromReferenceRectangle(steep, ref, long, short)).reason)
        val flat = outline(house.through(View(20.0)))
        assertEquals(ScaleRefusal.READINGS_AND_TAPS_DISAGREE, assertIs<TapScaleResult.Refused>(OutlineScale.fromReferenceRectangle(flat, ref, long, reading("short", 75.0))).reason)
        // 66 against 60 (9.5 %) is fitted to both readings and reported since F5.
        val fitted = assertIs<TapScaleResult.Ok<ScaledOutline>>(OutlineScale.fromReferenceRectangle(flat, ref, long, reading("short", 66.0))).value
        assertEquals(AdjustmentLevel.NOTICE, fitted.adjustment!!.level); assertTrue("ADJUSTED" in fitted.basis, fitted.basis)
        for (bad in listOf(listOf(0, 2, 3), listOf(0, 2, 2, 4), listOf(0, 3, 2, 4), listOf(0, 2, 3, 9))) {
            assertEquals(ScaleRefusal.BAD_REFERENCE_CORNERS, assertIs<TapScaleResult.Refused>(OutlineScale.fromReferenceRectangle(flat, bad, long, short)).reason, "$bad")
        }
        assertIs<TapScaleResult.Ok<ScaledOutline>>(OutlineScale.fromReferenceRectangle(flat, listOf(3, 4, 0, 2), long, short))
    }
}
