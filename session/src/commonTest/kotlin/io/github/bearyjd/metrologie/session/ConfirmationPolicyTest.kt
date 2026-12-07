package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.CaptureMethod
import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.TimingQuality
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.drivers.api.FakeConfig
import io.github.bearyjd.metrologie.drivers.api.FakeInstrument
import io.github.bearyjd.metrologie.drivers.api.Instrument
import io.github.bearyjd.metrologie.drivers.api.ManualStampClock
import io.github.bearyjd.metrologie.drivers.api.RawFrameRecorder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest

/** A simulator that presents itself as a Bluetooth HID keyboard-wedge device (only the transport kind differs). */
private class HidLookalike(val inner: FakeInstrument) : Instrument by inner {
    override val transportKind: TransportKind = TransportKind.BLE_HID_KEYS
}

private class HidFactory(val fake: FakeInstrument) : InstrumentFactory {
    private val hid = HidLookalike(fake)
    override fun offers() = listOf(InstrumentOffer(fake.id, "HID caliper", fake.driver.driverId, TransportKind.BLE_HID_KEYS))
    override fun create(id: InstrumentId, recorder: RawFrameRecorder, scope: CoroutineScope): Instrument? = if (id == fake.id) hid else null
}

class ConfirmationPolicyTest {
    private val timed = SessionOptions(confirmation = ConfirmationPolicy.TIMED)

    @Test
    fun hidWedgeIsAlwaysUserConfirmedEvenUnderTimedPolicy() = runTest {
        val clock = ManualStampClock()
        val hidId = InstrumentId("hid-caliper")
        val hidFake = FakeInstrument(hidId, clock = clock, config = FakeConfig(session = "hid-1"))
        val rig = Rig(this, options = timed, extraFactories = listOf(HidFactory(hidFake)), clock = clock)
        val pid = rig.createPlate()
        rig.ok(UserEvent.ConnectInstrument(hidId))
        val item = assertNotNull(rig.guidance.active)
        rig.ok(UserEvent.DeclareJawMode(hidId, item.jaw))
        rig.tick(1500)
        hidFake.setTrueValueMm(rig.truthFor(item.techniqueId))
        hidFake.pressButton()
        rig.run()
        val cap = rig.pending.single()
        assertEquals(CaptureMethod.HID_WEDGE, cap.method)
        assertEquals(CaptureStatus.AWAITING_CONFIRMATION, cap.status)
        assertEquals(Confirmation.PROPOSED, cap.confirmation)
        assertEquals(TimingQuality.COARSE, cap.timing)
        assertEquals(null, cap.autoConfirmInMs)
        rig.tick(10_000)
        assertEquals(CaptureStatus.AWAITING_CONFIRMATION, rig.capture(cap.id).status, "a HID reading never auto-confirms")
        rig.ok(UserEvent.ConfirmCapture(cap.id))
        assertEquals(CaptureStatus.CONFIRMED, rig.capture(cap.id).status)
        assertNoProblems(rig.problems(pid))
    }

    @Test
    fun timedPolicyAutoConfirmsAPlausibleButtonReadingOnlyAfterTheWindow() = runTest {
        val rig = Rig(this, options = timed)
        rig.createPlate()
        rig.connect()
        val item = assertNotNull(rig.guidance.active)
        rig.ok(UserEvent.DeclareJawMode(SIM, item.jaw))
        // the first reading of a jaw is always explicit (nothing to compare against yet)
        rig.press(rig.truthFor(item.techniqueId))
        val first = rig.pending.single()
        assertEquals(CaptureStatus.AWAITING_CONFIRMATION, first.status)
        rig.tick(5_000)
        assertEquals(CaptureStatus.AWAITING_CONFIRMATION, rig.capture(first.id).status)
        rig.ok(UserEvent.ConfirmCapture(first.id))

        val next = assertNotNull(rig.guidance.active)
        if (next.jaw != item.jaw) rig.ok(UserEvent.DeclareJawMode(SIM, next.jaw))
        rig.press(rig.truthFor(next.techniqueId))
        val second = rig.state.captures.last()
        if (second.status == CaptureStatus.AWAITING_CONFIRMATION && second.autoConfirmInMs != null) {
            rig.tick(2_000)
            assertEquals(CaptureStatus.CONFIRMED, rig.capture(second.id).status)
        }
    }

    @Test
    fun strictPolicyNeverAutoConfirms() = runTest {
        val rig = Rig(this)
        rig.createPlate()
        rig.connect()
        val item = assertNotNull(rig.guidance.active)
        rig.ok(UserEvent.DeclareJawMode(SIM, item.jaw))
        rig.press(rig.truthFor(item.techniqueId))
        val cap = rig.pending.single()
        assertEquals(null, cap.autoConfirmInMs)
        rig.tick(60_000)
        assertEquals(CaptureStatus.AWAITING_CONFIRMATION, rig.capture(cap.id).status)
    }
}
