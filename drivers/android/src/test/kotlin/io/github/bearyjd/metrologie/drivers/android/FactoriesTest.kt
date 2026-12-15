package io.github.bearyjd.metrologie.drivers.android

import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import io.github.bearyjd.metrologie.drivers.decoders.PublicTracePolicy
import io.github.bearyjd.metrologie.drivers.api.TraceRecorder
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.FrameKind
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.drivers.api.Advert
import io.github.bearyjd.metrologie.drivers.api.DeviceTable
import io.github.bearyjd.metrologie.drivers.api.GattCharacteristic
import io.github.bearyjd.metrologie.drivers.api.GattProperty
import io.github.bearyjd.metrologie.drivers.api.GattService
import io.github.bearyjd.metrologie.drivers.api.GattSnapshot
import io.github.bearyjd.metrologie.drivers.api.HidDeviceInfo
import io.github.bearyjd.metrologie.drivers.api.LinkState
import io.github.bearyjd.metrologie.drivers.api.ManualStampClock
import io.github.bearyjd.metrologie.drivers.decoders.DriverRegistry
import io.github.bearyjd.metrologie.drivers.decoders.KeyInput
import io.github.bearyjd.metrologie.drivers.decoders.KeyKind
import io.github.bearyjd.metrologie.drivers.decoders.Sylvac
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Pure logic of the real instrument factories and the diagnostic log. Nothing here touches a radio or a keyboard. */
class FactoriesTest {
    private val registry = DriverRegistry.default()
    private fun entry(a: Advert, last: Long = 0) = DeviceTable.Entry(a, 0, last, 1)

    @Test fun sylvacRecognisedByNamePrefixAndByServiceUuid() {
        val byName = BleOffers.offerFor(Advert("AA:01", "SY123", connectable = true), registry)!!
        assertEquals("sylvac", byName.driverId); assertEquals(TransportKind.BLE_GATT, byName.transport)
        assertTrue(byName.label.startsWith("Sylvac")); assertEquals(BleOffers.idFor("AA:01"), byName.id); assertTrue(byName.id.v.none { it in ":/\\" } && !byName.id.v.contains("AA:01"))
        val byUuid = BleOffers.offerFor(Advert("AA:02", "Something", serviceUuids = setOf(Sylvac.SDS_SERVICE)), registry)!!
        assertEquals("sylvac", byUuid.driverId)
    }

    @Test fun unknownNamedDeviceIsOfferedToTheInspector() {
        val o = BleOffers.offerFor(Advert("AA:03", "I-DCB", connectable = true), registry)!!
        assertEquals(BleOffers.INSPECTOR_DRIVER, o.driverId)
        assertTrue(o.label.startsWith("Unknown BLE device — open inspector"))
        assertTrue("I-DCB" in o.label)
    }

    @Test fun unnamedOrNonConnectableDevicesAreNotOffered() {
        assertNull(BleOffers.offerFor(Advert("AA:04", null, connectable = true), registry))
        assertNull(BleOffers.offerFor(Advert("AA:05", " "), registry))
        assertNull(BleOffers.offerFor(Advert("AA:06", "Beacon", connectable = false), registry))
    }

    @Test fun offersAgeOutExceptConnectedAndCapUnknowns() {
        val now = 100_000_000_000L
        val fresh = (1..10).map { entry(Advert("U:$it", "Dev$it", rssi = -40 - it, connectable = true), now) }
        val stale = entry(Advert("OLD:1", "Old", connectable = true), now - 60_000_000_000L)
        val staleSylvac = entry(Advert("SYL:1", "SY9", connectable = true), now - 60_000_000_000L)
        val offers = BleOffers.offers(fresh + stale + staleSylvac, registry, now, 30_000_000_000L, keep = setOf(BleOffers.idFor("SYL:1")), maxUnknown = 3)
        assertEquals(listOf("SYL:1", "U:1", "U:2", "U:3").map { BleOffers.idFor(it) }, offers.map { it.id }, "known first; unknown by signal, capped; stale dropped")
        assertTrue(offers.none { it.id == BleOffers.idFor("OLD:1") })
    }

    @Test fun addressDerivedKeysNeverContainTheAddress() {
        val mac = "AA:BB:CC:DD:EE:FF"
        val k = BleOffers.keyFor(mac)
        assertEquals(16, k.length)
        assertTrue(k.all { it in '0'..'9' || it in 'a'..'f' })
        assertFalse(k.contains("AABBCCDDEEFF", ignoreCase = true))
        assertEquals(k, BleOffers.keyFor(mac)); assertTrue(k != BleOffers.keyFor(mac, "salt"))
    }

    // ---- HID key filtering

    private val caliperInfo = HidDeviceInfo("GemRed I-DCB", 0x1234, 0x5678, "d1")
    private val caliperSrc = HidSourceInfo(7, "GemRed I-DCB", 0x1234, 0x5678, virtual = false, alphabetic = true)
    private val imeSrc = HidSourceInfo(-1, "Virtual", 0, 0, virtual = true, alphabetic = true)
    private val gpioSrc = HidSourceInfo(2, "gpio-keys", 0, 0, virtual = false, alphabetic = false)

    @Test fun eligibilityRejectsOnScreenAndInternalSources() {
        assertNull(HidEligibility.ineligibleReason(caliperSrc))
        assertNotNull(HidEligibility.ineligibleReason(imeSrc))
        assertNotNull(HidEligibility.ineligibleReason(gpioSrc))
        assertNotNull(HidEligibility.ineligibleReason(HidSourceInfo(3, "mystery", 0, 0, virtual = false, alphabetic = false)))
        assertNotNull(HidEligibility.ineligibleReason(HidSourceInfo(-1, "x", 1, 1, virtual = false, alphabetic = true)))
    }

    @Test fun sinkCapturesEligibleKeyboardOnlyWhileTheInstrumentIsOpen() {
        val clock = ManualStampClock()
        val sink = HidKeySink(HidDeviceFilter(), clock)
        // Instrument closed: nothing consumed, the user's keyboard keeps working.
        assertFalse(sink.handle(caliperInfo, true, 8, 3, '1'.code, source = caliperSrc))
        sink.captureAnyEligible = true
        assertTrue(sink.handle(caliperInfo, true, 8, 3, '1'.code, source = caliperSrc))
        assertFalse(sink.handle(HidDeviceInfo("Virtual", 0, 0), true, 8, 3, '1'.code, source = imeSrc), "on-screen keyboard never captured")
        assertFalse(sink.handle(HidDeviceInfo("gpio-keys", 0, 0), true, 24, 115, 0, source = gpioSrc), "volume keys never captured")
        assertFalse(sink.handle(caliperInfo, true, 8, 3, '1'.code), "no source info and empty filter: not ours")
    }

    private val source = keyboardTraceSource(caliperSrc.deviceId)
    private val twinSrc = caliperSrc.copy(deviceId = caliperSrc.deviceId + 1) // same name, same descriptor

    private fun tracingSink(): Pair<HidKeySink, TraceRecorder> {
        val trace = TraceRecorder(PublicTracePolicy)
        return HidKeySink(HidDeviceFilter(), ManualStampClock(), trace = trace).also { it.traceSource = source } to trace
    }

    private fun HidKeySink.digit(down: Boolean, from: HidSourceInfo = caliperSrc, repeat: Int = 0) =
        handle(caliperInfo, down, 8, 3, '1'.code, repeat, from)

    private fun HidKeySink.enter(down: Boolean, from: HidSourceInfo = caliperSrc) = handle(caliperInfo, down, 66, 28, 0, source = from)

    @Test fun sinkRecordsAndConsumesOnlyTheChosenDeviceAndOnlyWhileRecording() {
        val (sink, trace) = tracingSink()
        assertFalse(sink.digit(true), "selected but not recording: typing works")
        assertFalse(sink.digit(false))
        trace.start(source, 0)
        assertFalse(sink.digit(true, twinSrc), "a second keyboard with the same descriptor")
        assertFalse(sink.digit(false, twinSrc))
        assertTrue(sink.digit(true))
        assertTrue(sink.digit(true, repeat = 1), "a repeat is consumed")
        assertTrue(sink.digit(false))
        trace.stop()
        assertFalse(sink.digit(true))
        assertEquals(listOf(FrameKind.KEY_DOWN, FrameKind.KEY_UP), trace.export().frames.map { it.kind })
    }

    @Test fun aPressKeepsItsRouteWhenRecordingStartsOrStopsWhileItIsHeld() {
        val (sink, trace) = tracingSink()
        assertFalse(sink.digit(true))
        trace.start(source, 0)
        assertFalse(sink.digit(true, repeat = 1))
        assertFalse(sink.digit(false))
        assertTrue(sink.digit(true))
        trace.stop()
        sink.traceSource = null
        assertTrue(sink.digit(true, repeat = 1))
        assertTrue(sink.digit(false))
    }

    @Test fun enterFromTheChosenDeviceNeverReachesTheScreen() {
        val (sink, _) = tracingSink()
        assertTrue(sink.enter(true))
        assertTrue(sink.enter(false))
        assertFalse(sink.enter(true, twinSrc))
        sink.traceSource = null
        assertFalse(sink.enter(true))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun whileRecordingAKeyboardTheLiveInstrumentSeesTheSameStreamAsTheTrace() = runTest {
        val (sink, trace) = tracingSink()
        sink.captureAnyEligible = true
        val live = ArrayList<KeyInput>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { sink.keys.collect { live += it } }
        trace.start(source, 0)
        assertTrue(sink.digit(true))
        assertTrue(sink.enter(true, twinSrc), "still consumed while the instrument is open")
        assertEquals(listOf(KeyKind.CHAR), live.map { it.kind })
        assertEquals(1, trace.state.value.frameCount)
        trace.stop()
        sink.enter(true, twinSrc)
        assertEquals(listOf(KeyKind.CHAR, KeyKind.ENTER), live.map { it.kind })
    }

    @Test fun keysOfTheInstrumentKeyboardKeptFromReadingsDuringATraceAreCounted() {
        val (sink, trace) = tracingSink()
        sink.captureAnyEligible = true
        sink.digit(true, twinSrc)
        assertEquals(0, sink.suppressedDuringTrace.value, "not recording: the keys feed the readings")
        trace.start(source, 0)
        sink.digit(true, twinSrc)
        sink.digit(true, twinSrc, repeat = 1)
        sink.digit(false, twinSrc)
        assertEquals(1, sink.suppressedDuringTrace.value, "one press, not its repeat or release")
        sink.digit(true)
        assertEquals(1, sink.suppressedDuringTrace.value, "the recorded keyboard is not suppressed")
        sink.resetSuppressed()
        assertEquals(0, sink.suppressedDuringTrace.value)
    }

    @Test fun logRecordsIgnoredAndMatchedKeysWithReason() {
        val clock = ManualStampClock()
        val log = RawInputLog(clock)
        val sink = HidKeySink(HidDeviceFilter(), clock, log)
        sink.captureAnyEligible = true
        sink.handle(caliperInfo, true, 8, 194, 0, source = caliperSrc)
        sink.handle(HidDeviceInfo("Virtual", 0, 0), true, 8, 3, '1'.code, source = imeSrc)
        val text = log.render().joinToString("\n")
        assertTrue("scan=194" in text && "kind=F24" in text && "-> instrument" in text, text)
        assertTrue("IGNORED(virtual device" in text, text)
        assertTrue("ignored so far: 1" in text)
        assertTrue("dev='GemRed I-DCB'" in text && "vid=0x1234" in text && "desc=d1" in text)
    }

    // ---- log formatting

    @Test fun clockFormatsUtcTimeOfDay() {
        assertEquals("00:00:00.000", RawLogFormat.clock(0))
        assertEquals("13:45:09.007", RawLogFormat.clock(((13 * 60 + 45) * 60 + 9) * 1000L + 7 + 3 * 86_400_000L))
    }

    @Test fun keyLineShowsAllFields() {
        val k = KeyInput(KeyKind.CHAR, '7', 5_000_000_000L, 14, 8, "Dev", true)
        val s = RawLogFormat.hidKey(1_000, HidDeviceInfo("Dev", 1, 2, "abcdef0123456789"), k, matched = true, ignoredReason = null)
        assertTrue("DOWN keyCode=14 scan=8 kind=CHAR char='7' bootMs=5000" in s, s)
        assertTrue("desc=abcdef012345 " in s || s.contains("desc=abcdef012345"), s)
        val other = RawLogFormat.hidKey(1_000, HidDeviceInfo("Dev", 1, 2, "abcdef0123456789"), k, matched = false, ignoredReason = null)
        assertTrue("not captured" in other)
        assertFalse("char=" in other || "'7'" in other, "non-captured keys must not log the typed character: $other")
        assertTrue("scan=8 kind=CHAR" in other)
        val ign = RawLogFormat.hidKey(1_000, null, k, matched = false, ignoredReason = "virtual")
        assertFalse("char=" in ign)
    }

    @Test fun advertAndGattFormatting() {
        val a = Advert("AA:07", "SY1", serviceUuids = setOf("b", "a"), serviceDataHex = mapOf("5000" to "e8"), manufacturerDataHex = mapOf(0x4c to "0102"), rssi = -55, connectable = true)
        val s = RawLogFormat.advert(a, 3)
        assertTrue("SY1  AA:07  rssi=-55 connectable=true n=3" in s && "services=a,b" in s && "manufacturer=0x4c:0102" in s, s)
        val g = RawLogFormat.gatt("SY1", GattSnapshot(listOf(GattService("s1", listOf(GattCharacteristic("c1", setOf(GattProperty.READ, GattProperty.NOTIFY)))))))
        assertEquals(listOf("SY1  services=1", "  service s1", "    char c1 [read|notify]"), g)
    }

    @Test fun logBuffersAreBoundedNewestFirstAndClearable() {
        val clock = ManualStampClock()
        val log = RawInputLog(clock, maxHid = 3)
        repeat(5) { n -> log.hidKey(null, KeyInput(KeyKind.CHAR, '0' + n, 1, n, 0, null, true), matched = false) }
        val lines = log.render()
        val hid = lines.takeWhile { !it.startsWith("== BLE") }.drop(1)
        assertEquals(3, hid.size)
        assertTrue("keyCode=4" in hid.first() && "keyCode=2" in hid.last())
        log.advert(Advert("A", null)); log.advert(Advert("A", "Named"))
        assertTrue(log.render().any { "Named  A" in it && "n=2" in it })
        log.clear()
        assertTrue(log.render().all { !it.contains("keyCode=") })
    }

    @Test fun lostLinkReattemptDecision() {
        val lost = LinkState.Lost("x")
        val iv = LostLinkPolicy.MIN_INTERVAL_NANOS
        assertTrue(LostLinkPolicy.shouldReattempt(lost, true, 100, null))
        assertFalse(LostLinkPolicy.shouldReattempt(lost, false, 100, null))              // background
        assertFalse(LostLinkPolicy.shouldReattempt(LinkState.Ready, true, 100, null))     // not lost
        assertFalse(LostLinkPolicy.shouldReattempt(LinkState.Reconnecting(1, 1), true, 100, null))
        assertFalse(LostLinkPolicy.shouldReattempt(lost, true, 100 + iv - 1, 100))        // rate limited
        assertTrue(LostLinkPolicy.shouldReattempt(lost, true, 100 + iv, 100))
        // Device absent (no recent advert): a refresh must not restart a connect cycle.
        assertFalse(LostLinkPolicy.shouldReattempt(lost, true, 100, null, advertisedRecently = false))
    }
}
