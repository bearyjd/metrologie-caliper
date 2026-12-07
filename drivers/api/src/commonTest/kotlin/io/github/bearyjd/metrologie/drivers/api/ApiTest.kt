package io.github.bearyjd.metrologie.drivers.api

import io.github.bearyjd.metrologie.core.model.Decimal
import io.github.bearyjd.metrologie.core.model.DriverRef
import io.github.bearyjd.metrologie.core.model.FrameKind
import io.github.bearyjd.metrologie.core.model.InstrumentCapability
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.InstrumentType
import io.github.bearyjd.metrologie.core.model.Magnitude
import io.github.bearyjd.metrologie.core.model.RawFrame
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
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Toy int32-LE-in-micrometres decoder, enough to drive the generic pipeline. */
private class ToyDecoder : ProtocolDecoder<Int> {
    override val protocolId = "toy/1"
    override val version = "1"
    override fun initialState() = 0
    override fun decode(state: Int, frame: RawFrame): Decoded<Int> {
        val b = frame.bytes
        if (b.size != 4) return Decoded(state + 1, listOf(DecodedEvent.Diagnostic(DiagLevel.WARN, "len ${b.size}", frame.ref)))
        val v = (b[0].toInt() and 0xFF) or ((b[1].toInt() and 0xFF) shl 8) or ((b[2].toInt() and 0xFF) shl 16) or (b[3].toInt() shl 24)
        val r = DecodedEvent.Reading(
            ReadingKind.LIVE, io.github.bearyjd.metrologie.core.model.Quantity(Magnitude.Exact(Decimal(v.toLong(), 3)), io.github.bearyjd.metrologie.core.model.Dimension.LENGTH),
            true, null, null, null, null, frame.stamp, listOf(frame.ref),
        )
        return Decoded(state + 1, listOf(r))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ApiTest {
    private fun frames(n: Int, clock: ManualStampClock = ManualStampClock()): List<RawFrame> {
        val seq = FrameSequencer("s1", InstrumentId("i1"), clock)
        return (0 until n).map { i ->
            clock.advanceMs(100)
            seq.next("c", FrameKind.NOTIFY, byteArrayOf((i * 10).toByte(), 0, 0, 0))
        }
    }

    @Test fun hexRoundTripAndGarbage() {
        assertEquals("a0063a01", Hex.encode(byteArrayOf(0xA0.toByte(), 6, 0x3A, 1)))
        assertEquals(4, Hex.decode("A0 06 3a 01")!!.size)
        assertNull(Hex.decode("abc"))
        assertNull(Hex.decode("zz"))
    }

    @Test fun uuidNormalisation() {
        assertEquals("00005020-0000-1000-8000-00805f9b34fb", Uuids.normalize("0x5020"))
        assertEquals("00005020-0000-1000-8000-00805f9b34fb", Uuids.sig(0x5020))
        assertEquals("c1b25010-caaf-6d0e-4c33-7dae30052840", Uuids.sylvacSms(0x5010))
    }

    @Test fun backoffDelayIsConstantTimeAndCappedForHugeAttempts() {
        val p = BackoffPolicy(initialMs = 500, factor = 2.0, maxMs = 3000)
        assertEquals(3000L, p.delayMs(Int.MAX_VALUE))
        assertEquals(3000L, p.delayMs(1_000_000_000))
        assertEquals(500L, p.delayMs(Int.MIN_VALUE))
        assertEquals(700L, BackoffPolicy(700, 1.0, 5000).delayMs(Int.MAX_VALUE))   // factor 1: no growth
        assertEquals(3000L, BackoffPolicy(500, 1e300, 3000).delayMs(Int.MAX_VALUE))  // Infinity clamps
    }

    @Test fun backoffGrowsAndCaps() {
        val p = BackoffPolicy(initialMs = 500, factor = 2.0, maxMs = 3000, maxAttempts = 5)
        assertEquals(listOf(500L, 1000L, 2000L, 3000L, 3000L), (1..5).map { p.delayMs(it) })
        assertTrue(p.exhausted(6)); assertTrue(!p.exhausted(5))
    }

    @Test fun reconnectLoopRetriesThenGivesUp() = runTest {
        val states = ArrayList<LinkState>()
        var calls = 0
        ReconnectLoop(BackoffPolicy(100, 2.0, 1000, maxAttempts = 3)).run({ states += it }) { ready ->
            calls++
            if (calls == 2) { ready(); throw IllegalStateException("dropped") }
            throw IllegalStateException("fail")
        }
        // call1 fail (attempt1), call2 ready resets attempt then drops (attempt1), calls 3,4 fail (2,3), call5 fail -> attempt 4 exhausted
        assertEquals(5, calls)
        assertTrue(states.last() is LinkState.Lost)
        assertTrue(states.contains(LinkState.Ready))
        assertEquals(LinkState.Reconnecting(1, 100), states.first { it is LinkState.Reconnecting })
        assertTrue(currentTime >= 100 + 100 + 200 + 400)
    }

    @Test fun fakeInstrumentIsDeterministicAndQuantised() = runTest {
        fun run(): List<String> {
            val f = FakeInstrument(clock = ManualStampClock(), config = FakeConfig(noiseStdMm = 0.02, seed = 42))
            f.connect(); f.setTrueValueMm(20.58)
            return (1..20).map { f.sample()!!.reading.value!!.let { q -> (q.magnitude as Magnitude.Exact).d.toString() } }
        }
        val a = run(); val b = run()
        assertEquals(a, b)
        assertTrue(a.all { it.substringAfter('.').length == 2 })
        assertTrue(a.toSet().size > 1, "noise should move the quantised value")
    }

    @Test fun fakeFramesLookLikeSylvacAndButtonIsAscii() {
        val f = FakeInstrument(config = FakeConfig(initialMm = 20.58)); f.connect()
        f.sample(); f.pressButton()
        val fr = f.rawFrames
        assertEquals("00005020-0000-1000-8000-00805f9b34fb", fr[0].channel)
        assertEquals("a0063a01", fr[0].bytesHex) // 20_580_000 nm, the SDS spec example
        assertEquals(Uuids.sylvacSms(0x5010), fr[1].channel)
        assertEquals("+020.58\r", fr[1].bytes.decodeToString())
    }

    @Test fun fakeDisconnectStopsFramesAndReports() {
        val f = FakeInstrument(); f.connect()
        assertNotNull(f.sample())
        f.disconnect("test")
        assertNull(f.sample()); assertNull(f.pressButton())
        assertTrue(f.status.value.link is LinkState.Lost)
        f.connect(); assertNotNull(f.sample())
    }

    @Test fun fakeStreamingUsesVirtualTime() = runTest {
        val f = FakeInstrument(config = FakeConfig(periodMs = 100)); f.connect()
        val got = ArrayList<ReadingEvent>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { f.capability<LiveStream>()!!.live.collect { got += it } }
        val s = f.startStreaming(this)
        advanceTimeBy(1_050)
        s.cancel(); job.cancel()
        assertEquals(11, got.size)
    }

    @Test fun fakeCapabilitiesAndZero() = runTest {
        val f = FakeInstrument(config = FakeConfig(initialMm = 10.0)); f.connect()
        assertNotNull(f.capability<Zeroable>()); assertNotNull(f.capability<RemoteTrigger>()); assertNotNull(f.capability<ButtonCapture>())
        assertNull(f.capability<UnitControl>())
        f.capability<Zeroable>()!!.zero()
        assertEquals("0.00", (f.sample()!!.reading.value!!.magnitude as Magnitude.Exact).d.toString())
    }

    @Test fun replayIsDeterministicAndPreservesStamps() = runTest {
        val fr = frames(5)
        val a = ReplayTransport(fr).inbound.toList()
        val b = ReplayTransport(fr).inbound.toList()
        assertEquals(fr, a); assertEquals(a, b)
    }

    @Test fun replayRecordedPaceUsesGaps() = runTest {
        val fr = frames(4)
        val t = ReplayTransport(fr, ReplayPace.RECORDED)
        t.inbound.toList()
        assertEquals(300, currentTime)
    }

    @Test fun jsonlRoundTripAndLenientErrors() {
        val fr = frames(3)
        val text = RawFrameJsonl.encodeAll(fr)
        assertEquals(fr, RawFrameJsonl.decodeAll(text).frames)
        val bad = RawFrameJsonl.decodeAll(text + "{not json\n\n[1,2]\n")
        assertEquals(fr, bad.frames); assertEquals(2, bad.errors.size)
        assertTrue(RawFrameJsonl.decodeAll("").frames.isEmpty())
    }

    @Test fun decodingInstrumentRecordsBeforeDecodeAndReplaysIdentically() = runTest {
        val fr = frames(4) + RawFrame(InstrumentId("i1"), "s1", 99, "c", FrameKind.NOTIFY, "zz", ManualStampClock().now())
        suspend fun runOnce(): Pair<List<DecodedEvent>, List<RawFrame>> {
            val rec = InMemoryRawFrameRecorder()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
            val inst = DecodingInstrument(
                InstrumentId("i1"), InstrumentType.CALIPER, DriverRef("toy", "toy/1", "1"), ReplayTransport(fr), ToyDecoder(),
                ManualStampClock(), scope, setOf(InstrumentCapability.LENGTH_SOURCE), rec,
            )
            val out = ArrayList<DecodedEvent>()
            val job = scope.launch { inst.events.collect { if (it is AcquisitionEvent.Decoded) out += it.event } }
            inst.start()
            job.cancel(); inst.close()
            return out to rec.frames
        }
        val (e1, r1) = runOnce(); val (e2, r2) = runOnce()
        assertEquals(e1, e2); assertEquals(fr, r1); assertEquals(r1, r2)
        assertEquals(4, e1.count { it is DecodedEvent.Reading })
        assertEquals(1, e1.count { it is DecodedEvent.Diagnostic })
    }

    @Test fun inspectorViewsAndDiff() {
        val v = Inspector.views(byteArrayOf(0xA0.toByte(), 0x06, 0x3A, 0x01))
        assertEquals(20_580_000, v.i32le)
        assertEquals(0x06A0, v.i16le)
        assertEquals("ab\\r.", Inspector.ascii(byteArrayOf(0x61, 0x62, 13, 0)))
        val fr = frames(3)
        val a = Inspector.annotate(fr)
        assertEquals(emptyList(), a[0].changedBytes); assertEquals(listOf(0), a[1].changedBytes)
        assertEquals(null, Inspector.views(ByteArray(0)).i32le)
    }

    @Test fun deviceTableMergesAdverts() {
        val t = DeviceTable(publishIntervalNanos = 0)
        t.update(Advert("AA", "SY123", serviceUuids = setOf("5000")), 1)
        t.update(Advert("AA", null, serviceDataHex = mapOf("5000" to "e8230300")), 5)
        val e = t.entries.value.single()
        assertEquals("SY123", e.advert.name); assertEquals(2, e.count); assertEquals(1, e.firstSeenNanos)
        assertTrue(AdvertMatcher.NamePrefix("SY").matches(e.advert))
        assertTrue(AdvertMatcher.ServiceData("0x5000").matches(e.advert))
        t.prune(1000, 10); assertTrue(t.entries.value.isEmpty())
    }

    @Test fun deviceTableThrottlesPublishingAndPrunesStaleEntriesExceptKept() {
        val t = DeviceTable(publishIntervalNanos = 1_000)
        t.update(Advert("A", "x"), 0); t.update(Advert("B", "y"), 1); t.update(Advert("C", "z"), 2)   // new addresses publish at once
        assertEquals(3, t.entries.value.size)
        val before = t.entries.value
        repeat(500) { t.update(Advert("A", null, rssi = -it), 10L + it) }                               // inside the interval: no new list
        assertTrue(t.entries.value === before)
        assertEquals(1, before.first { it.advert.address == "A" }.count)
        t.flush()
        assertEquals(501, t.entries.value.first { it.advert.address == "A" }.count)
        t.update(Advert("A", null), 5_000)                                                              // interval elapsed: published
        assertEquals(502, t.entries.value.first { it.advert.address == "A" }.count)
        t.prune(100_000, 10_000, keep = setOf("B"))
        assertEquals(listOf("B"), t.entries.value.map { it.advert.address })
        assertEquals(1, t.size)
    }

    @Test fun terminalFailureStopsTheReconnectLoopImmediately() = runTest {
        val states = ArrayList<LinkState>()
        var calls = 0
        ReconnectLoop(BackoffPolicy(100, 2.0, 1000)).run({ states += it }) { _ ->
            calls++
            throw TerminalTransportException("not a supported device")
        }
        assertEquals(1, calls)
        assertEquals(LinkState.Lost("not a supported device"), states.last())
        assertTrue(states.none { it is LinkState.Reconnecting })
    }

    @Test fun subscriptionCheckToleratesMissingOptionalButFlagsMissingRequired() {
        val a = "00005010-0000-1000-8000-00805f9b34fb"; val b = "00005020-0000-1000-8000-00805f9b34fb"; val x = "00005030-0000-1000-8000-00805f9b34fb"
        fun gatt(vararg chars: String) = GattSnapshot(listOf(GattService("00005000-0000-1000-8000-00805f9b34fb", chars.map { GattCharacteristic(it, setOf(GattProperty.NOTIFY), emptyList()) })))
        val plan = SetupPlan(subscribe = listOf(ChannelRef("", a), ChannelRef("", b)), optionalSubscribe = setOf(b))
        val ok = checkSubscriptions(plan, gatt(a), extra = listOf(ChannelRef("", x)))
        assertEquals(listOf(a), ok.present.map { it.characteristic })
        assertEquals(listOf(b, x), ok.skippedOptional.map { it.characteristic })
        assertTrue(ok.missingRequired.isEmpty())
        val bad = checkSubscriptions(plan, gatt(b))
        assertEquals(listOf(a), bad.missingRequired.map { it.characteristic })
    }

    @Test fun reconnectLoopHonoursMaxAttempts() = runTest {
        val states = ArrayList<LinkState>()
        ReconnectLoop(BackoffPolicy(10, 2.0, 100, maxAttempts = 20)).run({ states += it }) { _ -> throw IllegalStateException("no") }
        assertEquals(20, states.count { it is LinkState.Reconnecting })
        assertTrue(states.last() is LinkState.Lost)
    }

    @Test fun establishedLinkNeverGivesUp() = runTest {
        val states = ArrayList<LinkState>()
        var calls = 0
        val loop = ReconnectLoop(BackoffPolicy(100, 2.0, 1000, maxAttempts = 3), retryForeverOnceEstablished = true)
        val job = launch {
            loop.run({ states += it }) { ready ->
                calls++
                if (calls == 1) { ready(); throw IllegalStateException("dropped") }
                throw IllegalStateException("asleep")
            }
        }
        advanceTimeBy(60_000); runCurrent()
        assertTrue(calls > 50, "calls=$calls")
        assertTrue(states.none { it is LinkState.Lost })
        assertEquals(1000L, states.filterIsInstance<LinkState.Reconnecting>().last().delayMs)   // delay capped at maxMs
        job.cancel()   // remains cancellable
        job.join()
        assertTrue(job.isCancelled)
    }

    @Test fun neverConnectedGivesUpAtCapEvenWithRetryForever() = runTest {
        val states = ArrayList<LinkState>()
        var calls = 0
        ReconnectLoop(BackoffPolicy(100, 2.0, 1000, maxAttempts = 3), retryForeverOnceEstablished = true).run({ states += it }) { _ ->
            calls++; throw IllegalStateException("nope")
        }
        assertEquals(4, calls)
        assertTrue(states.last() is LinkState.Lost)
    }

    @Test fun establishedFlagFromEarlierSessionCountsAsEstablished() = runTest {
        var calls = 0
        val job = launch {
            ReconnectLoop(BackoffPolicy(100, 2.0, 1000, maxAttempts = 2), retryForeverOnceEstablished = true)
                .run({ }, established = true) { _ -> calls++; throw IllegalStateException("x") }
        }
        advanceTimeBy(30_000); runCurrent()
        assertTrue(calls > 10); job.cancel()
    }

    @Test fun terminalStopsEstablishedLink() = runTest {
        val states = ArrayList<LinkState>()
        var calls = 0
        ReconnectLoop(BackoffPolicy(100, 2.0, 1000), retryForeverOnceEstablished = true).run({ states += it }) { ready ->
            calls++
            if (calls == 1) { ready(); throw IllegalStateException("dropped") }
            throw TerminalTransportException("not a supported device")
        }
        assertEquals(2, calls)
        assertEquals(LinkState.Lost("not a supported device"), states.last())
    }
}
