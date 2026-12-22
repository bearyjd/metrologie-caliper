package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.ValueClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/** "Compare print to model" (E5-9): the differences, and that a print's readings never touch the part. All readings are simulated. */
class PrintComparisonTest {
    private fun dim(mm: Double) = ComparableDimension("L", "length", mm, ValueClass.MEASURED, true)
    private fun diff(model: Double, typed: String) = assertIs<PrintComparisonResult.Difference>(PrintComparison.compare(dim(model), typed), typed)
    private fun reason(typed: String) = assertIs<PrintComparisonResult.NotUsable>(PrintComparison.compare(dim(60.0), typed), typed).reason

    @Test fun differenceIsPrintMinusModelWithItsSign() {
        val larger = diff(60.12, "60.30")
        assertEquals(0.18, larger.differenceMm); assertEquals(60.30, larger.printMm); assertEquals(PrintDifference.PRINT_LARGER, larger.kind)
        val smaller = diff(60.12, "59.9")
        assertEquals(-0.22, smaller.differenceMm); assertEquals(PrintDifference.PRINT_SMALLER, smaller.kind)
        val same = diff(60.12, "60.12")
        assertEquals(0.0, same.differenceMm); assertEquals(PrintDifference.SAME, same.kind)
        assertEquals(PrintValueOrigin.TYPED_PRINT_READING, larger.printOrigin)
        assertEquals(PrintValueOrigin.CALCULATED_DIFFERENCE, larger.differenceOrigin)
    }

    @Test fun typedTextFollowsTheRulesOfAnyTypedReading() {
        assertEquals(0.18, diff(60.12, " 60,30 ").differenceMm, "decimal comma")
        assertEquals(0.4, diff(50.4, "2 in").differenceMm, "inches are converted: 50.8 mm")
        assertEquals(PrintComparisonResult.Empty, PrintComparison.compare(dim(60.0), "  "))
        assertTrue(reason("abc").isNotBlank())
        assertTrue(reason("1.2.3").isNotBlank())
        assertEquals("a length is needed", reason("12 deg"))
        assertEquals("a length above zero is needed", reason("0"))
        assertEquals("a length above zero is needed", reason("-60.1"), "a minus sign is refused, not dropped")
        assertEquals("too long for a caliper reading", reason("99999999999"))
    }

    private suspend fun determined(t: TestScope): Pair<Rig, String> {
        val rig = Rig(t)
        val pid = rig.createPlate()
        rig.connect()
        var guard = 0
        while (rig.guidance.status == ModelStatus.UNDER_CONSTRAINED) { assertTrue(guard++ < 30); rig.measureAndConfirm() }
        return rig to pid
    }

    @Test fun onlyDeterminedDimensionsAreOfferedEachWithItsValueClass() = runTest {
        val rig = Rig(this)
        rig.createPlate()
        assertEquals(emptyList(), PrintComparison.dimensions(rig.guidance), "template guesses are not a model to compare with")
        assertTrue("length" in PrintComparison.undetermined(rig.guidance))

        val (done, _) = determined(this)
        val dims = PrintComparison.dimensions(done.guidance)
        assertEquals(emptyList(), PrintComparison.undetermined(done.guidance))
        assertEquals(done.guidance.outputs.map { it.name to it.valueClass }, dims.map { it.name to it.valueClass })
        assertTrue(dims.none { it.valueClass == ValueClass.ESTIMATED })
        assertEquals(ValueClass.MEASURED, dims.single { it.name == "L" }.valueClass)
        assertEquals(
            setOf("hole_x_0_0", "hole_x_1_0", "hole_x_0_1", "hole_x_1_1", "hole_y_0_0", "hole_y_1_0", "hole_y_0_1", "hole_y_1_1", "pitch_x", "pitch_y"),
            dims.filterNot { it.readDirectly }.map { it.name }.toSet(),
        )
    }

    /** What must not change while a print is compared. */
    private fun part(rig: Rig) = with(rig.guidance) { listOf(status, statusText, parameters, outputs, completeness, active?.id, queue.map { it.id }) } + listOf(rig.state.captures.map { it.measurementId to it.status }, rig.state.undo)

    @Test fun comparingChangesNeitherStatusNorParametersNorLedgers() = runTest {
        val (rig, pid) = determined(this)
        val before = part(rig); val stored = rig.heads(pid)
        rig.ok(UserEvent.SetPrintComparison(true))
        assertTrue(rig.state.comparingPrint)
        PrintComparison.dimensions(rig.guidance).forEach { diff(it.valueMm, "61.5") }
        rig.ok(UserEvent.SetPrintComparison(false))
        assertFalse(rig.state.comparingPrint)
        assertEquals(before, part(rig))
        assertEquals(stored, rig.heads(pid), "nothing was written")
    }

    @Test fun aConnectedCalipersReadingsOfThePrintAreNotCaptured() = runTest {
        val (rig, pid) = determined(this)
        val item = rig.guidance.active!! // a check is waiting: a reading would bind to it
        rig.ok(UserEvent.DeclareJawMode(SIM, item.jaw))
        val ofPrint = rig.truthFor(item.techniqueId) + 0.05
        val before = part(rig); val stored = rig.heads(pid)

        rig.ok(UserEvent.SetPrintComparison(true))
        rig.press(ofPrint)
        repeat(40) { rig.tick(100); rig.caliper.sample(); rig.run() } // held still: the stable-reading rule would capture it
        assertFalse(rig.send(UserEvent.CaptureLive(SIM)).ok)
        assertFalse(rig.send(UserEvent.EnterManualReading("60.1")).ok)
        assertEquals(before, part(rig))
        assertEquals(stored, rig.heads(pid), "no measurement, association, decision or model was written")
        assertTrue(rig.state.notices.any { "print is being compared" in it.text }, "the user is told")

        // Leaving with the jaws still on the print captures nothing either.
        rig.ok(UserEvent.SetPrintComparison(false))
        repeat(40) { rig.tick(100); rig.caliper.sample(); rig.run() }
        assertEquals(before, part(rig))

        // Back on the part, a reading counts again.
        rig.press(rig.truthFor(item.techniqueId))
        assertEquals(item.id, rig.pending.single().planItemId)
        rig.session.shutdown()
        assertNoProblems(rig.problems(pid))
    }

    /** The jaws come to rest on the print just before the screen closes: too short for the stable-reading rule then, long enough afterwards. */
    @Test fun leavingBeforeTheReadingIsStableDoesNotCaptureThePrintAfterwards() = runTest {
        val (rig, _) = determined(this)
        val item = rig.guidance.active!!
        rig.ok(UserEvent.DeclareJawMode(SIM, item.jaw))
        val truth = rig.truthFor(item.techniqueId)
        rig.tick(2000)
        val before = part(rig)
        suspend fun hold(mm: Double, n: Int) { rig.caliper.setTrueValueMm(mm); repeat(n) { rig.tick(100); rig.caliper.sample(); rig.run() } }
        rig.ok(UserEvent.SetPrintComparison(true))
        hold(truth + 5.0, 1); hold(truth, 2)
        rig.ok(UserEvent.SetPrintComparison(false))
        hold(truth, 40)
        assertEquals(before, part(rig))
        hold(truth + 5.0, 1); hold(truth, 40) // opened and closed again, now on the part
        assertEquals(1, rig.pending.size, "the stable-reading rule works again after a move")
    }
}
