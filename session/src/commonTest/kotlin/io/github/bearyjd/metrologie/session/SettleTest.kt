package io.github.bearyjd.metrologie.session

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class SettleTest {
    /** `settling` must clear by itself: a button caliper sends nothing until the user presses send. */
    @Test fun settlingClearsWithoutAnyFurtherEvent() = runTest {
        val rig = Rig(this)
        rig.createPlate()
        rig.connect()
        rig.press(60.0)
        rig.ok(UserEvent.ConfirmCapture(rig.state.captures.single().id))
        assertTrue(rig.state.guidance!!.settling)
        rig.tick(SessionOptions().settleMs + 5)
        assertFalse(rig.state.guidance!!.settling)
    }
}
