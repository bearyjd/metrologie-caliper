package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Step F7 (ADR-0017, note of 2026-12-19 on the near miss): a bump-out box that misses the edge by more than
 * [CaseSketch.EDGE_SLACK] and at most [CaseSketch.EDGE_NEAR_MISS] is accepted, read exactly as a box on the edge, and a notice says
 * so; distances in the messages have one decimal. The sizes are those of the owner's run of that day, used as test inputs. Both
 * constants are ASSUMED. Nothing has been printed and nothing was run on a device; these tests show what the generator accepts,
 * refuses and says, and that the mesh is closed, nothing more.
 */
class BumpoutNearMissTest {
    private val len = 155.47; private val wid = 75.5; private val thick = 8.3
    private val slack = CaseSketch.EDGE_SLACK; private val near = CaseSketch.EDGE_NEAR_MISS
    private fun sha(b: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun b(x0: Double, y0: Double, x1: Double, y1: Double, p: Double = 4.0) = CaseBumpout(BumpoutKind.EDGE, x0, y0, x1, y1, p)
    private fun sketch(vararg x: CaseBumpout) = CaseSketch(0.0, emptyList(), x.toList())
    private val manyDecimals = Regex("""\d\.\d{2,}""")

    /** A box 12 mm wide in the middle of [side] whose nearest face is [gap] mm outside the edge ([gap] below zero: that far short of it, on the object). */
    private fun at(side: Side, gap: Double, l: Double = len, w: Double = wid): CaseBumpout {
        val hl = l / 2; val hw = w / 2; val deep = 5.0
        val n0 = if (gap >= 0) gap else gap - deep; val n1 = if (gap >= 0) gap + deep else gap // across the edge, positive outward
        return when (side) {
            Side.BOTTOM -> b(-6.0, hw + n0, 6.0, hw + n1)
            Side.TOP -> b(-6.0, -hw - n1, 6.0, -hw - n0)
            Side.RIGHT -> b(hl + n0, -6.0, hl + n1, 6.0)
            Side.LEFT -> b(-hl - n1, -6.0, -hl - n0, 6.0)
        }
    }

    @Test fun theBoxOfTheRunFivePointTwoMillimetresFromTheEdgeIsAcceptedWithANoticeAndBuiltAsABoxOnTheEdge() {
        val hw = wid / 2
        val on = b(-6.0, hw - 5, 6.0, hw); val off = b(-6.0, hw + 5.232393, 6.0, hw + 27.0)
        assertEquals(emptyList(), sketch(off).problems(len, wid))
        assertEquals(emptyList(), sketch(on).notices(len, wid), "a box on the edge needs no notice")
        val n = sketch(off).notices(len, wid).single()
        assertEquals(
            "bump-out 1: the plug box was 5.2 mm from the nearest edge (it lay outside the edge), so the bulge is built at that edge and the width of the box along the edge was used. " +
                "Check that the case bulge is where the plug is. The place and width of the bulge are an estimate from a box dragged on a photo, not a measurement",
            n,
        )
        // no claim of fit or accuracy in the notice
        for (word in listOf("fits", "accurate", "verified", "measured ")) assertFalse(n.contains(word), word)
        // the same edge and the same footprint as the box on the edge
        val want = bumpPlacement(on, len, wid); val got = bumpPlacement(off, len, wid)
        assertEquals(want.side, got.side); assertEquals(want.lo, got.lo, 0.0); assertEquals(want.hi, got.hi, 0.0)
        // the same case, byte for byte, and a closed manifold surface
        val mesh = CaseMesh.build(len, wid, thick, sketch(off), stepMm = 0.6, simplify = false)
        assertTrue(mesh.validate().let { it.valid && it.manifold && it.watertight })
        assertEquals(sha(Stl.binary(CaseMesh.build(len, wid, thick, sketch(on), stepMm = 0.6, simplify = false), "x")), sha(Stl.binary(mesh, "x")))
        // the script places the bulge the same way
        val model = modelOf(GoldenProjects.block()); val block = PartGeometry.from(model) as PartGeometry.Block
        val bOn = b(-5.0, block.w / 2 - 5, 5.0, block.w / 2, 4.5); val bOff = b(-5.0, block.w / 2 + 5.232393, 5.0, block.w / 2 + 20, 4.5)
        assertEquals(Scripts.phoneCaseOpenScad(model, CaseSketch(9.0, emptyList(), listOf(bOn))), Scripts.phoneCaseOpenScad(model, CaseSketch(9.0, emptyList(), listOf(bOff))))
    }

    @Test fun theBandsHaveTheirLimitsOnEachOfTheFourSidesInsideAndOutside() {
        // Sizes whose halves are exact in binary, so "exactly at the limit" is exact: 150.5 x 75.5 mm.
        val l = 150.5; val w = 75.5
        val step = 1.0 / 64 // just past a limit, exact in binary
        for (side in Side.entries) for (sign in listOf(1.0, -1.0)) {
            val name = "$side ${if (sign > 0) "outside" else "on the object"}"
            fun probs(gap: Double) = sketch(at(side, sign * gap, l, w)).problems(l, w)
            fun notes(gap: Double) = sketch(at(side, sign * gap, l, w)).notices(l, w)
            // touching, and exactly at the slack: accepted, nothing said (the band of F6, unchanged)
            for (gap in listOf(0.0, slack)) { assertEquals(emptyList(), probs(gap), "$name $gap"); assertEquals(emptyList(), notes(gap), "$name $gap") }
            // just above the slack, in the band, and exactly at the near-miss limit: accepted with one notice
            for (gap in listOf(slack + step, 5.25, near)) {
                assertEquals(emptyList(), probs(gap), "$name $gap")
                val n = notes(gap).single()
                assertTrue(n.contains(if (sign > 0) "it lay outside the edge" else "it ended short of the edge") && n.contains("Check that the case bulge is where the plug is"), "$name $gap: $n")
                assertEquals(side, bumpPlacement(at(side, sign * gap, l, w), l, w).side, "$name $gap")
            }
            // just above the near-miss limit: refused with the message of F6, and no notice for a refused box
            val p = probs(near + step).single()
            assertTrue(p.startsWith("bump-out 1 is not at an edge of the phone (it ${if (sign > 0) "is 15 mm away from" else "ends 15 mm short of"} the nearest edge): drag the box over the place where the plug meets the edge of the phone; the box may reach past the edge"), "$name: $p")
            assertEquals(emptyList(), notes(near + step), name)
            assertFailsWith<ExportRefused>(name) { CaseMesh.build(l, w, thick, sketch(at(side, sign * (near + step), l, w))) }
            // the footprint is that of the box on the edge
            val want = bumpPlacement(at(side, 0.0, l, w), l, w); val got = bumpPlacement(at(side, sign * near, l, w), l, w)
            assertEquals(want.lo, got.lo, 0.0, name); assertEquals(want.hi, got.hi, 0.0, name)
        }
        assertTrue(slack < near, "the near-miss band lies above the silent one")
    }

    @Test fun aBoxAboutAsNearTwoEdgesIsRefusedAndNotGuessed() {
        val hl = len / 2; val hw = wid / 2
        fun refused(box: CaseBumpout, name: String) {
            val p = sketch(box).problems(len, wid).single()
            assertTrue(p.startsWith("bump-out 1 is not at an edge of the phone (it is ") && p.contains("another edge is about as near, so it is not clear which edge the plug is on") &&
                p.contains("drag the box over the place where the plug meets the edge of the phone"), "$name: $p")
            assertEquals(emptyList(), sketch(box).notices(len, wid), name)
            assertFailsWith<ExportRefused>(name) { CaseMesh.build(len, wid, thick, sketch(box)) }
        }
        // on the object near the bottom right corner: 6 mm short of both edges; and 6 mm and 8 mm (less than the slack apart)
        refused(b(hl - 16, hw - 16, hl - 6, hw - 6), "6 and 6")
        refused(b(hl - 18, hw - 16, hl - 8, hw - 6), "6 and 8")
        refused(b(hl - 16, hw - 18, hl - 6, hw - 8), "8 and 6")
        // the same at the other three corners
        refused(b(-hl + 6, hw - 16, -hl + 16, hw - 6), "bottom left"); refused(b(-hl + 6, -hw + 6, -hl + 16, -hw + 16), "top left"); refused(b(hl - 16, -hw + 6, hl - 6, -hw + 16), "top right")
        // the centre is nearest the bottom edge, which the box misses by 8 mm, while the box itself reaches the right end
        refused(b(hl - 30, hw - 14, hl + 2, hw - 8), "touches another edge")
        // clearly nearer one edge (6 mm against 10 mm): accepted on that edge, with the notice
        val clear = b(hl - 20, hw - 16, hl - 10, hw - 6)
        assertEquals(emptyList(), sketch(clear).problems(len, wid)); assertEquals(Side.BOTTOM, bumpPlacement(clear, len, wid).side)
        assertTrue(sketch(clear).notices(len, wid).single().contains("6 mm from the nearest edge (it ended short of the edge)"))
        // outside, diagonally off a corner: refused as before (a bump-out is built on one edge), never placed by the tie order
        val offCorner = sketch(b(hl + 5, hw + 5, hl + 15, hw + 15))
        assertEquals(1, offCorner.problems(len, wid).size); assertEquals(emptyList(), offCorner.notices(len, wid))
        // within the silent band nothing changed: a box at the edge near (not at) a corner is accepted without a word
        val atEdge = b(hl - 20, hw - 5, hl - 8, hw)
        assertEquals(emptyList(), sketch(atEdge).problems(len, wid)); assertEquals(emptyList(), sketch(atEdge).notices(len, wid))
    }

    @Test fun distancesInTheBumpoutMessagesHaveOneDecimal() {
        val hw = wid / 2
        val house = outline(-30.0, 20.0, -30.0, -5.0, 0.0, -25.0, 30.0, -5.0, 30.0, 20.0)
        val messages = listOf(
            sketch(b(-6.0, hw + 20.123456, 6.0, hw + 40)).problems(len, wid).single() to "it is 20.1 mm away from the nearest edge",
            sketch(b(-6.0, hw - 30, 6.0, hw - 18.678912)).problems(len, wid).single() to "it ends 18.7 mm short of the nearest edge",
            sketch(b(-6.0, hw + 5.232393, 6.0, hw + 27)).notices(len, wid).single() to "the plug box was 5.2 mm from the nearest edge",
            sketch(b(len / 2 - 16.123456, hw - 16.123456, len / 2 - 6.123456, hw - 6.123456)).problems(len, wid).single() to "it is 6.1 mm from the nearest edge",
            house.problems(bumpouts = listOf(b(-6.0, 40.123456, 6.0, 55.0))).single() to "it is 20.1 mm away from the nearest edge",
            house.notices(bumpouts = listOf(b(-6.0, 25.232393, 6.0, 42.0))).single() to "the plug box was 5.2 mm from the nearest edge",
            house.problems(bumpouts = listOf(b(-6.0, -40.123456, 6.0, 30.0))).single() to "it also sticks out of the outline by",
        )
        for ((m, want) in messages) { assertTrue(m.contains(want), "$want: $m"); assertFalse(manyDecimals.containsMatchIn(m), m) }
        // the number the user typed is their input and is shown as typed, not rounded
        assertTrue(sketch(b(-6.0, hw - 5, 6.0, hw, 22.27)).problems(len, wid).single().contains("typed as 22.27"))
    }

    // ------------------------------------------------------------------ the outline case

    private fun reading(id: String, mm: Double) = CaseReading(id, mm, Confirmation.CONFIRMED_BY_USER, ValueSource.INSTRUMENT)
    private fun outline(vararg xy: Double) = CaseOutline((0 until xy.size / 2).map { OutlinePointMm(xy[2 * it], xy[2 * it + 1]) }, reading("m-h", 8.0), listOf(reading("m-len", 60.0)), "test outline")
    private fun span(o: CaseOutline, x: CaseBumpout): Pair<Double, Double> = OutlinePlan.of(o, emptyList(), listOf(x)).bumps.single().let { it.s0 to it.s1 }

    @Test fun onAnOutlineThatIsNotABoxTheSameRuleHolds() {
        // A house shape: straight bottom edge at picture y = +20, 60 wide, walls up to y = -5, a roof with two slanted edges.
        val house = outline(-30.0, 20.0, -30.0, -5.0, 0.0, -25.0, 30.0, -5.0, 30.0, 20.0)
        fun probs(x: CaseBumpout) = house.problems(bumpouts = listOf(x))
        fun notes(x: CaseBumpout) = house.notices(bumpouts = listOf(x))
        val on = b(-6.0, 15.0, 6.0, 20.0); val want = span(house, on)
        assertEquals(emptyList(), notes(on))
        // outside the bottom edge: at the slack silent; just above, 5.2 mm (the run) and exactly at the limit accepted with a notice; just above refused
        assertEquals(emptyList(), probs(b(-6.0, 20.0 + slack, 6.0, 42.0))); assertEquals(emptyList(), notes(b(-6.0, 20.0 + slack, 6.0, 42.0)))
        for (gap in listOf(slack + 1.0 / 64, 5.232393, near)) {
            val x = b(-6.0, 20.0 + gap, 6.0, 20.0 + gap + 20)
            assertEquals(emptyList(), probs(x), "$gap")
            assertTrue(notes(x).single().let { it.startsWith("bump-out 1: the plug box was ") && it.contains("(it lay outside the edge)") && it.contains("Check that the case bulge is where the plug is") }, "$gap")
            val s = span(house, x); assertEquals(want.first, s.first, 1e-9, "$gap"); assertEquals(want.second, s.second, 1e-9, "$gap")
        }
        val far = b(-6.0, 20.0 + near + 1.0 / 64, 6.0, 60.0)
        assertTrue(probs(far).single().startsWith("bump-out 1 is not at an edge of the outline (it is 15 mm away from the nearest edge): drag the box over the place where the plug meets the edge of the outline"), probs(far).toString())
        assertEquals(emptyList(), notes(far))
        // on the object, 6 mm short of the bottom edge and far from every other edge
        val short = b(-6.0, 6.0, 6.0, 14.0)
        assertEquals(emptyList(), probs(short)); assertTrue(notes(short).single().contains("6 mm from the nearest edge (it ended short of the edge)"))
        span(house, short).let { assertEquals(want.first, it.first, 1e-9); assertEquals(want.second, it.second, 1e-9) }
        // near the bottom left corner, 6 mm from the bottom edge and from the left wall: refused, not guessed
        val corner = probs(b(-24.0, 6.0, -14.0, 14.0)).single()
        assertTrue(corner.startsWith("bump-out 1 is not at an edge of the outline (it is 6 mm from the nearest edge) and another edge is about as near"), corner)
        assertEquals(emptyList(), notes(b(-24.0, 6.0, -14.0, 14.0)))
        // A slanted edge, the roof edge (0, -25) -> (30, -5) with the outward direction (2, -3) / sqrt(13). An upright 6 x 6 box that
        // touches it with one corner from outside, and the same box 6 mm farther out: the same footprint (the part of the box near
        // the edge, [footprintSpan]), the second with a notice.
        val r13 = kotlin.math.sqrt(13.0)
        fun roofBox(outMm: Double): CaseBumpout { val k = 14.0 / 13 + outMm / r13; return b(11.0 + 2 * k, -19.0 - 3 * k, 17.0 + 2 * k, -13.0 - 3 * k) }
        val touching = roofBox(0.001); val offRoof = roofBox(6.0)
        assertEquals(emptyList(), probs(touching)); assertEquals(emptyList(), notes(touching))
        assertEquals(emptyList(), probs(offRoof)); assertTrue(notes(offRoof).single().contains("the plug box was 6 mm from the nearest edge"), notes(offRoof).toString())
        val a = span(house, touching); val c = span(house, offRoof)
        assertEquals(a.first, c.first, 1e-9); assertEquals(a.second, c.second, 1e-9)
        // the mesh: closed and manifold, and the same bytes as for the box on the edge
        val m = CaseMesh.buildOutline(house, bumpouts = listOf(b(-6.0, 25.232393, 6.0, 42.0)))
        assertTrue(m.validate().let { it.valid && it.manifold && it.watertight })
        assertEquals(sha(Stl.binary(CaseMesh.buildOutline(house, bumpouts = listOf(on)), "x")), sha(Stl.binary(m, "x")))
    }

    // ------------------------------------------------------------------ the export

    @Test fun theExportCarriesTheNoticeAndWithoutANearMissNothingChanges() {
        val model = modelOf(GoldenProjects.block()); val block = PartGeometry.from(model) as PartGeometry.Block
        val ctx = ExportContext("p", null, "0", createdWall = "2026-12-19T00:00:00Z")
        val stem = model.stem; val hw = block.w / 2
        fun run(s: CaseSketch?, notes: List<String> = emptyList()) = ExportSuite.generate(model, ctx, options = ExportOptions(caseSketch = s), caseNotes = notes)
        val on = CaseSketch(9.0, emptyList(), listOf(b(-5.0, hw - 5, 5.0, hw, 4.5))); val off = CaseSketch(9.0, emptyList(), listOf(b(-5.0, hw + 5.232393, 5.0, hw + 20, 4.5)))
        val plain = run(null); val none = run(CaseSketch(9.0, emptyList())); val atEdge = run(on); val miss = run(off)
        // no bump-out, and a bump-out on the edge: no note anywhere, no warning
        for (x in listOf(plain, none, atEdge)) {
            assertFalse(x.file("${stem}_phone_case.scad").bytes.decodeToString().contains("NOTE:")); assertFalse(x.file("export.json").bytes.decodeToString().contains("caseNotes")); assertEquals(emptyList(), x.warnings)
        }
        // the near miss: the notice is in the script, in the header and in the warnings, once each
        val scad = miss.file("${stem}_phone_case.scad").bytes.decodeToString()
        val note = scad.lines().single { it.startsWith("// NOTE: ") }
        assertTrue(note.startsWith("// NOTE: bump-out 1: the plug box was 5.2 mm from the nearest edge") && note.contains("Check that the case bulge is where the plug is"), note)
        assertTrue(miss.file("export.json").bytes.decodeToString().let { it.contains("\"caseNotes\"") && it.contains("the plug box was 5.2 mm from the nearest edge") })
        assertTrue(miss.warnings.single().startsWith("bump-out 1: the plug box was 5.2 mm"))
        // apart from that line the script is the one of the box on the edge, and the mesh is the same file
        assertEquals(atEdge.file("${stem}_phone_case.scad").bytes.decodeToString(), scad.lines().filterNot { it.startsWith("// NOTE: ") }.joinToString("\n"))
        assertTrue(atEdge.file("${stem}_phone_case.stl").bytes.contentEquals(miss.file("${stem}_phone_case.stl").bytes))
        // a caller's own note stays first, and the notice is not part of the export id
        val both = run(off, listOf("a note of the caller")).file("${stem}_phone_case.scad").bytes.decodeToString().lines().filter { it.startsWith("// NOTE: ") }
        assertEquals(2, both.size); assertEquals("// NOTE: a note of the caller", both[0])
        assertEquals(ExportSuite.exportId(model, ExportOptions(caseSketch = off)), miss.exportId)
    }
}
