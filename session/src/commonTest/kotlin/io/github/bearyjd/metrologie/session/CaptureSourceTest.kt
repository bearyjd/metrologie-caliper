package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.ValueSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

/** A capture view says where its reading came from, so no screen has to guess (DATA_MODEL 3.2). The ledger holds INSTRUMENT for the simulated caliper; its transport says it is simulated. */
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
        // What the table of readings says about each number comes from the stored record.
        for (c in rig.state.captures) { assertEquals(io.github.bearyjd.metrologie.core.model.UncertaintyBasis.PLACEHOLDER, c.basis); assertEquals(true, c.placeholderUncertainty) }
    }

    @Test fun aDeterminedValueNamesTheReadingItCameFrom() = runTest {
        val rig = Rig(this)
        rig.createPlate()
        rig.connect()
        rig.measureAndConfirm()
        assertEquals(rig.state.captures.single().measurementId, rig.guidance.completed.single().value?.measurementId)
    }
}
