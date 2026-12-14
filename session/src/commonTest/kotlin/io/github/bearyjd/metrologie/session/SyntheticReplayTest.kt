package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.Actor
import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.project.Ledgers
import io.github.bearyjd.metrologie.core.model.Measurement
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.drivers.api.FakeConfig
import io.github.bearyjd.metrologie.drivers.api.FakeInstrument
import io.github.bearyjd.metrologie.drivers.api.Instrument
import io.github.bearyjd.metrologie.drivers.api.RawFrameRecorder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest

/** An instrument offered as synthetic (a replayed, invented trace) must never leave an INSTRUMENT reading behind. */
class SyntheticReplayTest {
    private val id = InstrumentId("replay")

    /** A replay-kind instrument that is not the simulator, offered with or without the synthetic mark. */
    private fun factory(fake: FakeInstrument, synthetic: Boolean, kind: TransportKind = TransportKind.REPLAY) = object : InstrumentFactory {
        private val replay = object : Instrument by fake {
            override val transportKind = kind
            override val driver = fake.driver.copy(driverId = "hid-wedge")
        }
        override fun offers() = listOf(InstrumentOffer(id, "Replay", "hid-wedge", kind, synthetic))
        override fun create(id: InstrumentId, recorder: RawFrameRecorder, scope: CoroutineScope): Instrument = replay
    }

    private suspend fun captureBlockLength(rig: Rig, fake: FakeInstrument): String {
        val pid = (rig.ok(UserEvent.CreateProject(NewProjectRequest("block", "block"))) as CommandResult.Done).message!!
        rig.ok(UserEvent.ConnectInstrument(id))
        rig.tick(1500)
        fake.setTrueValueMm(61.25)
        fake.pressButton()
        rig.run()
        return pid
    }

    private fun Rig.live(pid: String): Measurement {
        val all = reopen(pid).fold().state.measurements
        val dead = all.mapNotNull { it.supersedes }.toSet()
        return all.single { it.id !in dead }
    }

    private suspend fun run(rig: Rig, fake: FakeInstrument): String {
        val pid = captureBlockLength(rig, fake)
        rig.ok(UserEvent.ConfirmCapture(rig.pending.single().id, automated = true))
        return pid
    }

    @Test fun syntheticReadingsAreSimulatedAndTheProjectStaysValid() = runTest {
        val clock = io.github.bearyjd.metrologie.drivers.api.ManualStampClock()
        val fake = FakeInstrument(id, clock = clock, config = FakeConfig(session = "r-1"))
        val rig = Rig(this, clock = clock, extraFactories = listOf(factory(fake, synthetic = true)))
        val pid = run(rig, fake)
        assertTrue(rig.reopen(pid).manifestSnapshot.synthetic)
        val m = rig.live(pid)
        assertEquals(ValueSource.SIMULATED, m.source)
        assertEquals(Confirmation.AUTO_ACCEPTED, m.confirmation)
        assertEquals(Actor.APP, m.confirmedBy?.kind)
        assertTrue(rig.entries(pid, Ledgers.MEASUREMENTS).all { "SIMULATOR" in it.json.getValue("actor").toString() })
        assertTrue(rig.reopen(pid).fold().state.measurements.none { it.source == ValueSource.INSTRUMENT })
        assertNoProblems(rig.problems(pid))
    }

    @Test fun automatedConfirmationOfACapturedReadingIsRecordedAsAutomatic() = runTest {
        val clock = io.github.bearyjd.metrologie.drivers.api.ManualStampClock()
        val fake = FakeInstrument(id, clock = clock, config = FakeConfig(session = "r-1"))
        val rig = Rig(this, clock = clock, extraFactories = listOf(factory(fake, synthetic = false)))
        val pid = run(rig, fake)
        val m = rig.live(pid)
        assertEquals(ValueSource.INSTRUMENT, m.source)
        assertEquals(Confirmation.AUTO_ACCEPTED, m.confirmation)
        assertNoProblems(rig.problems(pid))
    }

    @Test fun automatedConfirmationIsRefusedForAHardwareCapture() = runTest {
        val clock = io.github.bearyjd.metrologie.drivers.api.ManualStampClock()
        val fake = FakeInstrument(id, clock = clock, config = FakeConfig(session = "r-1"))
        val rig = Rig(this, clock = clock, extraFactories = listOf(factory(fake, synthetic = false, kind = TransportKind.BLE_HID_KEYS)))
        val pid = captureBlockLength(rig, fake)
        assertIs<CommandResult.Rejected>(rig.send(UserEvent.ConfirmCapture(rig.pending.single().id, automated = true)))
        assertEquals(Confirmation.PROPOSED, rig.live(pid).confirmation)
    }

    @Test fun automatedConfirmationIsRefusedForTheSimulator() = runTest {
        val rig = Rig(this)
        rig.createPlate()
        rig.connect()
        rig.press(rig.truthFor(rig.guidance.active!!.techniqueId))
        val capture = rig.pending.single()
        assertIs<CommandResult.Rejected>(rig.send(UserEvent.ConfirmCapture(capture.id, automated = true)))
        assertEquals(CaptureStatus.AWAITING_CONFIRMATION, rig.capture(capture.id).status)
    }

    @Test fun theBuiltInSimulatorRecordsSimulatedReadings() = runTest {
        val rig = Rig(this)
        val pid = rig.createPlate()
        rig.connect()
        rig.measureAndConfirm()
        val stored = rig.reopen(pid).fold().state.measurements
        assertTrue(stored.isNotEmpty() && stored.all { it.source == ValueSource.SIMULATED })
        assertNoProblems(rig.problems(pid))
    }
}
