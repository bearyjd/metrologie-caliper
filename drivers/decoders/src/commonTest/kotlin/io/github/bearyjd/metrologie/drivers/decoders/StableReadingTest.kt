package io.github.bearyjd.metrologie.drivers.decoders

import io.github.bearyjd.metrologie.drivers.api.MeasureMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StableReadingTest {
    private val det = StableReadingDetector(StableParams(), resolutionStep = 0.01)
    private fun s(ms: Long, mm: Double?, mode: MeasureMode? = null) = StableSample(ms * 1_000_000, mm, null, mode)

    /** Feeds samples (ms, value) and collects outputs. */
    private fun feed(vararg pts: Pair<Long, Double?>, ctx: StableContext = StableContext(), start: StableState = StableState()): Pair<StableState, List<StableOutput>> {
        var st = start; val out = ArrayList<StableOutput>()
        for ((t, v) in pts) { val r = det.onSample(st, s(t, v), ctx); st = r.state; r.output?.let { out += it } }
        return st to out
    }

    private fun steady(v: Double, from: Long, to: Long, step: Long = 50): Array<Pair<Long, Double?>> =
        (from..to step step).map { it to (v as Double?) }.toTypedArray()

    @Test fun capturesOnceAfterWindowAndNotTwiceWhileResting() {
        val (_, out) = feed(*steady(20.0, 0, 1000))
        val c = assertIs<StableOutput.Captured>(out.single())
        assertEquals(20.0, c.mm); assertEquals("stable/1", c.parameters.ruleVersion)
        assertTrue(c.timeNanos >= 300_000_000, "needs the window to be covered, got ${c.timeNanos}")
    }

    @Test fun movingValueNeverCaptures() {
        val (_, out) = feed(*(0..40).map { it * 50L to 10.0 + it * 0.5 }.toTypedArray())
        assertTrue(out.isEmpty())
    }

    @Test fun oneCountJitterIsStableTwoCountsIsNot() {
        val j1 = (0..20).map { it * 50L to 20.0 + (if (it % 2 == 0) 0.0 else 0.01) }.toTypedArray()
        assertEquals(1, feed(*j1).second.size)
        val j2 = (0..20).map { it * 50L to 20.0 + (if (it % 5 == 4) 0.02 else 0.0) }.toTypedArray()
        assertTrue(feed(*j2).second.isEmpty())
        val det3 = StableReadingDetector(StableParams(kCounts = 2), 0.01)
        var st = StableState(); var n = 0
        for ((t, v) in j2) { val r = det3.onSample(st, s(t, v)); st = r.state; if (r.output != null) n++ }
        assertEquals(1, n, "k=2 tolerates a 2-count swing")
    }

    @Test fun s2NeedsEnoughSamplesInWindow() {
        // Sparse stream (150 ms apart): only 2 samples fall in a 300 ms window.
        assertTrue(feed(*steady(20.0, 0, 1600, 200)).second.isEmpty())
        val relaxed = StableReadingDetector(StableParams(nMin = 2), 0.01)
        var st = StableState(); var got = 0
        for ((t, v) in steady(20.0, 0, 1600, 200)) { val r = relaxed.onSample(st, s(t, v)); st = r.state; if (r.output != null) got++ }
        assertEquals(1, got)
    }

    @Test fun s3InvalidSampleInWindowBlocks() {
        val pts: Array<Pair<Long, Double?>> = steady(20.0, 0, 250) + arrayOf<Pair<Long, Double?>>(300L to null) + steady(20.0, 350, 550)
        val (st, out) = feed(*pts)
        assertTrue(out.isEmpty(), "invalid at 300 ms is inside every window until 600 ms")
        val r = det.onSample(st, s(700, 20.0)); assertIs<StableOutput.Captured>(r.output)
    }

    @Test fun s4ZeroBandSuppressedUnlessZeroCheck() {
        assertTrue(feed(*steady(0.02, 0, 800)).second.isEmpty())
        assertEquals(1, feed(*steady(0.02, 0, 800), ctx = StableContext(zeroCheckActive = true)).second.size)
        assertEquals(1, feed(*steady(0.02, 0, 800), ctx = StableContext(dimension = io.github.bearyjd.metrologie.core.model.Dimension.ANGLE)).second.size)
    }

    @Test fun s5RearmsAfterMovingMoreThanR() {
        val (st1, out1) = feed(*steady(20.0, 0, 800))
        assertEquals(1, out1.size)
        val (st2, out2) = feed(*steady(20.4, 850, 1500), start = st1)
        assertTrue(out2.isEmpty(), "within R of last capture: still disarmed")
        val (_, out3) = feed(*steady(35.0, 1550, 2300), start = st2)
        assertEquals(1, out3.size)
        assertEquals(35.0, (out3.single() as StableOutput.Captured).mm)
    }

    @Test fun itemChangeRearms() {
        val (st1, _) = feed(*steady(20.0, 0, 800))
        val re = det.onItemChanged(st1)
        val r = det.onSample(re, s(850, 20.0)); assertIs<StableOutput.Captured>(r.output)
    }

    @Test fun s6ModeIsTypedNotBlocked() {
        val pts = steady(20.0, 0, 800).map { it }.toTypedArray()
        var st = StableState(); var cap: StableOutput.Captured? = null
        for ((t, v) in pts) { val r = det.onSample(st, s(t, v, MeasureMode.MAX)); st = r.state; (r.output as? StableOutput.Captured)?.let { cap = it } }
        assertEquals(MeasureMode.MAX, cap!!.mode); assertTrue(cap!!.modeNote!!.contains("MAX"))
        assertNull(feed(*steady(20.0, 0, 800)).second.filterIsInstance<StableOutput.Captured>().single().modeNote)
    }

    @Test fun s7TrackingFalseBlocksNullDoesNot() {
        assertTrue(feed(*steady(20.0, 0, 800), ctx = StableContext(trackingOk = false)).second.isEmpty())
        assertEquals(1, feed(*steady(20.0, 0, 800), ctx = StableContext(trackingOk = true)).second.size)
    }

    @Test fun s8ImplausibleIsDiscardedOnceAndNeverCaptured() {
        val (_, out) = feed(*steady(20.0, 0, 1500), ctx = StableContext(plausible = false))
        assertIs<StableOutput.Discarded>(out.single())
    }

    @Test fun tickCapturesHeldValueWhenInstrumentSendsOnlyOnChange() {
        // "send on change" (SVR1): one sample at t=0, then silence; the held value becomes stable by time alone.
        var st = det.onSample(StableState(), s(0, 20.0)).state
        st = det.onSample(st, s(20, 20.0)).state
        st = det.onSample(st, s(40, 20.0)).state
        assertNull(det.tick(st, 100_000_000).output)
        val r = det.tick(st, 400_000_000)
        // Held predecessor exists only if a sample precedes the window: 40 ms < 100 ms start, so it counts; but nMin needs 3 in window.
        assertNull(r.output)
        val relaxed = StableReadingDetector(StableParams(sendOnChange = true), 0.01)
        assertIs<StableOutput.Captured>(relaxed.tick(st, 400_000_000).output)
    }

    @Test fun deterministic() {
        val pts = (0..60).map { it * 37L to 20.0 + (it % 3) * 0.01 }.toTypedArray()
        assertEquals(feed(*pts), feed(*pts))
    }

    @Test fun invalidResolutionRejected() {
        var threw = false
        try { StableReadingDetector(StableParams(), 0.0) } catch (e: IllegalArgumentException) { threw = true }
        assertTrue(threw)
    }
}
