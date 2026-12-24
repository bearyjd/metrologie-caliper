package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.drivers.api.FakeConfig
import io.github.bearyjd.metrologie.drivers.api.FakeInstrument
import io.github.bearyjd.metrologie.drivers.api.Instrument
import io.github.bearyjd.metrologie.drivers.api.ManualStampClock
import io.github.bearyjd.metrologie.drivers.api.RawFrameRecorder
import io.github.bearyjd.metrologie.project.Ledgers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest

/** The phone wizard's caliper step and the pairing sheet on Home both connect while no project may be open, as on a fresh install. */
class ConnectWithoutProjectTest {
    private val Rig.connected: Boolean get() = state.instruments.single { it.id == SIM }.connected

    /** A reading no plate dimension has, so that it can be searched for in a project's files. */
    private val before = 77.77

    private fun Rig.storedText(pid: String): String =
        fs.listRecursively(root / pid).filter { fs.metadata(it).isRegularFile }.joinToString("\n") { fs.read(it) { readUtf8() } }

    private fun Rig.rawLines(pid: String): Int =
        fs.listRecursively(root / pid / "raw").filter { fs.metadata(it).isRegularFile }.sumOf { p -> fs.read(p) { readUtf8() }.lines().count { it.isNotBlank() } }

    /** The wizard: a fresh install, connect in the caliper step, then the project is created. */
    @Test fun aCaliperConnectedOnAFreshInstallCarriesOverIntoTheNewProject() = runTest {
        val rig = Rig(this)
        rig.ok(UserEvent.RefreshInstruments)
        rig.connect()
        assertTrue(rig.connected)
        assertNull(rig.state.project)

        rig.press(before)
        val told = assertNotNull(rig.state.unusedReading, "a reading with no project is not dropped without a word")
        assertEquals("Reading not saved, no project is open: 77.77 mm", told.text, "short enough for the two lines Android shows")
        assertTrue(told in rig.state.notices)
        assertNull(rig.state.project, "a reading creates no project")
        assertFalse(rig.fs.exists(rig.root) && rig.fs.list(rig.root).isNotEmpty(), "and writes nothing")

        val pid = rig.createPlate()
        assertTrue(rig.connected)
        assertNull(rig.state.unusedReading)
        assertEquals(emptyList(), rig.state.captures, "the earlier reading does not turn up in the project")
        assertEquals(listOf(SIM.v), rig.entries(pid, Ledgers.INSTRUMENTS).map { it.entityId })
        assertTrue(rig.reopen(pid).manifestSnapshot.synthetic, "a simulated caliper marks the project it is carried into")
        rig.measureAndConfirm()
        rig.ok(UserEvent.CloseProject)
        assertEquals(1, rig.rawLines(pid), "only the frame of the reading taken in the project")
        assertFalse("77.77" in rig.storedText(pid))
        assertNoProblems(rig.problems(pid))
    }

    /** The pill on Home: a project exists, none is open, and it is opened after connecting. */
    @Test fun aCaliperConnectedWithNoProjectOpenCarriesOverIntoTheOpenedOne() = runTest {
        val rig = Rig(this)
        val other = rig.createPlate(name = "Other")
        rig.ok(UserEvent.CloseProject)
        val pid = rig.createPlate()
        rig.ok(UserEvent.CloseProject)

        rig.connect()
        rig.press(before)
        rig.ok(UserEvent.OpenProject(pid))
        assertTrue(rig.connected)
        rig.measureAndConfirm()
        rig.ok(UserEvent.CloseProject)
        assertFalse(rig.connected, "closing a project still disconnects")
        assertTrue(rig.entries(pid, Ledgers.MEASUREMENTS).isNotEmpty())
        assertTrue(rig.entries(other, Ledgers.MEASUREMENTS).isEmpty() && rig.entries(other, Ledgers.INSTRUMENTS).isEmpty())
        for (p in listOf(pid, other)) assertFalse("77.77" in rig.storedText(p))
        assertNoProblems(rig.problems(pid))
    }

    /** Small steps: the clock the samples are stamped with only moves with [Rig.tick]. */
    private fun Rig.stream(ms: Int) = repeat(ms / 50) { tick(50) }

    /** A streaming value that already rested on something before the project existed is not a reading of it. */
    @Test fun aValueRestingSinceBeforeTheProjectIsNotCaptured() = runTest {
        val rig = Rig(this)
        rig.connect()
        val stream = rig.caliper.startStreaming(rig.scope)
        try {
            rig.caliper.setTrueValueMm(60.12)
            rig.stream(3000)
            rig.createPlate()
            rig.stream(5000)
            assertEquals(emptyList(), rig.state.captures)
            rig.caliper.setTrueValueMm(40.05)
            rig.stream(5000)
            assertEquals(listOf(40.05), rig.state.captures.map { it.valueMm })
        } finally {
            stream.cancelAndJoin()
        }
    }

    /** Opening a project must not turn its real readings SYNTHETIC because a simulator happens to be connected. */
    @Test fun aSimulatorIsNotCarriedIntoAProjectWithRealReadings() = runTest {
        val rig = Rig(this)
        val pid = rig.createPlate()
        rig.ok(UserEvent.EnterManualReading("60.12", assertNotNull(rig.guidance.active).id))
        rig.ok(UserEvent.CloseProject)
        rig.connect()
        rig.ok(UserEvent.OpenProject(pid))
        assertFalse(rig.connected)
        assertTrue(rig.state.notices.any { "SYNTHETIC" in it.text })
        rig.ok(UserEvent.CloseProject)
        assertFalse(rig.reopen(pid).manifestSnapshot.synthetic)
    }

    /** After a loss the entry stays, and connecting it again must not answer "already connected". */
    @Test fun aLostInstrumentIsConnectedAgain() = runTest {
        val rig = Rig(this)
        rig.createPlate()
        rig.connect()
        rig.caliper.sample(); rig.run()
        rig.caliper.disconnect(); rig.run()
        val lost = rig.state.instruments.single { it.id == SIM }
        assertTrue(lost.connected && lost.link == LinkView.LOST)
        assertFalse(rig.send(UserEvent.CaptureLive(SIM)).ok, "the last value before the loss is no reading")
        rig.connect()
        assertEquals(LinkView.READY, rig.state.instruments.single { it.id == SIM }.link)
        rig.press(60.12)
        assertEquals(1, rig.state.captures.size, "one connection, so one capture per press")
    }

    /** A Bluetooth caliper reconnects by itself. What it showed before the loss is not where the jaws are now. */
    @Test fun aValueFromBeforeAReconnectIsNotLive() = runTest {
        val rig = Rig(this)
        fun view() = rig.state.instruments.single { it.id == SIM }
        rig.createPlate()
        rig.connect()
        rig.caliper.setTrueValueMm(60.12); rig.caliper.sample(); rig.run()
        assertEquals("60.12", view().live?.text)
        rig.caliper.disconnect(); rig.run()
        rig.caliper.setTrueValueMm(12.34)
        rig.caliper.connect(); rig.run()   // the same instrument, not a new Connect
        assertEquals(LinkView.READY, view().link)
        assertNull(view().live)
        assertFalse(rig.send(UserEvent.CaptureLive(SIM)).ok)
        assertEquals(emptyList(), rig.state.captures)
        rig.caliper.sample(); rig.run()
        assertEquals("12.34", view().live?.text)
        rig.ok(UserEvent.CaptureLive(SIM))
        assertEquals(listOf(12.34), rig.state.captures.map { it.valueMm })
    }

    /** A keyboard comes back under another id. Its old entry goes once one is connected, and only then. */
    @Test fun connectingAKeyboardRemovesTheLostOnes() = runTest {
        val clock = ManualStampClock()
        val ids = listOf("hid-keyboard-7", "hid-keyboard-13").map(::InstrumentId)
        val keyboards = ids.associateWith { FakeInstrument(it, clock = clock, config = FakeConfig(session = it.v)) }
        val present = ids.toMutableSet()
        val factory = object : InstrumentFactory {
            override fun offers() = present.map { InstrumentOffer(it, it.v, "hid-wedge", TransportKind.BLE_HID_KEYS) }
            override fun create(id: InstrumentId, recorder: RawFrameRecorder, scope: CoroutineScope): Instrument? = keyboards[id]
        }
        val rig = Rig(this, extraFactories = listOf(factory), clock = clock)
        fun view(n: Int) = rig.state.instruments.single { it.id == ids[n] }
        rig.connect()
        rig.ok(UserEvent.ConnectInstrument(ids[0]))
        keyboards.getValue(ids[0]).disconnect(); rig.run()
        present -= ids[0]
        val refused = rig.send(UserEvent.ConnectInstrument(ids[0]))
        assertTrue("connect its new entry" in refused.toString(), "$refused")
        assertEquals(LinkView.LOST, view(0).link)
        rig.ok(UserEvent.ConnectInstrument(ids[1]))
        assertTrue(rig.state.instruments.none { it.id == ids[0] })
        assertEquals(LinkView.READY, view(1).link)
        assertTrue(rig.connected, "other instruments stay")
    }

    @Test fun shutdownDisconnectsWithNoProjectOpen() = runTest {
        val rig = Rig(this)
        rig.connect()
        rig.session.shutdown()
        rig.run()
        assertFalse(rig.connected)
        assertNull(rig.caliper.pressButton(), "the instrument is closed")
    }
}
