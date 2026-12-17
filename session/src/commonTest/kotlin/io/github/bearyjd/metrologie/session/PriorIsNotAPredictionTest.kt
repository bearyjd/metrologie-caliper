package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.ValueSource as vs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/**
 * The block template starts from a 60 x 40 x 20 mm guess. A real part of another size must not be called "implausible"
 * (or shown "expected 60 mm") on its first reading; once a reading is confirmed, later readings of the same dimension are
 * checked against it.
 */
class PriorIsNotAPredictionTest {
    private suspend fun Rig.newBlock() {
        ok(UserEvent.CreateProject(NewProjectRequest("Test block", "block", emptyMap())))
        connect()
    }

    @Test fun firstReadingOfADifferentSizeIsNotFlagged() = runTest {
        val rig = Rig(this)
        rig.newBlock()
        rig.press(25.0)
        val c = rig.state.captures.single()
        assertEquals(VerdictView.UNKNOWN, c.verdict)
        assertEquals(Attention.NONE, c.attention)
        assertNull(c.expectedMm, "the template default is not shown as an expectation")
    }

    @Test fun readingAboveTheDefaultRangeWithNoPriorIsNotImplausible() = runTest {
        val rig = Rig(this)
        rig.newBlock()
        rig.press(155.48)
        val c = rig.state.captures.single()
        assertEquals(VerdictView.UNKNOWN, c.verdict)
        assertEquals(Attention.NONE, c.attention)
    }

    private suspend fun Rig.confirmPendingAfterPress(mm: Double): CaptureView {
        press(mm)
        val c = state.captures.single { it.status == CaptureStatus.AWAITING_CONFIRMATION }
        ok(UserEvent.ConfirmCapture(c.id))
        return c
    }

    @Test fun onceADimensionIsConfirmedItsRepeatIsChecked() = runTest {
        val rig = Rig(this)
        rig.newBlock()
        val size = mapOf("length" to 25.0, "width" to 15.0, "height" to 10.0)
        // The three required dimensions, each unknown when first read.
        repeat(3) {
            val label = rig.state.guidance!!.active!!.label
            val c = rig.confirmPendingAfterPress(size.getValue(label))
            assertEquals(VerdictView.UNKNOWN, c.verdict, label)
        }
        // The planner then asks for a repeat of one of them: now it has something to be checked against.
        val repeat = rig.state.guidance!!.active!!.label
        val dim = size.keys.first { repeat.startsWith(it) }
        rig.press(size.getValue(dim) + 0.02)
        assertEquals(VerdictView.PLAUSIBLE, rig.state.captures.single { it.status == CaptureStatus.AWAITING_CONFIRMATION }.verdict, repeat)
    }

    @Test fun aRepeatThatDisagreesWithAConfirmedValueIsFlagged() = runTest {
        val rig = Rig(this)
        rig.newBlock()
        val size = mapOf("length" to 25.0, "width" to 15.0, "height" to 10.0)
        repeat(3) { rig.confirmPendingAfterPress(size.getValue(rig.state.guidance!!.active!!.label)) }
        val repeat = rig.state.guidance!!.active!!.label
        val dim = size.keys.first { repeat.startsWith(it) }
        rig.press(size.getValue(dim) + 30.0)
        val c = rig.state.captures.single { it.status == CaptureStatus.AWAITING_CONFIRMATION }
        assertEquals(VerdictView.IMPLAUSIBLE, c.verdict, repeat)
    }

    @Test fun streamingGateDoesNotDiscardAFirstReading() = runTest {
        val rig = Rig(this)
        rig.newBlock()
        val host = rig.session as PipelineHost
        // A stable 25 mm on a fresh block is not "stable but implausible"; a negative value still is. Without a real prior the
        // 150 mm default range is not a reason to reject (a 155 mm reading is a long phone or a longer caliper).
        assertTrue(host.plausibleLive(25.0))
        assertFalse(host.plausibleLive(-1.0))
        assertTrue(host.plausibleLive(155.48))
        assertFalse(host.plausibleLive(1554.8), "a slipped decimal is not plausible")
        assertFalse(host.plausibleLive(100_000.0))
        // Boundary of the ASSUMED 4x bound (4 x 150 mm = 600 mm): at it still passes (UNKNOWN, needs a tap), just beyond is rejected.
        assertTrue(host.plausibleLive(600.0))
        assertFalse(host.plausibleLive(600.5))
    }

    @Test fun aGrosslyOverRangeCorrectionOnAnItemWithoutAPriorIsNotConfirmed() = runTest {
        val rig = Rig(this)
        rig.newBlock()
        rig.ok(UserEvent.EnterManualReading("25.0"))
        val c = rig.state.captures.last()
        rig.ok(UserEvent.CorrectCapture(c.id, "1550"))
        val after = rig.state.captures.single { it.id == c.id }
        assertTrue(after.status != CaptureStatus.CONFIRMED, "a slipped digit must not be confirmed: ${after.status}")
    }

    @Test fun aTypedFirstReadingWaitsForATapButAConfirmedDimensionsRepeatDoesNot() = runTest {
        val rig = Rig(this)
        rig.newBlock()
        val size = mapOf("length" to 25.0, "width" to 15.0, "height" to 10.0)
        repeat(3) {
            val label = rig.state.guidance!!.active!!.label
            rig.ok(UserEvent.EnterManualReading(size.getValue(label).toString()))
            val c = rig.state.captures.last()
            assertEquals(CaptureStatus.AWAITING_CONFIRMATION, c.status, "first reading of $label is held for a tap")
            rig.ok(UserEvent.ConfirmCapture(c.id))
        }
        val repeat = rig.state.guidance!!.active!!.label
        val dim = size.keys.first { repeat.startsWith(it) }
        rig.ok(UserEvent.EnterManualReading((size.getValue(dim) + 0.01).toString()))
        assertEquals(0, rig.state.captures.count { it.status == CaptureStatus.AWAITING_CONFIRMATION }, "informed and plausible: confirmed on Enter")
    }
}

/** A rough size from a photo (source VISION) is a real prediction: the plausibility check works from the first reading. */
class VisualPriorTest {
    private suspend fun Rig.newBlockWithPrior() {
        ok(UserEvent.CreateProject(NewProjectRequest("Photo block", "block", emptyMap(), priors = mapOf("L" to VisualPrior(80.0, 6.0), "W" to VisualPrior(50.0, 5.0), "T" to VisualPrior(20.0, 6.0)))))
        connect()
    }

    @Test fun firstReadingNearThePriorIsPlausible() = runTest {
        val rig = Rig(this)
        rig.newBlockWithPrior()
        val label = rig.state.guidance!!.active!!.label
        val mm = when { label.startsWith("length") -> 81.0; label.startsWith("width") -> 51.0; else -> 21.0 }
        rig.press(mm)
        val c = rig.state.captures.single { it.status == CaptureStatus.AWAITING_CONFIRMATION }
        assertEquals(VerdictView.PLAUSIBLE, c.verdict, label)
    }

    @Test fun firstReadingFarFromThePriorIsFlagged() = runTest {
        val rig = Rig(this)
        rig.newBlockWithPrior()
        rig.press(250.0)
        val c = rig.state.captures.single { it.status == CaptureStatus.AWAITING_CONFIRMATION }
        assertTrue(c.verdict == VerdictView.IMPLAUSIBLE || c.verdict == VerdictView.SUSPICIOUS, "${c.verdict}")
    }

    @Test fun priorsNeverCountAsDetermined() = runTest {
        val rig = Rig(this)
        rig.newBlockWithPrior()
        assertTrue(rig.state.guidance!!.parameters.none { it.determined }, "a prior must not determine a parameter")
    }

    @Test fun publishedSizePriorInformsButNeverDetermines() = runTest {
        val rig = Rig(this)
        val ua = io.github.bearyjd.metrologie.core.model.ValueSource.USER_ASSUMPTION
        rig.ok(UserEvent.CreateProject(NewProjectRequest("Phone", "block", emptyMap(), priors = mapOf("L" to VisualPrior(160.0, 3.2, ua), "W" to VisualPrior(76.0, 1.5, ua), "T" to VisualPrior(8.5, 1.5, ua)))))
        rig.connect()
        assertTrue(rig.state.guidance!!.parameters.none { it.determined })
        // A 160 mm length is above the assumed 150 mm range but must still be asked (length, width, height).
        val g = rig.state.guidance!!
        assertEquals(setOf("length", "width", "height"), (listOfNotNull(g.active) + g.queue).filter { it.role == io.github.bearyjd.metrologie.core.model.PlanRole.REQUIRED }.map { it.label }.toSet())
        val label = rig.state.guidance!!.active!!.label
        rig.press(when { label.startsWith("length") -> 160.4; label.startsWith("width") -> 76.2; else -> 8.6 })
        assertEquals(VerdictView.PLAUSIBLE, rig.state.captures.single { it.status == CaptureStatus.AWAITING_CONFIRMATION }.verdict, label)
    }

    @Test fun overRangeReadingAgainstLoosePriorIsStillImplausible() = runTest {
        val rig = Rig(this)
        val ua = io.github.bearyjd.metrologie.core.model.ValueSource.USER_ASSUMPTION
        rig.ok(UserEvent.CreateProject(NewProjectRequest("Phone", "block", emptyMap(), priors = mapOf("L" to VisualPrior(160.0, 100.0, ua), "W" to VisualPrior(76.0, 1.5, ua), "T" to VisualPrior(8.5, 1.5, ua)))))
        rig.connect()
        val g = rig.state.guidance!!
        val length = (listOfNotNull(g.active) + g.queue).first { it.label.startsWith("length") }
        rig.ok(UserEvent.PinItem(length.id))
        assertTrue(rig.state.guidance!!.active!!.label.startsWith("length"))
        rig.press(400.0)
        assertEquals(VerdictView.IMPLAUSIBLE, rig.state.captures.last().verdict)
    }

    @Test fun priorFromAnotherSourceIsRejected() = runTest {
        val rig = Rig(this)
        assertFalse(rig.send(UserEvent.CreateProject(NewProjectRequest("x", "block", priors = mapOf("L" to VisualPrior(80.0, 3.0, io.github.bearyjd.metrologie.core.model.ValueSource.INSTRUMENT))))).ok)
    }

    @Test fun unknownParameterOrBadSizeIsRejected() = runTest {
        val rig = Rig(this)
        assertFalse(rig.send(UserEvent.CreateProject(NewProjectRequest("x", "block", priors = mapOf("nope" to VisualPrior(1.0, 1.0))))).ok)
        assertFalse(rig.send(UserEvent.CreateProject(NewProjectRequest("x", "block", priors = mapOf("L" to VisualPrior(-5.0, 1.0))))).ok)
        assertFalse(rig.send(UserEvent.CreateProject(NewProjectRequest("x", "block", priors = mapOf("L" to VisualPrior(5.0, 0.0))))).ok)
    }

    @Test fun priorsSurviveCloseAndReopen() = runTest {
        val rig = Rig(this)
        val id = (rig.ok(UserEvent.CreateProject(NewProjectRequest("p", "block", priors = mapOf("L" to VisualPrior(80.0, 6.0))))) as CommandResult.Done).message!!
        rig.ok(UserEvent.CloseProject)
        rig.ok(UserEvent.OpenProject(id))
        assertTrue(rig.state.guidance!!.parameters.any { it.name == "L" && kotlin.math.abs(it.valueMm - 80.0) < 1e-9 })
    }
}

/** The provenance text of a prior says only what its source records (AGENTS.md measurement honesty). */
class PriorBasisTest {

    @Test fun everyBasisStatesItIsEstimatedAndNotMeasured() {
        for (s in listOf(vs.VISION, vs.USER_ASSUMPTION, vs.DEPTH)) {
            val b = priorBasis(s)
            assertTrue("ESTIMATED" in b && "not measured" in b, b)
        }
    }

    @Test fun userAssumptionDoesNotClaimAConfirmedPublishedSize() {
        val b = priorBasis(vs.USER_ASSUMPTION)
        assertFalse("confirmed" in b || "published size the user" in b, b)
        assertTrue("USER_ASSUMPTION" in b, b)
    }

    @Test fun otherSourcesAreNamedNotMislabelled() {
        val b = priorBasis(vs.DEPTH)
        assertTrue("DEPTH" in b, b)
        assertFalse("published" in b || "photo" in b, b)
    }

    @Test fun visionStaysAPhotoEstimate() { assertTrue("photo" in priorBasis(vs.VISION)) }
}
