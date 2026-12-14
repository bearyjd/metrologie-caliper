package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.Actor
import io.github.bearyjd.metrologie.core.model.ActorInfo
import io.github.bearyjd.metrologie.core.model.CaptureMethod
import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.Measurement
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.ModelJson
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.project.Ledgers
import io.github.bearyjd.metrologie.project.ProjectStore
import io.github.bearyjd.metrologie.project.StoreConfig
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

    @Test fun aDeterminedValueNamesTheReadingItCameFrom() = runTest {
        val rig = Rig(this)
        rig.createPlate()
        rig.connect()
        rig.measureAndConfirm()
        assertEquals(rig.state.captures.single().measurementId, rig.guidance.completed.single().value?.measurementId)
    }

    @Test fun aStoredRowMarkedOnlyByItsSimulatedTransportIsShownAsSimulated() = runTest {
        val rig = Rig(this)
        val pid = rig.createPlate()
        rig.connect()
        rig.measureAndConfirm()
        rig.session.shutdown()
        val store = ProjectStore.open(rig.fs, rig.root / pid, StoreConfig(testTool, { rig.clock.now() }))
        val stored = ModelJson.json.decodeFromJsonElement(Measurement.serializer(), store.entries(Ledgers.MEASUREMENTS).last().payload!!)
        // As written before the simulator recorded SIMULATED as the source.
        val legacy = stored.copy(
            id = MeasurementId("m-9000"), revision = 1, supersedes = null, sequence = 9000, source = ValueSource.INSTRUMENT,
            captureMethod = CaptureMethod.BUTTON_ON_INSTRUMENT, confirmation = Confirmation.PROPOSED, confirmedAt = null, confirmedBy = null,
        )
        store.put(Ledgers.MEASUREMENTS, Measurement.serializer(), legacy.id.v, legacy, ActorInfo(Actor.APP, "0.0.0-test", "foss", null, null), legacy.revision)

        val again = Rig(this, fs = rig.fs, clock = rig.clock)
        again.ok(UserEvent.OpenProject(pid))
        assertEquals(ValueSource.SIMULATED, again.state.captures.single { it.measurementId == legacy.id }.source)
    }
}
