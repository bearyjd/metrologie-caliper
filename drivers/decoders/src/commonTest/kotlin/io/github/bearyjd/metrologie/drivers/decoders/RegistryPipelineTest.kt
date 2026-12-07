package io.github.bearyjd.metrologie.drivers.decoders

import io.github.bearyjd.metrologie.core.model.DriverRef
import io.github.bearyjd.metrologie.core.model.FrameKind
import io.github.bearyjd.metrologie.core.model.InstrumentCapability
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.InstrumentProfile
import io.github.bearyjd.metrologie.core.model.InstrumentType
import io.github.bearyjd.metrologie.core.model.ProfileChannel
import io.github.bearyjd.metrologie.core.model.ProfileMatch
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.drivers.api.AcquisitionEvent
import io.github.bearyjd.metrologie.drivers.api.Advert
import io.github.bearyjd.metrologie.drivers.api.DecodedEvent
import io.github.bearyjd.metrologie.drivers.api.DecodingInstrument
import io.github.bearyjd.metrologie.drivers.api.FakeConfig
import io.github.bearyjd.metrologie.drivers.api.FakeInstrument
import io.github.bearyjd.metrologie.drivers.api.GattCharacteristic
import io.github.bearyjd.metrologie.drivers.api.GattProperty
import io.github.bearyjd.metrologie.drivers.api.GattService
import io.github.bearyjd.metrologie.drivers.api.GattSnapshot
import io.github.bearyjd.metrologie.drivers.api.Hex
import io.github.bearyjd.metrologie.drivers.api.InMemoryRawFrameRecorder
import io.github.bearyjd.metrologie.drivers.api.LengthSource
import io.github.bearyjd.metrologie.drivers.api.ManualStampClock
import io.github.bearyjd.metrologie.drivers.api.ProtocolDecoder
import io.github.bearyjd.metrologie.drivers.api.RawFrameJsonl
import io.github.bearyjd.metrologie.drivers.api.ReplayTransport
import io.github.bearyjd.metrologie.drivers.api.Uuids
import io.github.bearyjd.metrologie.drivers.api.capability
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class RegistryPipelineTest {
    private val reg = DriverRegistry.default()

    @Test fun sylvacMatchedByNameServiceAndServiceData() {
        val byName = reg.candidates(Advert("A", "SY1234", flags = 0x06))
        assertEquals("sylvac", byName.first().entry.driverId); assertEquals(2, byName.first().confidence)
        val byMty = reg.candidates(Advert("A", "MTY_5"))
        assertEquals("sylvac", byMty.first().entry.driverId)
        val bySvc = reg.candidates(Advert("A", null, serviceUuids = setOf("00005000-0000-1000-8000-00805f9b34fb")))
        assertEquals(3, bySvc.first().confidence)
        val byData = reg.candidates(Advert("A", null, serviceDataHex = mapOf("5000" to "e8230300")))
        assertEquals("sylvac", byData.first().entry.driverId)
        assertTrue(reg.candidates(Advert("A", "Random Speaker")).isEmpty())
    }

    @Test fun hidKeyboardsAreWeakCandidates() {
        val c = reg.candidates(Advert("A", "Bluetooth Keyboard", transport = TransportKind.BLE_HID_KEYS))
        assertEquals("hid-wedge", c.single().entry.driverId); assertEquals(1, c.single().confidence)
        val named = reg.candidates(Advert("A", "iGaging Caliper", transport = TransportKind.BLE_HID_KEYS))
        assertEquals(2, named.single().confidence)
    }

    @Test fun fingerprintGuardsFalsePositives() {
        val e = reg.entry("sylvac")!!
        val good = GattSnapshot(listOf(GattService(Sylvac.SDS_SERVICE, listOf(GattCharacteristic(Sylvac.SDS_MEASUREMENT, setOf(GattProperty.NOTIFY))))))
        assertTrue(reg.confirm(e, good)); assertTrue(!reg.confirm(e, GattSnapshot(emptyList())))
        assertTrue(reg.scanMatchers().contains(io.github.bearyjd.metrologie.drivers.api.AdvertMatcher.NamePrefix("SY")))
    }

    private val profile = InstrumentProfile(
        "acme-1", 1, ProfileMatch(namePrefix = "ACME"),
        listOf(ProfileChannel("0x5020", "int32le", "1e-9 m"), ProfileChannel("0x5030", "uint16le", "1e-2 mm", InstrumentCapability.BUTTON_CAPTURE)),
        setOf(InstrumentCapability.LENGTH_SOURCE),
    )

    @Test fun profilesMapToDecoders() {
        val r = DriverRegistry.default(listOf(profile))
        assertNotNull(r.matchProfile(Advert("A", "ACME-77"))); assertNull(r.matchProfile(Advert("A", "other")))
        val dec = r.decoderFor(profile)
        val ev = run(dec as ProtocolDecoder<Unit>, listOf(frame(Uuids.sig(0x5020), "a0063a01"), frame(Uuids.sig(0x5030), "3a07", seq = 2), frame(Uuids.sig(0x5020), "ffffff7f", seq = 3), frame(Uuids.sig(0x5020), "01", seq = 4)))
        val rd = ev.filterIsInstance<DecodedEvent.Reading>()
        assertEquals("20.580000", rd[0].mmText()); assertEquals("18.50", rd[1].mmText()); assertTrue(!rd[2].valid)
        assertEquals(1, ev.filterIsInstance<DecodedEvent.Diagnostic>().size)
        assertTrue(r.scanMatchers().any { it is io.github.bearyjd.metrologie.drivers.api.AdvertMatcher.NamePrefix && it.prefix == "ACME" })
    }

    /** The simulator's frames, run through the real Sylvac decoder, give the simulator's own readings. */
    @Test fun fakeInstrumentAgreesWithSylvacDecoder() {
        val f = FakeInstrument(config = FakeConfig(noiseStdMm = 0.03, seed = 7, initialMm = 33.33)); f.connect()
        val expected = ArrayList<DecodedEvent.Reading>()
        repeat(10) { expected += f.sample()!!.reading }
        expected += f.pressButton()!!.reading
        val decoded = run(SylvacSdsDecoder(), f.rawFrames).filterIsInstance<DecodedEvent.Reading>()
        assertEquals(expected.size, decoded.size)
        expected.zip(decoded).forEach { (e, d) -> assertTrue(e.exact().valueEquals(d.exact()), "${e.mmText()} vs ${d.mmText()}") }
        assertEquals(expected.map { it.kind }, decoded.map { it.kind })
    }

    @Test fun replayThroughInstrumentIsDeterministicEndToEnd() = runTest {
        val f = FakeInstrument(config = FakeConfig(noiseStdMm = 0.02, seed = 3, initialMm = 12.0)); f.connect()
        repeat(30) { f.sample() }; f.pressButton()
        val jsonl = RawFrameJsonl.encodeAll(f.rawFrames)
        suspend fun once(): Pair<List<DecodedEvent>, List<RawFrame>> {
            val frames = RawFrameJsonl.decodeAll(jsonl).frames
            val rec = InMemoryRawFrameRecorder()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
            val inst = DecodingInstrument(
                InstrumentId("i"), InstrumentType.CALIPER, DriverRef("sylvac", "sylvac.sds-sms/1", "0.1.0"), ReplayTransport(frames),
                SylvacSdsDecoder(), ManualStampClock(), scope, setOf(InstrumentCapability.LENGTH_SOURCE), rec,
            )
            val out = ArrayList<DecodedEvent>()
            val lenOut = ArrayList<Any>()
            val j1 = scope.launch { inst.events.collect { if (it is AcquisitionEvent.Decoded) out += it.event } }
            val j2 = scope.launch { inst.capability<LengthSource>()!!.readings.collect { lenOut += it } }
            inst.start(); j1.cancel(); j2.cancel(); inst.close()
            assertEquals(31, lenOut.size)
            return out to rec.frames
        }
        val a = once(); val b = once()
        assertEquals(a, b); assertEquals(f.rawFrames, a.second)
        assertEquals(31, a.first.count { it is DecodedEvent.Reading })
    }

    /** Fuzz-style: random bytes on every known channel and random channels, never an exception, and deterministic. */
    @Test fun fuzzNeverThrowsAndIsDeterministic() {
        val channels = listOf(
            Sylvac.SDS_MEASUREMENT, Sylvac.SDS_PARAMETERS, Sylvac.SMS_DATA, Sylvac.SMS_RESPONSE, Sylvac.BATTERY_LEVEL, Sylvac.DIS_MODEL,
            io.github.bearyjd.metrologie.drivers.api.descriptorChannel(Sylvac.SDS_MEASUREMENT), HidWedge.CHANNEL, Digimatic.CHANNEL,
            ManualEntryDecoder.CHANNEL, "zzz", "",
        )
        val kinds = FrameKind.entries
        fun frames(seed: Int): List<RawFrame> {
            val rnd = Random(seed)
            return (0 until 400).map { i ->
                val len = rnd.nextInt(0, 40)
                val bytes = ByteArray(len) { rnd.nextInt(256).toByte() }
                // bias towards interesting shapes: CR terminators, 4-byte ints, 13 small nibbles
                if (len > 0 && rnd.nextInt(4) == 0) bytes[len - 1] = 13
                val hex = if (rnd.nextInt(15) == 0) "zz9" else Hex.encode(bytes)
                val meta = if (rnd.nextBoolean()) mapOf("key" to KeyKind.entries.random(rnd).name, "code" to "x", "scan" to "194") else emptyMap()
                RawFrame(InstrumentId("i"), "s", i.toLong(), channels.random(rnd), kinds.random(rnd), hex, stampAt(i * rnd.nextLong(1, 500), if (rnd.nextInt(30) == 0) "other" else "b"), meta)
            }
        }
        val decoders: List<ProtocolDecoder<*>> = listOf(
            SylvacSdsDecoder(), HidWedgeDecoder(), DigimaticDecoder(), ManualEntryDecoder(), ProfileDecoder(profile),
        )
        for (seed in 1..40) {
            val fr = frames(seed)
            for (d in decoders) {
                @Suppress("UNCHECKED_CAST") val dd = d as ProtocolDecoder<Any?>
                fun go(): List<DecodedEvent> {
                    var s = dd.initialState(); val out = ArrayList<DecodedEvent>()
                    for (f in fr) {
                        val r = dd.decode(s, f); s = r.state; out += r.events
                        val t = dd.tick(s, f.stamp); s = t.state; out += t.events
                    }
                    return out
                }
                assertEquals(go(), go(), "${d.protocolId} seed $seed")
            }
        }
    }

    @Test fun fuzzNumericTextNeverThrows() {
        val rnd = Random(99)
        val alphabet = "0123456789.,-+ mMiInN\"°'/&é\r\n−abc"
        repeat(5000) {
            val s = String(CharArray(rnd.nextInt(0, 24)) { alphabet.random(rnd) })
            NumericText.parse(s, setOf('\'', '/'))
        }
    }

    @Test fun fuzzStableDetectorNeverThrows() {
        val rnd = Random(5)
        val det = StableReadingDetector(StableParams(), 0.01)
        var st = StableState(); var t = 0L
        repeat(3000) {
            t += rnd.nextLong(0, 200_000_000)
            val v = if (rnd.nextInt(20) == 0) null else rnd.nextInt(0, 3) * 0.01 + 20
            st = det.onSample(st, StableSample(t, v), StableContext(plausible = rnd.nextInt(10) != 0)).state
            if (rnd.nextInt(5) == 0) st = det.tick(st, t + rnd.nextLong(0, 1_000_000_000)).state
            assertTrue(st.samples.size < 100)
        }
    }
}
