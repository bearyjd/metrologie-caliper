package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.ValueSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

/** A capture view says where its reading came from, so no screen has to guess (DATA_MODEL 3.2). */
class CaptureSourceTest {
    @Test fun simulatedAndTypedCapturesCarryTheirSource() = runTest {
        val rig = Rig(this)
        rig.createPlate()
        rig.connect()
        rig.measureAndConfirm()
        assertEquals(listOf(ValueSource.SIMULATED), rig.state.captures.map { it.source })
        rig.tick(1500)
        rig.ok(UserEvent.EnterManualReading("12.34"))
        assertEquals(listOf(ValueSource.SIMULATED, ValueSource.MANUAL_ENTRY), rig.state.captures.map { it.source })
    }
}
