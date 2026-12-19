package io.github.bearyjd.metrologie.perception.shape

import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.core.model.ValueSource
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * F5: the caliper readings adjust the tapped outline (owner decision, 2026-12-19). Synthetic taps only: points computed from a known
 * shape, turned and squashed by known amounts. No real photo and no real finger, so these tests show that the arithmetic does what
 * it says; they say nothing about accuracy on a device, and nothing was printed.
 */
class OutlineAdjustmentTest {
    private fun reading(id: String, mm: Double, c: Confirmation = Confirmation.CONFIRMED_BY_USER, s: ValueSource = ValueSource.INSTRUMENT) = CaliperReading(id, mm, c, s)
    private fun outline(taps: List<TapPoint>): TapOutline = assertIs<OutlineResult.Ok>(OutlineFromTaps.build(taps, 4000, 4000), "taps=$taps").outline
    private fun d(a: PointMm, b: PointMm) = sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y))
    private fun dist(a: Pair<Double, Double>, b: Pair<Double, Double>) = sqrt((a.first - b.first) * (a.first - b.first) + (a.second - b.second) * (a.second - b.second))
    private fun ok(r: TapScaleResult<ScaledOutline>): ScaledOutline = assertIs<TapScaleResult.Ok<ScaledOutline>>(r, "$r").value
    private fun refused(r: TapScaleResult<ScaledOutline>): TapScaleResult.Refused = assertIs<TapScaleResult.Refused>(r, "$r")

    /**
     * Object millimetres to picture pixels: the object is squashed to [across] of its size along its own y (as a photo tilted about
     * the object's x axis does, without perspective), then turned by [rotDeg] in the picture.
     */
    private fun List<Pair<Double, Double>>.photographed(pxPerMm: Double, rotDeg: Double, across: Double): List<TapPoint> {
        val r = rotDeg * PI / 180
        return map { (x, y) -> val ys = y * across; TapPoint(2000 + pxPerMm * (x * cos(r) - ys * sin(r)), 2000 + pxPerMm * (x * sin(r) + ys * cos(r))) }
    }

    /** An eight-corner outline: a 155.47 by 75.5 mm body with two corners cut off. Edge 0 is the long side, edge 7 the short side. */
    private val body = listOf(-77.735 to -37.75, 77.735 to -37.75, 77.735 to 20.0, 60.0 to 37.75, 20.0 to 37.75, 10.0 to 30.0, -60.0 to 30.0, -77.735 to 37.75)
    private val a = reading("m-a", 155.47)
    private val b = reading("m-b", 75.5)

    @Test fun theRealRunOf6Point6PercentIsAdjustedAndBothEdgesEqualTheirReadingsExactly() {
        // The run of 2026-12-19: edge A 155.47 mm, edge B 75.5 mm, an eight-corner outline, 6.6 % apart; it was refused then.
        // The taps of that run were not kept, so this is a synthetic outline squashed so that the same number comes out.
        val o = outline(body.photographed(12.0, 0.0, 1 - 0.066))
        assertEquals(8, o.vertices.size); assertIs<BoxShape.NotABox>(BoxFit.classify(o))
        val s = ok(OutlineScale.fromStraightAbove(o, 0, a, 7, b))
        val adj = assertNotNull(s.adjustment)
        assertEquals(AdjustmentKind.PER_AXIS, adj.kind); assertEquals(AdjustmentLevel.NOTICE, adj.level)
        assertTrue(abs(adj.disagreementPercent - 6.6) < 1e-6, "${adj.disagreementPercent}")
        assertTrue(abs(s.checkDisagreementPercent!! - 6.6) < 1e-6)
        assertTrue(abs(adj.stretchPercent!! - (1 / (1 - 0.066) - 1) * 100) < 1e-6, "stretched by the inverse of the squash: ${adj.stretchPercent}")
        assertEquals(155.47, d(s.verticesMm[0], s.verticesMm[1]), 1e-9); assertEquals(75.5, d(s.verticesMm[7], s.verticesMm[0]), 1e-9)
        // Every other point moved with the same two scales: the object as it was before the squash comes back.
        for (i in body.indices) for (j in body.indices) assertEquals(dist(body[i], body[j]), d(s.verticesMm[i], s.verticesMm[j]), 1e-6, "$i-$j")
        // Honest labels: a derived estimate, never a measurement.
        assertEquals(ValueClass.ESTIMATED, s.valueClass); assertTrue(s.uncertainty.isPlaceholder && s.straightAboveAssumed)
        for (part in listOf("ESTIMATED", "not measured", "ADJUSTED to the two confirmed readings", "not a measurement", "reading m-a", "reading m-b", "6.6 %", "stretched by 7.1 %", "PLACEHOLDER", "ASSUMED")) {
            assertTrue(part in s.basis, "$part missing in: ${s.basis}")
        }
        assertEquals(listOf("m-a", "m-b"), s.readingIds)
    }

    @Test fun perAxisScaleOnATurnedAndTiltedBox() {
        // A plain box tapped with a fifth point so that it is not read as a box, turned in the picture and tilted about its long side.
        val shape = listOf(-60.0 to -40.0, 60.0 to -40.0, 60.0 to 40.0, 0.0 to 50.0, -60.0 to 40.0)
        for (rot in listOf(0.0, 27.0, 90.0, 203.0)) for (across in listOf(0.88, 0.95, 1.0, 1.1)) {
            val o = outline(shape.photographed(15.0, rot, across))
            val s = ok(OutlineScale.fromStraightAbove(o, 0, reading("a", 120.0), 1, reading("b", 80.0)))
            assertEquals(120.0, d(s.verticesMm[0], s.verticesMm[1]), 1e-9, "rot=$rot across=$across"); assertEquals(80.0, d(s.verticesMm[1], s.verticesMm[2]), 1e-9, "rot=$rot across=$across")
            for (i in shape.indices) for (j in shape.indices) assertEquals(dist(shape[i], shape[j]), d(s.verticesMm[i], s.verticesMm[j]), 1e-6, "rot=$rot across=$across $i-$j")
            val adj = s.adjustment!!
            assertEquals(AdjustmentKind.PER_AXIS, adj.kind); assertEquals(90.0, adj.edgeAngleDeg!!, 1e-6)
            assertEquals((1 / across - 1) * 100, adj.stretchPercent!!, 1e-6)
            assertEquals(adj.mmPerPxAlong!! * (1 + adj.stretchPercent!! / 100), adj.mmPerPxAcross!!, 1e-12)
            // No turn and no mirror: the result keeps the picture's axes, so a point of the picture is where its mark will be put.
            val map = assertNotNull(s.pictureToMm)
            assertEquals(map.xy, map.yx); assertTrue(map.xx > 0 && map.yy > 0 && map.xx * map.yy - map.xy * map.yx > 0)
            o.vertices.forEachIndexed { i, v -> assertEquals(s.verticesMm[i], map.toMm(v)) }
            assertTrue(s.verticesMm.all { it.x.isFinite() && it.y.isFinite() })
        }
    }

    @Test fun upToThreePercentIsAdjustedSilentlyAndStillReported() {
        val o = outline(body.photographed(12.0, 15.0, 0.98))
        val s = ok(OutlineScale.fromStraightAbove(o, 0, a, 7, b))
        assertEquals(AdjustmentLevel.SILENT, s.adjustment!!.level); assertEquals(2.0, s.adjustment!!.disagreementPercent, 1e-6)
        assertEquals(155.47, d(s.verticesMm[0], s.verticesMm[1]), 1e-9); assertEquals(75.5, d(s.verticesMm[7], s.verticesMm[0]), 1e-9)
        assertTrue("ADJUSTED" in s.basis && "2.0 %" in s.basis && "a point may be off" !in s.basis, s.basis)
        // The three limits are ASSUMED numbers and are pinned here so that changing one is a visible decision.
        assertEquals(3.0, OutlineAdjustment.SILENT_PERCENT); assertEquals(15.0, OutlineAdjustment.MAX_PERCENT); assertEquals(15.0, OutlineAdjustment.PERPENDICULAR_TOLERANCE_DEG)
        assertEquals(AdjustmentLevel.SILENT, OutlineAdjustment(AdjustmentKind.PER_AXIS, 3.0, 3.0, 1.0, 1.03, 90.0).level)
        assertEquals(AdjustmentLevel.NOTICE, OutlineAdjustment(AdjustmentKind.PER_AXIS, 3.01, 3.0, 1.0, 1.03, 90.0).level)
    }

    @Test fun aboveTheUpperLimitItRefusesBecauseTheReadingsAndTheTapsProbablyDescribeDifferentEdges() {
        val o = outline(body.photographed(12.0, 15.0, 1.0))
        // Just inside: adjusted with a notice. Just outside: refused with the number and the limit.
        assertEquals(AdjustmentLevel.NOTICE, ok(OutlineScale.fromStraightAbove(o, 0, a, 7, reading("m-b", 75.5 / 0.86))).adjustment!!.level)
        val r = refused(OutlineScale.fromStraightAbove(o, 0, a, 7, reading("m-b", 75.5 / 0.84)))
        assertEquals(ScaleRefusal.READINGS_AND_TAPS_DISAGREE, r.reason); assertEquals(16.0, r.disagreementPercent!!, 1e-6)
        assertTrue("16.0 %" in r.message && "15.0 %" in r.message && "different edges" in r.message, r.message)
        // The two readings swapped (the reading of the long side given for the short one) are far outside.
        val swapped = refused(OutlineScale.fromStraightAbove(o, 0, reading("m-b", 75.5), 7, reading("m-a", 155.47)))
        assertEquals(ScaleRefusal.READINGS_AND_TAPS_DISAGREE, swapped.reason)
    }

    @Test fun edgesThatAreNotRoughlySquareFallBackToOneScaleAndKeepTheCheck() {
        // Edge 2 of this outline runs 45 degrees to edge 0: far enough to check the scale, not square enough to set a second one.
        val shape = listOf(-60.0 to -40.0, 60.0 to -40.0, 60.0 to 0.0, 20.0 to 40.0, -60.0 to 40.0)
        val o = outline(shape.photographed(15.0, 10.0, 1.0))
        val slant = sqrt(3200.0)
        val s = ok(OutlineScale.fromStraightAbove(o, 0, reading("a", 120.0), 2, reading("b", slant * 1.02)))
        val adj = s.adjustment!!
        assertEquals(AdjustmentKind.UNIFORM_CHECKED, adj.kind); assertEquals(45.0, adj.edgeAngleDeg!!, 1e-6); assertEquals(0.0, adj.stretchPercent)
        assertEquals(adj.mmPerPxAlong, adj.mmPerPxAcross); assertEquals(AdjustmentLevel.SILENT, adj.level)
        // One scale: the first edge is its reading, the second is NOT forced to its own, and every distance is the tapped one.
        assertEquals(120.0, d(s.verticesMm[0], s.verticesMm[1]), 1e-9); assertEquals(slant, d(s.verticesMm[2], s.verticesMm[3]), 1e-6)
        for (i in shape.indices) for (j in shape.indices) assertEquals(dist(shape[i], shape[j]), d(s.verticesMm[i], s.verticesMm[j]), 1e-6)
        assertTrue("checked against confirmed reading b" in s.basis && "not adjusted to the second reading" in s.basis && "ADJUSTED" !in s.basis, s.basis)
        // And the check still refuses above 3 percent, with the reason that nothing was adjusted.
        val r = refused(OutlineScale.fromStraightAbove(o, 0, reading("a", 120.0), 2, reading("b", slant * 1.066)))
        assertEquals(ScaleRefusal.READINGS_AND_TAPS_DISAGREE, r.reason)
        assertTrue("3.0 %" in r.message && "45.0 degrees" in r.message && "not close enough to a right angle" in r.message, r.message)
        // Just inside and just outside the tolerance of 15 degrees from a right angle.
        fun leaning(deg: Double): TapOutline {
            val t = deg * PI / 180
            return outline(listOf(-60.0 to -40.0, 60.0 to -40.0, 60.0 + 80 * cos(t) to -40.0 + 80 * sin(t), 0.0 to 70.0, -60.0 to 40.0).photographed(15.0, 0.0, 1.0))
        }
        assertEquals(AdjustmentKind.PER_AXIS, ok(OutlineScale.fromStraightAbove(leaning(76.0), 0, reading("a", 120.0), 1, reading("b", 84.0))).adjustment!!.kind)
        val inside = ok(OutlineScale.fromStraightAbove(leaning(76.0), 0, reading("a", 120.0), 1, reading("b", 84.0)))
        assertEquals(120.0, d(inside.verticesMm[0], inside.verticesMm[1]), 1e-9); assertEquals(84.0, d(inside.verticesMm[1], inside.verticesMm[2]), 1e-9)
        assertEquals(ScaleRefusal.READINGS_AND_TAPS_DISAGREE, refused(OutlineScale.fromStraightAbove(leaning(74.0), 0, reading("a", 120.0), 1, reading("b", 84.0))).reason)
        assertEquals(AdjustmentKind.UNIFORM_CHECKED, ok(OutlineScale.fromStraightAbove(leaning(74.0), 0, reading("a", 120.0), 1, reading("b", 80.5))).adjustment!!.kind)
    }

    /** A house shape: a 100 mm base (edge 0), two 30 mm walls square to it (edges 1 and 4) and two roof slants of 99.9 mm at 60 degrees (edges 2 and 3). */
    private val house = listOf(-50.0 to 0.0, 50.0 to 0.0, 50.0 to 30.0, 0.0 to 116.5, -50.0 to 30.0)

    @Test fun theSuggestedSecondEdgeIsASquareOneEvenWhenASlantedEdgeIsLongerSoTheDefaultPathAdjusts() {
        // Review finding on F5: length times sine picked the roof slant (99.9 x 0.87) over the wall (30 x 1), and a slant only checks.
        for (rot in listOf(0.0, 27.0, 90.0, 203.0)) for (across in listOf(0.934, 0.97, 1.0)) {
            val o = outline(house.photographed(15.0, rot, across))
            assertIs<BoxShape.NotABox>(BoxFit.classify(o))
            assertEquals(0, OutlineScale.suggestScaleEdge(o), "rot=$rot across=$across")
            // The two walls are equally long and equally square; which of the two comes out is not pinned.
            val wall = assertNotNull(OutlineScale.suggestCheckEdge(o, 0))
            assertTrue(wall == 1 || wall == 4, "rot=$rot across=$across: a wall, not the longer roof slant, but edge $wall")
            // The default path: no second edge named. First the question names the wall, then the reading on it adjusts the outline.
            val asked = assertIs<TapScaleResult.NeedsReading>(OutlineScale.fromStraightAbove(o, 0, reading("a", 100.0), null, null))
            assertEquals(wall, asked.wanted.edge)
            val s = ok(OutlineScale.fromStraightAbove(o, 0, reading("a", 100.0), wall, reading("b", 30.0)))
            assertEquals(AdjustmentKind.PER_AXIS, s.adjustment!!.kind, "rot=$rot across=$across")
            assertEquals(100.0, d(s.verticesMm[0], s.verticesMm[1]), 1e-9); assertEquals(30.0, d(s.verticesMm[wall], s.verticesMm[(wall + 1) % 5]), 1e-9)
            for (i in house.indices) for (j in house.indices) assertEquals(dist(house[i], house[j]), d(s.verticesMm[i], s.verticesMm[j]), 1e-6, "rot=$rot across=$across $i-$j")
        }
        // The same 6.6 percent on the slant that the old rule suggested is still refused: that is what the default no longer leads to.
        val o = outline(house.photographed(15.0, 0.0, 0.934))
        val slantMm = dist(house[2], house[3])
        val r = refused(OutlineScale.fromStraightAbove(o, 0, reading("a", 100.0), 2, reading("b", slantMm)))
        assertEquals(ScaleRefusal.READINGS_AND_TAPS_DISAGREE, r.reason); assertTrue("not close enough to a right angle" in r.message, r.message)
    }

    @Test fun theRuleOfStepF4IsKeptAsItWasForReadingProjectsThatStoredNoSecondEdge() {
        // Review of PR #134: F4 stored "the suggested edge" as nothing, so a reader of such a record needs F4's own answer.
        for (rot in listOf(0.0, 27.0, 90.0, 203.0)) {
            val o = outline(house.photographed(15.0, rot, 1.0))
            val slant = assertNotNull(OutlineScale.suggestCheckEdgeF4(o, 0))
            assertTrue(slant == 2 || slant == 3, "rot=$rot: F4 suggested a roof slant (99.9 x sin 60 is more than 30), but edge $slant")
        }
        // A 50 mm wall square to the 120 mm base against a 56 mm slant at 65 degrees: 56 x sin 65 = 50.75 is more than 50.
        val q = outline(listOf(0.0 to 0.0, 120.0 to 0.0, 120.0 to 50.0, 23.67 to 50.75).photographed(10.0, 0.0, 1.0))
        assertEquals(3, OutlineScale.suggestCheckEdgeF4(q, 0)); assertEquals(1, OutlineScale.suggestCheckEdge(q, 0))
        // With no edge roughly square both rules are one rule, and with no edge across at all both say so.
        val tri = outline(listOf(0.0 to 0.0, 100.0 to 0.0, 40.0 to 60.0).photographed(10.0, 0.0, 1.0))
        assertEquals(OutlineScale.suggestCheckEdgeF4(tri, 0), OutlineScale.suggestCheckEdge(tri, 0)); assertNotNull(OutlineScale.suggestCheckEdge(tri, 0))
    }

    @Test fun amongSquareEdgesTheLongestIsSuggestedAndWithNoneTheOldRuleStillAnswers() {
        // Two edges square to edge 0, 40 and 80 mm: the longer one (edge 5 of the L).
        val ell = outline(listOf(-60.0 to -40.0, 60.0 to -40.0, 60.0 to 0.0, 0.0 to 0.0, 0.0 to 40.0, -60.0 to 40.0).photographed(15.0, 33.0, 1.0))
        assertEquals(5, OutlineScale.suggestCheckEdge(ell, 0))
        // Just inside the tolerance of 15 degrees counts as square (a wall leaning 76 degrees, 60 mm, against a slant of 96 mm at 39 degrees).
        fun leaning(deg: Double): TapOutline {
            val t = deg * PI / 180
            return outline(listOf(-60.0 to 0.0, 60.0 to 0.0, 60.0 + 60 * cos(t) to 60 * sin(t), 0.0 to 120.0, -90.0 to 60.0).photographed(15.0, 0.0, 1.0))
        }
        for (deg in listOf(76.0, 74.0)) {
            val o = leaning(deg)
            val suggested = assertNotNull(OutlineScale.suggestCheckEdge(o, 0), "deg=$deg")
            val squareEdges = (1 until o.edgeCount).filter { OutlineScale.roughlySquare(o, 0, it) }
            // The suggestion and the adjustment use one test: whenever an edge is roughly square the suggested one is, and it adjusts.
            if (deg == 76.0) { assertEquals(listOf(1), squareEdges); assertEquals(1, suggested) } else assertEquals(emptyList(), squareEdges)
            val kind = ok(OutlineScale.fromStraightAbove(o, 0, reading("a", 120.0), suggested, reading("b", o.edgeLengthPx(suggested) / 15.0))).adjustment!!.kind
            assertEquals(if (squareEdges.isEmpty()) AdjustmentKind.UNIFORM_CHECKED else AdjustmentKind.PER_AXIS, kind, "deg=$deg")
        }
        // No edge roughly square: the old rule, long and as square as possible among those at least 30 degrees off.
        val none = outline(listOf(-60.0 to 0.0, 60.0 to 0.0, 90.0 to 40.0, 0.0 to 90.0, -90.0 to 40.0).photographed(15.0, 10.0, 1.0))
        assertTrue((1..4).none { OutlineScale.roughlySquare(none, 0, it) })
        assertTrue(OutlineScale.suggestCheckEdge(none, 0) in setOf(1, 4), "53 degrees and 50 mm (edges 2 and 5) beats 29 degrees and 103 mm, which is too parallel to count")
        // No edge far enough off at all: no suggestion, as before.
        val flat = outline(listOf(-100.0 to 0.0, 100.0 to 0.0, 0.0 to 20.0).photographed(15.0, 0.0, 1.0))
        assertEquals(null, OutlineScale.suggestCheckEdge(flat, 0))
    }

    @Test fun theSameReadingForBothEdgesAndBadReadingsAreAnsweredWithTypedResultsAndNoSize() {
        val o = outline(body.photographed(12.0, 15.0, 0.95))
        // One measurement cannot be two edges (the rule of F2): a typed "needs a reading", never a size.
        val same = assertIs<TapScaleResult.NeedsReading>(OutlineScale.fromStraightAbove(o, 0, a, 7, a.copy()))
        assertEquals(7, same.wanted.edge); assertTrue("same measurement" in same.message, same.message)
        for (bad in listOf(Double.NaN, 0.0, -75.5, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertEquals(7, assertIs<TapScaleResult.NeedsReading>(OutlineScale.fromStraightAbove(o, 0, a, 7, reading("m-b", bad)), "second reading $bad").wanted.edge)
            assertEquals(0, assertIs<TapScaleResult.NeedsReading>(OutlineScale.fromStraightAbove(o, 0, reading("m-a", bad), 7, b), "first reading $bad").wanted.edge)
        }
        assertIs<TapScaleResult.NeedsReading>(OutlineScale.fromStraightAbove(o, 0, a, 7, null))
        assertIs<TapScaleResult.NeedsReading>(OutlineScale.fromStraightAbove(o, 0, a, 7, b.copy(confirmation = Confirmation.PROPOSED)))
        assertIs<TapScaleResult.NeedsReading>(OutlineScale.fromStraightAbove(o, 0, a, 7, b.copy(source = ValueSource.USER_ASSUMPTION)))
        // Readings so large or so small that the arithmetic leaves the number range: refused or adjusted, never NaN or infinity in a result.
        for ((x, y) in listOf(1e308 to 1e308, 1e200 to 0.5e200, Double.MAX_VALUE to Double.MAX_VALUE / 2, 1e-300 to 0.5e-300, Double.MIN_VALUE to Double.MIN_VALUE)) {
            when (val r = OutlineScale.fromStraightAbove(o, 0, reading("m-a", x), 7, reading("m-b", y))) {
                is TapScaleResult.Ok -> {
                    assertTrue(r.value.verticesMm.all { it.x.isFinite() && it.y.isFinite() }, "$x $y")
                    val adj = r.value.adjustment!!
                    assertTrue(adj.disagreementPercent.isFinite() && adj.stretchPercent!!.isFinite() && adj.mmPerPxAlong!!.isFinite() && adj.mmPerPxAcross!!.isFinite(), "$x $y $adj")
                    assertTrue(r.value.uncertainty.standard.isFinite(), "$x $y")
                }
                is TapScaleResult.Refused -> assertTrue(r.disagreementPercent?.isFinite() ?: true, "$x $y $r")
                is TapScaleResult.NeedsReading -> Unit
            }
        }
    }

    @Test fun theRawTapsAreNotChangedByTheAdjustment() {
        val taps = body.photographed(12.0, 15.0, 0.9)
        val copy = taps.map { it.copy() }
        val o = outline(taps)
        val before = o.vertices.toList()
        ok(OutlineScale.fromStraightAbove(o, 0, a, 7, b))
        assertEquals(copy, taps); assertEquals(copy, o.taps); assertEquals(before, o.vertices)
    }
}
