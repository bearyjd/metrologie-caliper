package io.github.bearyjd.metrologie.drivers.decoders

import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.drivers.api.DecodedEvent
import io.github.bearyjd.metrologie.drivers.api.DiagLevel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HidTest {
    /** Builds key frames for [text] starting at [startMs], one key every [gapMs]. Special: `<F24>`, `<E>` (Enter), `<T>` (Tab), `<S>` (Shift). */
    private fun keys(text: String, startMs: Long, gapMs: Long = 20, seq0: Long = 1): List<RawFrame> {
        val out = ArrayList<RawFrame>()
        var t = startMs; var seq = seq0
        var i = 0
        while (i < text.length) {
            val k: KeyInput
            if (text[i] == '<') {
                val end = text.indexOf('>', i)
                val tag = text.substring(i + 1, end)
                k = when (tag) {
                    "F24" -> KeyInput(KeyKind.F24, null, t * 1_000_000, 194, 194)
                    "E" -> KeyInput(KeyKind.ENTER, null, t * 1_000_000, 66)
                    "T" -> KeyInput(KeyKind.TAB, null, t * 1_000_000, 61)
                    else -> KeyInput(KeyKind.MODIFIER, null, t * 1_000_000, 59)
                }
                i = end + 1
            } else {
                k = KeyInput(KeyKind.CHAR, text[i], t * 1_000_000, 7)
                i++
            }
            out += k.toRawFrame("s", seq++, InstrumentId("i"), stampAt(t))
            t += gapMs
        }
        return out
    }

    private fun readings(e: List<DecodedEvent>) = e.filterIsInstance<DecodedEvent.Reading>()
    private val dec = HidWedgeDecoder()

    @Test fun f24SpaceValueEnter() {
        val e = run(dec, keys("<F24> 20.58<E>", 1000))
        val r = readings(e).single()
        assertEquals("20.58", r.mmText()); assertEquals(2, r.display!!.decimals)
        assertEquals(stampAt(1000), r.at, "timestamp is the arrival of the first key (F24)")
        assertEquals("20.58", r.rawText)
        assertTrue(r.assumptions.any { it.contains("unit assumed mm") })
        assertEquals(8, r.frames.size)
    }

    @Test fun keyInputFrameRoundTrip() {
        val f = keys("5", 10).single()
        val k = KeyInput.fromFrame(f)!!
        assertEquals(KeyKind.CHAR, k.kind); assertEquals('5', k.char); assertEquals(10_000_000, k.timeNanos); assertEquals(f.ref, k.source)
    }

    @Test fun valueWithoutPrefixAndTabTerminator() {
        val r = readings(run(dec, keys("125.4<T>", 0))).single()
        assertEquals("125.4", r.mmText())
    }

    @Test fun decimalCommaAndUnits() {
        assertEquals("12.34", readings(run(dec, keys("12,34<E>", 0))).single().mmText())
        val inch = readings(run(dec, keys("1.500 in<E>", 0))).single()
        assertEquals("38.1000", inch.mmText()); assertEquals("in", inch.display!!.unit)
        assertTrue(inch.assumptions.none { it.contains("unit assumed") })
        assertEquals("25.00", readings(run(dec, keys("25.00 mm<E>", 0))).single().mmText())
    }

    /** Strings observed on the GemRed caliper, 2026-12-11. */
    @Test fun observedMillimetreBurstsAreAccepted() {
        for (text in listOf("0.00", "25.00", "100.00", "-14.54")) {
            assertEquals(text, readings(run(dec, keys("$text<E>", 0))).single().mmText())
        }
    }

    @Test fun unitlessInchModeBurstIsRefusedNotRecordedAsMillimetres() {
        // 3.937 in on the caliper screen arrived as "3.9370" with no unit.
        for (text in listOf("3.9370", "-0.5725", "0.0000", "1,2345")) {
            val e = run(dec, keys("$text<E>", 0))
            assertTrue(readings(e).isEmpty(), "$text must not become a reading")
            val d = e.filterIsInstance<DecodedEvent.Diagnostic>().single()
            assertEquals(DiagLevel.WARN, d.level)
            assertTrue(text in d.message && "inch mode" in d.message, d.message)
        }
        // an explicit unit is still trusted, whatever the number of decimals
        assertEquals("25.400000", readings(run(dec, keys("1.00000 in<E>", 0))).single().mmText())
    }

    /** A pause (for example a stalled main thread) inside the typing must not turn one reading into smaller ones. */
    @Test fun aBurstCutByAPauseRecordsNeitherFragment() {
        for ((head, rest) in listOf("3.93" to "70", "3.9" to "370", "10" to "0.00", "25." to "00")) {
            val e = run(dec, keys(head, 0) + keys("$rest<E>", 1000))
            assertTrue(readings(e).isEmpty(), "$head|$rest gave ${readings(e).map { it.rawText }}")
            assertEquals(2, e.filterIsInstance<DecodedEvent.Diagnostic>().size, "$head|$rest")
        }
    }

    @Test fun aLostEnterOrTrailingKeysRecordNothingAndALaterPressWorks() {
        var st = dec.initialState()
        for (f in keys("3.93", 0)) st = dec.decode(st, f).state
        val ticked = dec.tick(st, stampAt(700)).events
        assertTrue(readings(ticked).isEmpty())
        assertEquals(1, ticked.filterIsInstance<DecodedEvent.Diagnostic>().size)
        // a normal press well after the cut-off one is accepted again
        val e = run(dec, keys("3.93", 0) + keys("25.00<E>", 5000))
        assertEquals(listOf("25.00"), readings(e).map { it.rawText })
    }

    @Test fun aReadingWithoutADecimalPointIsRefused() {
        assertTrue(readings(run(dec, keys("39370<E>", 0))).isEmpty())
    }

    @Test fun negativeAndAlternativeMinus() {
        assertEquals("-0.05", readings(run(dec, keys("-0.05<E>", 0))).single().mmText())
        // BLE keyboards that print an apostrophe for the minus sign (report [S5]); opt-in only.
        val alt = HidWedgeDecoder(WedgeConfig(altMinus = setOf('\'')))
        assertEquals("-3.20", readings(run(alt, keys("'3.20<E>", 0))).single().mmText())
        assertTrue(run(dec, keys("'3.20<E>", 0)).filterIsInstance<DecodedEvent.Diagnostic>().isNotEmpty())
    }

    @Test fun noiseKeysAreIgnored() {
        val r = readings(run(dec, keys("<S>1<S>2.5<S><E>", 0))).single()
        assertEquals("12.5", r.mmText())
    }

    @Test fun silenceTerminatesViaNextKey() {
        // No Enter: 400 ms of silence ends the burst; the next key starts a new one.
        val a = keys("20.58", 0, 20)
        val b = keys("7.5<E>", 600, 20, seq0 = 100)
        val r = readings(run(HidWedgeDecoder(WedgeConfig(requireTerminator = false)), a + b))
        assertEquals(listOf("20.58", "7.5"), r.map { it.mmText() })
        assertEquals(stampAt(0), r[0].at); assertEquals(stampAt(600), r[1].at)
    }

    @Test fun silenceBoundaryIs400ms() {
        // the assembly rule itself, with the terminator requirement off
        val lax = HidWedgeDecoder(WedgeConfig(requireTerminator = false, maxUnitlessMmDecimals = 2))
        fun bursts(gap: Long) = readings(run(lax, keys("1.0", 0) + keys("2.0<E>", gap, seq0 = 10)))
        assertEquals(1, run(lax, keys("1", 0) + keys("2.0<E>", 399, seq0 = 10)).size)
        assertEquals(listOf("1.0", "2.0"), bursts(460).map { it.rawText })
    }

    @Test fun tickFlushesWithoutFurtherKeys() {
        val dec = HidWedgeDecoder(WedgeConfig(requireTerminator = false))
        var s = dec.initialState()
        for (f in keys("33.3", 0)) s = dec.decode(s, f).state
        assertTrue(dec.tick(s, stampAt(100)).events.isEmpty())
        val t = dec.tick(s, stampAt(60 + 400))
        val r = readings(t.events).single()
        assertEquals("33.3", r.mmText()); assertEquals(stampAt(0), r.at)
        assertTrue(dec.tick(t.state, stampAt(5000)).events.isEmpty(), "no double flush")
    }

    @Test fun layoutGarbageIsADiagnosticWithRawText() {
        val e = run(dec, keys("&é\"<E>", 0))
        val d = e.filterIsInstance<DecodedEvent.Diagnostic>().single()
        assertTrue(d.message.contains("&"))
        assertTrue(readings(e).isEmpty())
    }

    @Test fun strayEnterTabAndPrefixOnlyProduceNothing() {
        assertTrue(run(dec, keys("<E><T><F24><E>", 0)).isEmpty())
    }

    @Test fun newPrefixSplitsBursts() {
        val r = readings(run(dec, keys("<F24> 1.0<F24> 2.0<E>", 0)))
        assertEquals(listOf("1.0", "2.0"), r.map { it.mmText() })
    }

    @Test fun overlongInputIsBoundedAndDoesNotThrow() {
        val e = run(dec, keys("9".repeat(200), 0, 1))
        assertTrue(e.isNotEmpty())
    }

    @Test fun keyUpAndForeignFramesAreHarmless() {
        val up = keys("1", 0).single().let { it.copy(kind = io.github.bearyjd.metrologie.core.model.FrameKind.KEY_UP) }
        val foreign = frame("elsewhere", "00")
        val e = run(dec, listOf(up, foreign))
        assertEquals(1, e.filterIsInstance<DecodedEvent.Diagnostic>().size)
        assertNotNull(e)
    }

    @Test fun replayIsDeterministic() {
        val fr = keys("<F24> 20.58<E>", 5) + keys("<F24> 7.25", 2000, seq0 = 50) + keys("<E>", 2100, seq0 = 90)
        assertEquals(run(HidWedgeDecoder(), fr), run(HidWedgeDecoder(), fr))
    }

    @Test fun wedgeParserIsIndependentOfFrames() {
        var st = WedgeState(); val out = ArrayList<Burst>()
        for ((i, c) in "4.5".withIndex()) { val s = WedgeParser.feed(st, KeyInput(KeyKind.CHAR, c, i * 10_000_000L)); st = s.state; out += s.bursts }
        val s = WedgeParser.feed(st, KeyInput(KeyKind.ENTER, null, 40_000_000)); out += s.bursts
        assertEquals("4.5", out.single().text); assertEquals(Terminator.ENTER, out.single().terminator)
    }
}
