package io.github.bearyjd.metrologie.drivers.decoders

import io.github.bearyjd.metrologie.core.model.Decimal
import io.github.bearyjd.metrologie.drivers.api.DecodedEvent
import io.github.bearyjd.metrologie.drivers.api.ReadingKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DigimaticManualTest {
    private fun nib(vararg n: Int) = n.joinToString("") { it.toString(16).padStart(2, '0') }
    private val d = DigimaticDecoder()

    // F F F F | sign | 6 BCD digits | decimals | unit
    @Test fun goldenPositiveMm() {
        val r = run(d, listOf(frame(Digimatic.CHANNEL, nib(15, 15, 15, 15, 0, 0, 0, 1, 2, 3, 4, 2, 0)))).filterIsInstance<DecodedEvent.Reading>().single()
        assertEquals("12.34", r.mmText()); assertEquals(ReadingKind.TRIGGERED, r.kind)
        assertEquals("mm", r.display!!.unit); assertEquals(2, r.display!!.decimals)
        assertTrue(r.assumptions.any { it.contains("UNVERIFIED") })
    }

    @Test fun goldenNegativeAndInch() {
        val neg = run(d, listOf(frame(Digimatic.CHANNEL, nib(15, 15, 15, 15, 8, 0, 0, 0, 0, 5, 0, 2, 0)))).filterIsInstance<DecodedEvent.Reading>().single()
        assertEquals("-0.50", neg.mmText())
        val inch = run(d, listOf(frame(Digimatic.CHANNEL, nib(15, 15, 15, 15, 0, 0, 0, 1, 0, 0, 0, 3, 1)))).filterIsInstance<DecodedEvent.Reading>().single()
        assertEquals("25.4000", inch.mmText()) // 1.000 in
        assertEquals("in", inch.display!!.unit)
    }

    @Test fun malformedFramesAreDiagnostics() {
        val bad = listOf(
            nib(15, 15, 15, 14, 0, 0, 0, 1, 2, 3, 4, 2, 0), // header
            nib(15, 15, 15, 15, 4, 0, 0, 1, 2, 3, 4, 2, 0), // sign
            nib(15, 15, 15, 15, 0, 0, 0, 1, 10, 3, 4, 2, 0), // BCD
            nib(15, 15, 15, 15, 0, 0, 0, 1, 2, 3, 4, 9, 0), // decimals
            nib(15, 15, 15, 15, 0, 0, 0, 1, 2, 3, 4, 2), // short
            nib(15, 15, 15, 15, 0, 0, 0, 1, 2, 3, 4, 2, 16), // nibble > 15
            "",
        )
        val e = run(d, bad.mapIndexed { i, h -> frame(Digimatic.CHANNEL, h, i.toLong(), i + 1L) })
        assertEquals(bad.size, e.filterIsInstance<DecodedEvent.Diagnostic>().size)
        assertTrue(e.none { it is DecodedEvent.Reading })
    }

    @Test fun parseIsPureOnNibbles() {
        val ok = Digimatic.parse(intArrayOf(15, 15, 15, 15, 0, 9, 9, 9, 9, 9, 9, 6, 0))
        assertEquals(Decimal(999999, 6), (ok as DigimaticParse.Ok).value)
    }

    @Test fun numericTextCases() {
        fun ok(s: String) = (NumericText.parse(s) as NumberParse.Ok).number
        assertEquals("1234.5", ok("1,234.5").value.toString())
        assertEquals("1234.56", ok("1.234,56").value.toString())
        assertEquals("1.234", ok("1,234").value.toString())
        assertEquals("0.5", ok(".5").value.toString())
        assertEquals("-3", ok("−3").value.toString())
        assertEquals(TextUnit.INCH, ok("1\"").unit)
        assertEquals(TextUnit.DEG, ok("45.0 °").unit)
        assertEquals("12", ok("12.").value.toString())
        listOf("", "   ", "abc", "1.2.3", "1,2,3", ".", "12 furlongs", "99999999999999999999", "1.0000000000000000001").forEach {
            assertIs<NumberParse.Fail>(NumericText.parse(it), "'$it'")
        }
    }

    @Test fun manualEntry() {
        val r = ManualEntryDecoder.parse("20,5 mm", stampAt(0)) as DecodedEvent.Reading
        assertEquals("20.5", r.mmText()); assertEquals(ReadingKind.TYPED, r.kind)
        val inch = ManualEntryDecoder.parse("2", stampAt(0), TextUnit.INCH) as DecodedEvent.Reading
        assertEquals("50.8", inch.mmText()); assertTrue(inch.assumptions.single().contains("assumed in"))
        assertIs<DecodedEvent.Diagnostic>(ManualEntryDecoder.parse("abc", stampAt(0)))
    }
}
