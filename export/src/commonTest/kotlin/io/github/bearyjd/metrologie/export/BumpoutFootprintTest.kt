package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.ValueSource
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Step F6 (ADR-0017, note of 2026-12-19): a box dragged over the visible plug is accepted, and a typed protrusion above 20 mm is
 * accepted after a check of the unit. The sizes are the ones of the owner's run of that day, used as test inputs: side A 155.47 mm,
 * side B 75.5 mm, height 8.3 mm, plug 22.27 mm as typed. Nothing has been printed and no fit is claimed; these tests show that the
 * generator accepts the input and builds a closed mesh of the stated size, nothing more.
 */
class BumpoutFootprintTest {
    private val len = 155.47; private val wid = 75.5; private val thick = 8.3; private val plug = 22.27
    private val clear = CaseDesign.BUMP_CLEARANCE
    private fun sha(b: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun sketch(vararg b: CaseBumpout) = CaseSketch(0.0, emptyList(), b.toList())
    private fun probs(b: CaseBumpout) = sketch(b).problems(len, wid)

    /** One edge: a box on the object touching the edge, one across the edge, one only over the visible plug outside it. All 12 mm wide along the edge. */
    private class Trio(val side: Side, val on: CaseBumpout, val across: CaseBumpout, val over: CaseBumpout)
    private fun trios(p: Double = 4.0, checked: Boolean = false): List<Trio> {
        fun b(x0: Double, y0: Double, x1: Double, y1: Double) = CaseBumpout(BumpoutKind.EDGE, x0, y0, x1, y1, p, checked)
        val hl = len / 2; val hw = wid / 2
        return listOf(
            // the picture's bottom edge (y = +width / 2): the plug is drawn below it
            Trio(Side.BOTTOM, b(-6.0, hw - 5, 6.0, hw), b(-6.0, hw - 2, 6.0, hw + 22), b(-6.0, hw + 0.5, 6.0, hw + 22)),
            Trio(Side.TOP, b(-6.0, -hw, 6.0, -hw + 5), b(-6.0, -hw - 22, 6.0, -hw + 2), b(-6.0, -hw - 22, 6.0, -hw - 0.5)),
            Trio(Side.LEFT, b(-hl, -6.0, -hl + 5, 6.0), b(-hl - 22, -6.0, -hl + 2, 6.0), b(-hl - 22, -6.0, -hl - 0.5, 6.0)),
            Trio(Side.RIGHT, b(hl - 5, -6.0, hl, 6.0), b(hl - 2, -6.0, hl + 22, 6.0), b(hl + 0.5, -6.0, hl + 22, 6.0)),
        )
    }

    @Test fun aBoxDrawnOnlyOverTheVisiblePlugIsAcceptedOnEverySideAndGivesTheFootprintOfABoxOnTheEdge() {
        for (t in trios()) {
            val want = bumpPlacement(t.on, len, wid)
            assertEquals(t.side, want.side)
            for ((name, box) in listOf("on the edge" to t.on, "across the edge" to t.across, "over the plug" to t.over)) {
                assertEquals(emptyList(), probs(box), "${t.side} $name")
                val p = bumpPlacement(box, len, wid)
                assertEquals(t.side, p.side, "${t.side} $name: the edge")
                assertEquals(want.lo, p.lo, 0.0, "${t.side} $name: footprint start"); assertEquals(want.hi, p.hi, 0.0, "${t.side} $name: footprint end")
                assertEquals(12.0, p.hi - p.lo, 1e-12, "${t.side} $name: the footprint is the extent along the edge")
            }
            // the box over the plug has its centre outside the object; that was the refusal of the owner's run
            val c = t.over
            assertTrue(abs((c.x0 + c.x1) / 2) > len / 2 || abs((c.y0 + c.y1) / 2) > wid / 2, "${t.side}: centre outside")
        }
    }

    @Test fun theCaseIsTheSameWhereverTheBoxLiesAcrossTheEdge() {
        // The same bytes: how far the box reaches across the edge is not used, only its extent along it. Coarse step to keep the test short.
        for (t in trios()) {
            val want = sha(Stl.binary(CaseMesh.build(len, wid, thick, sketch(t.on), stepMm = 0.6, simplify = false), "x"))
            assertEquals(want, sha(Stl.binary(CaseMesh.build(len, wid, thick, sketch(t.across), stepMm = 0.6, simplify = false), "x")), "${t.side} across")
            assertEquals(want, sha(Stl.binary(CaseMesh.build(len, wid, thick, sketch(t.over), stepMm = 0.6, simplify = false), "x")), "${t.side} over the plug")
        }
        val model = modelOf(io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects.block())
        // the script places the bulge by the same rule: only the comment-free geometry lines are compared through the whole text
        val on = CaseBumpout(BumpoutKind.EDGE, -5.0, 20.0, 5.0, 25.0, 4.5); val over = on.copy(y0 = 25.5, y1 = 40.0)
        assertEquals(Scripts.phoneCaseOpenScad(model, CaseSketch(9.0, emptyList(), listOf(on))), Scripts.phoneCaseOpenScad(model, CaseSketch(9.0, emptyList(), listOf(over))))
    }

    @Test fun aBoxThatMeetsNoEdgeIsRefusedAndToldWhatToDo() {
        val hw = wid / 2; val hl = len / 2
        fun b(x0: Double, y0: Double, x1: Double, y1: Double) = CaseBumpout(BumpoutKind.EDGE, x0, y0, x1, y1, 4.0)
        val cases = listOf(
            "far below the bottom edge" to b(-6.0, hw + 10, 6.0, hw + 30),
            "far beyond the end" to b(hl + 30, -6.0, hl + 50, 6.0),
            "in the middle of the object" to b(-6.0, -5.0, 6.0, 5.0),
            "on the object, ending short of the edge" to b(-6.0, hw - 15, 6.0, hw - 4),
        )
        for ((name, box) in cases) {
            val p = probs(box).single()
            assertTrue(p.contains("is not at an edge of the phone"), "$name: $p")
            assertTrue(p.contains("drag the box over the place where the plug meets the edge of the phone") && p.contains("the box may reach past the edge"), "$name: $p")
        }
        assertTrue(probs(cases[0].second).single().contains("10 mm away from the nearest edge"))
        assertTrue(probs(cases[3].second).single().contains("4 mm short of the nearest edge"))
        // just within the slack on either side of the edge: accepted, as a box on the object was before
        assertEquals(emptyList(), probs(b(-6.0, hw + CaseSketch.EDGE_SLACK, 6.0, hw + 20)))
        assertEquals(emptyList(), probs(b(-6.0, hw - 10, 6.0, hw - CaseSketch.EDGE_SLACK)))
        // off a corner, beside the end of the edge: refused, a bump-out is built on one edge
        assertTrue(probs(b(hl + 4, hw + 0.5, hl + 14, hw + 20)).single().contains("runs past the end of the edge"))
        // the count rule is unchanged
        val over = b(-6.0, hw + 0.5, 6.0, hw + 22)
        assertTrue(sketch(over, over).problems(len, wid).any { it.contains("more than ${CaseSketch.MAX_BUMPOUTS}") })
        // a refused box never gives a plain case
        kotlin.test.assertFailsWith<ExportRefused> { CaseMesh.build(len, wid, thick, sketch(cases[0].second)) }
    }

    @Test fun aPortOnTheSameStretchOfTheEdgeIsRefusedWhereverTheBumpoutBoxLiesAcrossTheEdge() {
        // The plug sits in the port. The port is drawn on the phone, the plug box on the phone, across the edge or only over the
        // visible plug: the opening and the bulge would be built on the same stretch of the same wall, so all three are refused.
        val hl = len / 2; val hw = wid / 2
        fun ports(side: Side, lo: Double, hi: Double): List<CaseCutout> = when (side) {
            // fully on the phone and touching the edge; reaching 1 mm past it; on the phone, 2 mm in from the edge
            Side.BOTTOM -> listOf(CaseCutout(CutoutRole.PORT, lo, hw - 2, hi, hw), CaseCutout(CutoutRole.PORT, lo, hw - 2, hi, hw + 1), CaseCutout(CutoutRole.PORT, lo, hw - 4, hi, hw - 2))
            Side.TOP -> listOf(CaseCutout(CutoutRole.PORT, lo, -hw, hi, -hw + 2), CaseCutout(CutoutRole.PORT, lo, -hw - 1, hi, -hw + 2), CaseCutout(CutoutRole.PORT, lo, -hw + 2, hi, -hw + 4))
            Side.LEFT -> listOf(CaseCutout(CutoutRole.PORT, -hl, lo, -hl + 2, hi), CaseCutout(CutoutRole.PORT, -hl - 1, lo, -hl + 2, hi), CaseCutout(CutoutRole.PORT, -hl + 2, lo, -hl + 4, hi))
            Side.RIGHT -> listOf(CaseCutout(CutoutRole.PORT, hl - 2, lo, hl, hi), CaseCutout(CutoutRole.PORT, hl - 1, lo, hl + 1, hi), CaseCutout(CutoutRole.PORT, hl - 4, lo, hl - 2, hi))
        }
        for (t in trios()) for ((name, box) in listOf("on the edge" to t.on, "across the edge" to t.across, "over the plug" to t.over)) {
            for (port in ports(t.side, 0.0, 8.0)) { // the bump-out runs from -6 to 6 along the edge
                val p = CaseSketch(0.0, listOf(port), listOf(box)).problems(len, wid)
                assertEquals(1, p.size, "${t.side} $name $port: $p"); assertTrue(p.single().contains("bump-out 1 overlaps cut-out 1 (PORT): move one of them"), p.single())
                kotlin.test.assertFailsWith<ExportRefused> { CaseMesh.build(len, wid, thick, CaseSketch(0.0, listOf(port), listOf(box))) }
            }
            // beside the bump-out on the same edge, and at the same place on another edge: not an overlap
            for (port in ports(t.side, 6.0, 12.0) + ports(t.side, -20.0, -6.0)) assertEquals(emptyList(), CaseSketch(0.0, listOf(port), listOf(box)).problems(len, wid), "${t.side} $name beside $port")
        }
        val over = trios()[0].over // below the bottom edge, -6..6 along it
        assertEquals(emptyList(), CaseSketch(0.0, ports(Side.TOP, 0.0, 8.0).take(1), listOf(over)).problems(len, wid))
        // a camera opening goes through the back, not through the wall: only the drawn boxes count for it
        assertEquals(emptyList(), CaseSketch(0.0, listOf(CaseCutout(CutoutRole.CAMERA, 0.0, hw - 6, 8.0, hw - 1)), listOf(over)).problems(len, wid))
        assertTrue(CaseSketch(0.0, listOf(CaseCutout(CutoutRole.CAMERA, 0.0, hw - 6, 8.0, hw - 1)), listOf(trios()[0].on)).problems(len, wid).single().contains("overlaps cut-out 1 (CAMERA)"))
        // a box that meets no edge gets its own refusal only, not an overlap with a port it is nowhere near
        val far = CaseBumpout(BumpoutKind.EDGE, -6.0, hw + 10, 6.0, hw + 30, 4.0)
        assertTrue(CaseSketch(0.0, ports(Side.BOTTOM, 0.0, 8.0).take(1), listOf(far)).problems(len, wid).single().contains("is not at an edge of the phone"))
        // while a sketch is saved before the phone is measured, the edge is not known: only the drawn boxes count
        assertEquals(emptyList(), CaseSketch(0.0, ports(Side.BOTTOM, 0.0, 8.0).take(1), listOf(over)).problems(1000.0, 1000.0, dimensionFree = true))
    }

    @Test fun onAnOutlineAPortOnTheSameStretchOfTheEdgeIsRefusedWhereverTheBumpoutBoxLies() {
        val house = outline(-30.0, 20.0, -30.0, -5.0, 0.0, -25.0, 30.0, -5.0, 30.0, 20.0)
        fun b(x0: Double, y0: Double, x1: Double, y1: Double) = CaseBumpout(BumpoutKind.EDGE, x0, y0, x1, y1, 4.0)
        val boxes = listOf(b(-6.0, 15.0, 6.0, 20.0), b(-6.0, 18.0, 6.0, 42.0), b(-6.0, 20.5, 6.0, 42.0)) // on, across, over the plug
        val port = CaseCutout(CutoutRole.PORT, 0.0, 18.0, 8.0, 20.0) // fully on the object, at the bottom edge
        val beside = CaseCutout(CutoutRole.PORT, 10.0, 18.0, 16.0, 20.0)
        assertEquals(emptyList(), house.problems(listOf(port))); assertEquals(emptyList(), house.problems(listOf(beside)))
        for (x in boxes) {
            val p = house.problems(listOf(port), listOf(x))
            assertEquals(1, p.size, "$x: $p"); assertTrue(p.single().contains("bump-out 1 overlaps cut-out 1 (PORT): move one of them"), p.single())
            kotlin.test.assertFailsWith<ExportRefused> { CaseMesh.buildOutline(house, listOf(port), listOf(x)) }
            assertEquals(emptyList(), house.problems(listOf(beside), listOf(x)), "$x beside")
        }
        // a port on another edge (the left wall) is not an overlap
        assertEquals(emptyList(), house.problems(listOf(CaseCutout(CutoutRole.PORT, -30.0, 4.0, -28.0, 12.0)), listOf(boxes[2])))
    }

    @Test fun theOldCeilingIsAQuestionAndTheHardLimitStillRefuses() {
        assertEquals(20.0, CaseSketch.PROTRUSION_CHECK_ABOVE); assertEquals(80.0, CaseSketch.MAX_PROTRUSION); assertEquals(0.5, CaseSketch.MIN_PROTRUSION)
        val st = CaseSketch::protrusionStatus
        assertEquals(ProtrusionStatus.NEEDS_UNIT_CHECK, st(plug))
        assertEquals(ProtrusionStatus.PLAIN, st(20.0)); assertEquals(ProtrusionStatus.NEEDS_UNIT_CHECK, st(20.01))
        assertEquals(ProtrusionStatus.PLAIN, st(0.5)); assertEquals(ProtrusionStatus.TOO_SMALL, st(0.4)); assertEquals(ProtrusionStatus.TOO_SMALL, st(-3.0)); assertEquals(ProtrusionStatus.TOO_SMALL, st(0.0))
        assertEquals(ProtrusionStatus.NEEDS_UNIT_CHECK, st(80.0)); assertEquals(ProtrusionStatus.TOO_LARGE, st(80.01)); assertEquals(ProtrusionStatus.TOO_LARGE, st(2227.0))
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) assertEquals(ProtrusionStatus.NOT_A_NUMBER, st(bad))

        fun at(p: Double, checked: Boolean = false) = probs(trios(p, checked)[0].over)
        // the owner's plug: refused until the unit is confirmed, with a sentence that says where to confirm it; accepted after
        val ask = at(plug).single()
        assertTrue(ask.contains("typed as 22.27") && ask.contains("more than 20 mm") && ask.contains(CaseSketch.UNIT_CHECK_PHRASE), ask)
        assertEquals(emptyList(), at(plug, checked = true))
        // 20 mm exactly as before: no question, and the confirmation changes nothing about it
        assertEquals(emptyList(), at(20.0)); assertEquals(emptyList(), at(20.0, checked = true)); assertEquals(emptyList(), at(0.5))
        assertEquals(emptyList(), at(80.0, checked = true))
        // refused whatever was confirmed
        for (checked in listOf(false, true)) {
            assertTrue(at(0.4, checked).single().contains("between 0.5 and 80 mm (typed 0.4)"), at(0.4, checked).toString())
            assertTrue(at(80.01, checked).single().let { it.contains("between 0.5 and 80 mm") && it.contains("typing slip") }, at(80.01, checked).toString())
            assertTrue(at(-2.0, checked).single().contains("between 0.5 and 80 mm"))
            assertTrue(at(Double.NaN, checked).single().contains("not a number"))
            assertTrue(at(Double.POSITIVE_INFINITY, checked).single().contains("not a number"))
        }
        // the same limits while a sketch is saved before the object is measured
        assertTrue(sketch(trios(plug)[0].over).problems(1000.0, 1000.0, dimensionFree = true).single().contains(CaseSketch.UNIT_CHECK_PHRASE))
        assertEquals(emptyList(), sketch(trios(plug, true)[0].over).problems(1000.0, 1000.0, dimensionFree = true))
        kotlin.test.assertFailsWith<ExportRefused> { CaseMesh.build(len, wid, thick, sketch(trios(plug)[0].over)) }
        // the export id text of a bump-out without the confirmation is what it was before the confirmation existed
        assertEquals("CaseBumpout(kind=EDGE, x0=-5.0, y0=30.0, x1=5.0, y1=35.0, protrusionMm=4.0)", CaseBumpout(BumpoutKind.EDGE, -5.0, 30.0, 5.0, 35.0, 4.0).toString())
        assertFalse(CaseBumpout(BumpoutKind.EDGE, -5.0, 30.0, 5.0, 35.0, plug, true).toString() == CaseBumpout(BumpoutKind.EDGE, -5.0, 30.0, 5.0, 35.0, plug).toString())
    }

    @Test fun theOwnersPlugGivesAClosedCaseThatGrowsAtThatEndByTheTypedNumberPlusTheClearance() {
        val plain = CaseMesh.build(len, wid, thick, sketch()).bounds()
        // No bump-out: still the bytes from before bump-outs existed (hash from BumpoutTest, taken on main before step E1).
        assertEquals("a84a335581cc587ae9544b7a82d372e4f5489107060e1f68592da7469edfc3b8", sha(Stl.binary(CaseMesh.build(120.0, 70.0, 8.0), "x")))
        // The plug drawn only over the visible plug, past the short end at the picture's right (x = +length / 2): the case's low-x wall.
        val over = trios(plug, checked = true).single { it.side == Side.RIGHT }.over
        val m = CaseMesh.build(len, wid, thick, sketch(over))
        val rep = m.validate()
        assertTrue(rep.valid && rep.manifold && rep.watertight, rep.problems.joinToString())
        val b = m.bounds()
        assertEquals(plain.min.x - (plug + clear), b.min.x, 0.05, "the end with the plug")
        assertEquals(plain.max.x, b.max.x, 0.05); assertEquals(plain.min.y, b.min.y, 0.05); assertEquals(plain.max.y, b.max.y, 0.05)
        assertEquals(plain.min.z, b.min.z, 0.05); assertEquals(plain.max.z, b.max.z, 0.05)
        // and below the picture's bottom edge (the case's low-y wall), as the E1 test has it for a box on the edge
        val below = trios(plug, checked = true).single { it.side == Side.BOTTOM }.over
        val mb = CaseMesh.build(len, wid, thick, sketch(below))
        assertTrue(mb.validate().let { it.valid && it.manifold && it.watertight })
        assertEquals(plain.min.y - (plug + clear), mb.bounds().min.y, 0.05)
        assertEquals(plain.max.y, mb.bounds().max.y, 0.05); assertEquals(plain.min.x, mb.bounds().min.x, 0.05); assertEquals(plain.max.x, mb.bounds().max.x, 0.05)
    }

    // ------------------------------------------------------------------ the outline case (an object that is not a box)

    private fun reading(id: String, mm: Double) = CaseReading(id, mm, Confirmation.CONFIRMED_BY_USER, ValueSource.INSTRUMENT)
    private fun outline(vararg xy: Double) = CaseOutline((0 until xy.size / 2).map { OutlinePointMm(xy[2 * it], xy[2 * it + 1]) }, reading("m-h", 8.0), listOf(reading("m-len", 60.0)), "test outline")
    private fun span(o: CaseOutline, b: CaseBumpout): Pair<Double, Double> {
        val f = OutlinePlan.of(o, emptyList(), listOf(b)).bumps.single()
        return f.s0 to f.s1
    }

    @Test fun onAnOutlineThatIsNotABoxABoxOverThePlugGivesTheSameFootprintAsOneOnTheEdge() {
        // A house shape, 60 wide and not square: straight bottom edge at picture y = +20, a roof with two slanted edges.
        val house = outline(-30.0, 20.0, -30.0, -5.0, 0.0, -25.0, 30.0, -5.0, 30.0, 20.0)
        fun b(x0: Double, y0: Double, x1: Double, y1: Double, p: Double = 4.0, checked: Boolean = false) = CaseBumpout(BumpoutKind.EDGE, x0, y0, x1, y1, p, checked)
        val on = b(-6.0, 15.0, 6.0, 20.0); val across = b(-6.0, 18.0, 6.0, 42.0); val over = b(-6.0, 20.5, 6.0, 42.0)
        for (x in listOf(on, across, over)) assertEquals(emptyList(), house.problems(bumpouts = listOf(x)), x.toString())
        val want = span(house, on)
        assertEquals(12.0, want.second - want.first, 1e-9)
        for (x in listOf(across, over)) { val s = span(house, x); assertEquals(want.first, s.first, 1e-9); assertEquals(want.second, s.second, 1e-9) }
        // On a slanted edge the same box moved straight out of the edge keeps its span along the edge. The roof edge from (0, -25) to
        // (30, -5) has the outward direction (2, -3) / sqrt(13) in the picture.
        val onRoof = b(11.0, -19.0, 17.0, -13.0)
        val k = 6.0 / kotlin.math.sqrt(13.0)
        val offRoof = b(11.0 + 2 * k, -19.0 - 3 * k, 17.0 + 2 * k, -13.0 - 3 * k)
        assertEquals(emptyList(), house.problems(bumpouts = listOf(onRoof))); assertEquals(emptyList(), house.problems(bumpouts = listOf(offRoof)))
        val a = span(house, onRoof); val c = span(house, offRoof)
        assertEquals(a.first, c.first, 1e-9); assertEquals(a.second, c.second, 1e-9)
        val centre = OutlinePlan.signedDistance(doubleArrayOf(-30.0, -30.0, 0.0, 30.0, 30.0), doubleArrayOf(20.0, -5.0, -25.0, -5.0, 20.0), (offRoof.x0 + offRoof.x1) / 2, (offRoof.y0 + offRoof.y1) / 2)
        assertTrue(centre > 0, "the moved box is centred outside the outline: $centre")

        // far from every edge: refused with what to do
        for (far in listOf(b(-6.0, 30.0, 6.0, 45.0), b(-6.0, -2.0, 6.0, 8.0))) {
            val p = house.problems(bumpouts = listOf(far)).single()
            assertTrue(p.contains("is not at an edge of the outline") && p.contains("drag the box over the place where the plug meets the edge of the outline") && p.contains("may reach past the edge"), p)
        }
        // the limits are the same as for a box
        assertTrue(house.problems(bumpouts = listOf(b(-6.0, 20.5, 6.0, 42.0, plug))).single().contains(CaseSketch.UNIT_CHECK_PHRASE))
        assertTrue(house.problems(bumpouts = listOf(b(-6.0, 20.5, 6.0, 42.0, 0.4))).single().contains("between 0.5 and 80 mm"))
        assertTrue(house.problems(bumpouts = listOf(b(-6.0, 20.5, 6.0, 42.0, 81.0, true))).single().contains("between 0.5 and 80 mm"))

        // the owner's number on the straight edge, drawn over the plug: closed, and longer at that end by the number plus the clearance
        val plain = CaseMesh.buildOutline(house).bounds()
        val m = CaseMesh.buildOutline(house, bumpouts = listOf(b(-6.0, 20.5, 6.0, 42.0, plug, true)))
        val rep = m.validate()
        assertTrue(rep.valid && rep.manifold && rep.watertight, rep.problems.joinToString())
        assertEquals(plain.min.y - (plug + clear), m.bounds().min.y, 0.05)
        assertEquals(plain.max.y, m.bounds().max.y, 0.05); assertEquals(plain.min.x, m.bounds().min.x, 0.05); assertEquals(plain.max.x, m.bounds().max.x, 0.05)
    }
}
