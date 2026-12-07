package io.github.bearyjd.metrologie.drivers.android

import io.github.bearyjd.metrologie.core.model.DriverRef
import io.github.bearyjd.metrologie.core.model.InstrumentCapability
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.InstrumentType
import io.github.bearyjd.metrologie.core.model.Magnitude
import io.github.bearyjd.metrologie.drivers.api.AcquisitionEvent
import io.github.bearyjd.metrologie.drivers.api.DecodedEvent
import io.github.bearyjd.metrologie.drivers.api.DecodingInstrument
import io.github.bearyjd.metrologie.drivers.api.Hex
import io.github.bearyjd.metrologie.drivers.api.HidDeviceInfo
import io.github.bearyjd.metrologie.drivers.api.ManualStampClock
import io.github.bearyjd.metrologie.drivers.decoders.HidWedgeDecoder
import io.github.bearyjd.metrologie.drivers.decoders.KeyKind
import io.github.bearyjd.metrologie.drivers.decoders.Sylvac
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest

// Android KeyEvent constants (compile-time constants, inlined; no framework calls are made in these tests).
private const val KEYCODE_ENTER = 66
private const val KEYCODE_TAB = 61
private const val KEYCODE_SHIFT_LEFT = 59
private const val KEYCODE_NUMPAD_ENTER = 160

@OptIn(ExperimentalCoroutinesApi::class)
class AndroidDriversTest {

    @Test fun adParserDecodesSylvacStyleAdvert() {
        // Flags 0x06; complete name "SY12"; service data on 0x5000 = E8 23 03 00 (20.58 in display units x 1e-4).
        val ad = Hex.decode("020106" + "050953593132" + "0716" + "0050" + "e8230300")!!
        val p = AdParser.parse(ad)
        assertEquals(0x06, p.flags); assertEquals("SY12", p.name)
        assertEquals(mapOf("00005000-0000-1000-8000-00805f9b34fb" to "e8230300"), p.serviceDataHex)
        val a = AdParser.toAdvert("AA:BB", null, -60, true, ad)
        assertEquals("SY12", a.name); assertEquals(0x06, a.flags)
        assertEquals("20.5800", Sylvac.advertValue(Hex.decode(a.serviceDataHex.values.single())!!)!!.toString())
        assertEquals(Sylvac.BtProfile.SIMPLE, Sylvac.profileFromFlags(a.flags))
    }

    @Test fun adParserUuidsAndManufacturer() {
        val svc16 = "03030f18" // incomplete 16-bit list: 0x180F (battery) after LE swap
        val svc128 = "1107" + "00112233445566778899aabbccddeeff"
        val man = "05ff4c000102" // company 0x004C, data 01 02
        val p = AdParser.parse(Hex.decode("020106" + svc16 + svc128 + man)!!)
        assertTrue("0000180f-0000-1000-8000-00805f9b34fb" in p.serviceUuids)
        assertTrue("ffeeddcc-bbaa-9988-7766-554433221100" in p.serviceUuids)
        assertEquals("0102", p.manufacturerDataHex[0x004C])
    }

    @Test fun adParserNeverThrowsOnGarbage() {
        val rnd = kotlin.random.Random(11)
        repeat(3000) {
            val b = ByteArray(rnd.nextInt(0, 64)) { rnd.nextInt(256).toByte() }
            AdParser.parse(b)
        }
        AdParser.parse(ByteArray(0)); AdParser.parse(byteArrayOf(5, 9, 1)); AdParser.parse(byteArrayOf(0, 0, 0))
    }

    @Test fun keyClassifier() {
        assertEquals(KeyKind.F24 to null, KeyClassifier.classify(0, 194, 0))
        assertEquals(KeyKind.ENTER to null, KeyClassifier.classify(KEYCODE_ENTER, 28, 10))
        assertEquals(KeyKind.ENTER to null, KeyClassifier.classify(KEYCODE_NUMPAD_ENTER, 96, 0))
        assertEquals(KeyKind.TAB to null, KeyClassifier.classify(KEYCODE_TAB, 15, 9))
        assertEquals(KeyKind.MODIFIER to null, KeyClassifier.classify(KEYCODE_SHIFT_LEFT, 42, 0))
        assertEquals(KeyKind.CHAR to '5', KeyClassifier.classify(12, 6, '5'.code))
        assertEquals(KeyKind.CHAR to ' ', KeyClassifier.classify(62, 57, ' '.code))
        assertEquals(KeyKind.OTHER to null, KeyClassifier.classify(0, 1, 0))
        assertEquals(KeyKind.OTHER to null, KeyClassifier.classify(1, 1, 0x80000000.toInt() or '`'.code), "combining accent flag")
        assertEquals(KeyKind.OTHER to null, KeyClassifier.classify(1, 1, 127))
    }

    private val caliper = HidDeviceInfo("iGaging Caliper", 0x1234, 0x5678)
    private val myKeyboard = HidDeviceInfo("Logitech K380", 0x046d, 0xb342)

    @Test fun deviceFilter() {
        assertFalse(HidDeviceFilter().matches(caliper), "empty filter matches nothing")
        assertTrue(HidDeviceFilter(nameContains = "caliper").matches(caliper))
        assertFalse(HidDeviceFilter(nameContains = "caliper").matches(myKeyboard))
        assertTrue(HidDeviceFilter(vendorId = 0x1234, productId = 0x5678).matches(caliper))
        assertFalse(HidDeviceFilter(vendorId = 0x1234, productId = 0x9999).matches(caliper))
        assertFalse(HidDeviceFilter(nameContains = "caliper").matches(null))
    }

    @Test fun sinkConsumesOnlyTheInstrumentKeyboardAndDropsRepeats() = runTest {
        val clock = ManualStampClock()
        val sink = HidKeySink(HidDeviceFilter(nameContains = "caliper"), clock)
        val got = ArrayList<io.github.bearyjd.metrologie.drivers.decoders.KeyInput>()
        val seen = ArrayList<Any>()
        val j = launch(UnconfinedTestDispatcher(testScheduler)) { sink.keys.collect { got += it } }
        val j2 = launch(UnconfinedTestDispatcher(testScheduler)) { sink.seen.collect { seen += it } }
        assertFalse(sink.handle(myKeyboard, true, 12, 6, '5'.code), "user's own keyboard is not consumed")
        assertTrue(sink.handle(caliper, true, 12, 6, '5'.code))
        assertTrue(sink.handle(caliper, true, 12, 6, '5'.code, repeatCount = 1))
        assertTrue(sink.handle(caliper, false, 12, 6, '5'.code))
        j.cancel(); j2.cancel()
        assertEquals(2, got.size); assertTrue(got[0].down); assertFalse(got[1].down)
        assertEquals(3 + 1, seen.size, "inspector sees every key including the other keyboard")
    }

    @Test fun permissionLogic() {
        assertEquals(listOf(BlePermissions.SCAN, BlePermissions.CONNECT), BlePermissions.missing(emptySet()))
        assertEquals(BlePermissionState.Granted, BlePermissions.state(BlePermissions.REQUIRED.toSet(), false) { false })
        assertEquals(BlePermissionState.NeedsRequest(BlePermissions.REQUIRED), BlePermissions.state(emptySet(), false) { false })
        assertEquals(BlePermissionState.NeedsRequest(BlePermissions.REQUIRED), BlePermissions.state(emptySet(), true) { true })
        assertEquals(BlePermissionState.PermanentlyDenied(listOf(BlePermissions.CONNECT)), BlePermissions.state(setOf(BlePermissions.SCAN), true) { false })
        assertEquals(setOf(BlePermissions.SCAN), BlePermissions.grantedFrom(mapOf(BlePermissions.SCAN to true, BlePermissions.CONNECT to false)))
    }

    /** HID sink -> transport -> real decoder -> reading, driven by virtual time (silence rule included). */
    @Test fun hidEndToEndThroughTransportAndDecoder() = runTest {
        val clock = ManualStampClock()
        val sink = HidKeySink(HidDeviceFilter(nameContains = "caliper"), clock)
        val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        val inst = DecodingInstrument(
            InstrumentId("hid-1"), InstrumentType.CALIPER, DriverRef("hid-wedge", "hid.wedge/1", "0.1.0"), HidKeyTransport(sink.keys, "s1", InstrumentId("hid-1"), clock),
            HidWedgeDecoder(), clock, scope, setOf(InstrumentCapability.LENGTH_SOURCE, InstrumentCapability.BUTTON_CAPTURE), tickIntervalMs = 50,
        )
        val readings = ArrayList<DecodedEvent.Reading>()
        val j = scope.launch { inst.events.collect { if (it is AcquisitionEvent.Decoded && it.event is DecodedEvent.Reading) readings += it.event as DecodedEvent.Reading } }
        inst.start()
        fun key(char: Char) { clock.advanceMs(20); sink.handle(caliper, true, 7, 7, char.code); sink.handle(caliper, false, 7, 7, char.code) }
        clock.advanceMs(10); sink.handle(caliper, true, 0, 194, 0) // F24 prefix
        key(' '); "12.34".forEach { key(it) }
        // No Enter: the 400 ms silence rule must fire from the tick job.
        clock.advanceMs(450); advanceTimeBy(500)
        j.cancel(); inst.close()
        assertEquals(1, readings.size)
        assertEquals("12.34", ((readings[0].value!!.magnitude) as Magnitude.Exact).d.toString())
        assertNull(readings.getOrNull(1))
    }
}
