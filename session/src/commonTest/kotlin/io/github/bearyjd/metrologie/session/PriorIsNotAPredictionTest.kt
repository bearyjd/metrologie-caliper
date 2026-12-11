package io.github.bearyjd.metrologie.session

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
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
}
