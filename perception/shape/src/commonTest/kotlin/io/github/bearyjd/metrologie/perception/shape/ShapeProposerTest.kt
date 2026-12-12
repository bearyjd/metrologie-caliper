package io.github.bearyjd.metrologie.perception.shape

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Synthetic pictures only: these tests show the rules do what they say, not that real photos are classified well (unmeasured). */
class ShapeProposerTest {
    private val w = 200
    private val h = 160

    private fun picture(part: (Int, Int) -> Boolean, hole: (Int, Int) -> Boolean = { _, _ -> false }, partGray: Int = 40, bg: Int = 220): ByteArray =
        ByteArray(w * h) { i -> val x = i % w; val y = i / w; (if (part(x, y) && !hole(x, y)) partGray else bg).toByte() }

    private fun rect(x0: Int, y0: Int, x1: Int, y1: Int) = { x: Int, y: Int -> x in x0..x1 && y in y0..y1 }
    private fun disc(cx: Int, cy: Int, r: Int) = { x: Int, y: Int -> (x - cx) * (x - cx) + (y - cy) * (y - cy) <= r * r }
    private fun top(g: ByteArray) = ShapeProposer.propose(g, w, h).proposals.firstOrNull()?.templateId

    @Test fun plainRectangleIsABlock() = assertEquals("block", top(picture(rect(40, 40, 160, 120))))

    @Test fun rectangleWithHolesIsAPlateWithGridGuess() {
        val holes = listOf(60 to 60, 140 to 60, 60 to 100, 140 to 100).map { (cx, cy) -> disc(cx, cy, 8) }
        val g = picture(rect(30, 30, 170, 130), { x, y -> holes.any { it(x, y) } })
        val p = ShapeProposer.propose(g, w, h).proposals.first()
        assertEquals("plate_rect_holes", p.templateId)
        assertEquals(2, p.discrete["nx"]); assertEquals(2, p.discrete["ny"])
    }

    @Test fun slotIsASlotPlate() = assertEquals("slot_plate", top(picture(rect(30, 30, 170, 130), rect(70, 75, 130, 85))))

    @Test fun discIsACylinderAndWithAHoleHollow() {
        assertEquals("cylinder", top(picture(disc(100, 80, 60))))
        assertEquals("cylinder_hollow", top(picture(disc(100, 80, 60), disc(100, 80, 15))))
    }

    @Test fun lShapeIsALBracket() {
        val l = { x: Int, y: Int -> rect(40, 30, 80, 130)(x, y) || rect(40, 90, 170, 130)(x, y) }
        assertEquals("l_bracket", top(picture(l)))
    }

    @Test fun longStepWidthsAreAShaft() {
        val shaft = { x: Int, y: Int -> rect(10, 60, 80, 100)(x, y) || rect(80, 70, 140, 90)(x, y) || rect(140, 77, 195, 83)(x, y) }
        assertEquals("stepped_shaft", ShapeProposer.propose(picture(shaft), w, h).proposals.map { it.templateId }.firstOrNull { it == "stepped_shaft" })
    }

    @Test fun lightPartOnDarkBackgroundWorksToo() = assertEquals("block", top(picture(rect(40, 40, 160, 120), partGray = 230, bg = 30)))

    @Test fun flatPictureGivesNoProposalAndANote() {
        val r = ShapeProposer.propose(ByteArray(w * h) { 128.toByte() }, w, h)
        assertTrue(r.proposals.isEmpty()); assertNotNull(r.note)
    }

    @Test fun partFillingThePictureIsRefused() {
        val r = ShapeProposer.propose(picture(rect(0, 0, w - 1, h - 1) , partGray = 40), w, h)
        assertTrue(r.proposals.isEmpty())
    }

    @Test fun scoresAreOrderedAndAtMostThree() {
        val p = ShapeProposer.propose(picture(rect(20, 70, 180, 90)), w, h).proposals
        assertTrue(p.size <= 3)
        assertTrue(p.zipWithNext().all { (a, b) -> a.score >= b.score })
        assertTrue(abs(p.first().score) <= 1.0)
    }

    private fun rotated(angleDeg: Double, inner: (Double, Double) -> Boolean): (Int, Int) -> Boolean = { x, y ->
        val a = angleDeg * kotlin.math.PI / 180
        val dx = x - 100.0; val dy = y - 80.0
        inner(dx * kotlin.math.cos(a) + dy * kotlin.math.sin(a), -dx * kotlin.math.sin(a) + dy * kotlin.math.cos(a))
    }

    @Test fun rotatedSlotPlateStillASlotPlate() {
        val part = rotated(40.0) { u, v -> kotlin.math.abs(u) <= 70 && kotlin.math.abs(v) <= 45 }
        val slot = rotated(40.0) { u, v -> kotlin.math.abs(u) <= 30 && kotlin.math.abs(v) <= 5 }
        assertEquals("slot_plate", top(picture(part, slot)))
    }

    @Test fun rotatedTwoByTwoPlateGuessesTwoByTwo() {
        val part = rotated(35.0) { u, v -> kotlin.math.abs(u) <= 65 && kotlin.math.abs(v) <= 50 }
        val holes = rotated(35.0) { u, v -> listOf(-35.0 to -25.0, 35.0 to -25.0, -35.0 to 25.0, 35.0 to 25.0).any { (a, b) -> (u - a) * (u - a) + (v - b) * (v - b) <= 49 } }
        val p = ShapeProposer.propose(picture(part, holes), w, h).proposals.first()
        assertEquals("plate_rect_holes", p.templateId)
        assertEquals(2, p.discrete["nx"]); assertEquals(2, p.discrete["ny"])
    }

    @Test fun squareRotated45IsStillABlock() =
        assertEquals("block", top(picture(rotated(45.0) { u, v -> kotlin.math.abs(u) <= 50 && kotlin.math.abs(v) <= 50 })))
}
