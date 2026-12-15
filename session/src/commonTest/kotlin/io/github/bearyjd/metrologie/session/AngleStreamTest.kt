package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.Dimension
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.drivers.api.AcquisitionEvent
import io.github.bearyjd.metrologie.drivers.api.DecodedEvent
import io.github.bearyjd.metrologie.drivers.api.FakeConfig
import io.github.bearyjd.metrologie.drivers.api.FakeInstrument
import io.github.bearyjd.metrologie.drivers.api.Instrument
import io.github.bearyjd.metrologie.drivers.api.ManualStampClock
import io.github.bearyjd.metrologie.drivers.api.RawFrameRecorder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest

/** A streaming instrument whose decoded readings are angles (as a Sylvac angle gauge reports degrees). */
internal class AngleLookalike(val inner: FakeInstrument) : Instrument by inner {
    override val transportKind: TransportKind = TransportKind.BLE_GATT
    override val events: Flow<AcquisitionEvent> = inner.events.map { e ->
        if (e is AcquisitionEvent.Decoded && e.event is DecodedEvent.Reading) {
            val r = e.event as DecodedEvent.Reading
            e.copy(event = r.copy(value = r.value?.copy(dimension = Dimension.ANGLE)))
        } else e
    }
}

internal class AngleFactory(val fake: FakeInstrument) : InstrumentFactory {
    private val angle = AngleLookalike(fake)
    override fun offers() = listOf(InstrumentOffer(fake.id, "Angle gauge", fake.driver.driverId, TransportKind.BLE_GATT))
    override fun create(id: InstrumentId, recorder: RawFrameRecorder, scope: CoroutineScope): Instrument? = if (id == fake.id) angle else null
}

class AngleStreamTest {
    @Test
    fun angleLiveStreamIsNeverStoredAsMillimetres() = runTest {
        val clock = ManualStampClock()
        val id = InstrumentId("angle-1")
        val fake = FakeInstrument(id, clock = clock, config = FakeConfig(session = "ang-1"))
        val rig = Rig(this, extraFactories = listOf(AngleFactory(fake)), clock = clock)
        rig.createPlate()
        rig.ok(UserEvent.ConnectInstrument(id))
        rig.ok(UserEvent.DeclareJawMode(id, rig.guidance.active!!.jaw))

        // hold a steady value far longer than the stable window; a length would be captured automatically
        fake.setTrueValueMm(rig.truthFor(rig.guidance.active!!.techniqueId))
        repeat(40) { rig.tick(100); fake.sample(); rig.run() }
        rig.tick(2000)

        assertEquals(emptyList(), rig.state.captures, "no angle sample became a capture")
        assertTrue(rig.state.notices.any { "not a length" in it.text }, "the user is told")
        assertEquals(1, rig.state.notices.count { "not a length" in it.text }, "one notice per connection")

        val r = rig.send(UserEvent.CaptureLive(id))
        assertTrue(!r.ok, "tap-to-capture of an angle is rejected: $r")
        assertEquals(emptyList(), rig.state.captures)
    }
}
