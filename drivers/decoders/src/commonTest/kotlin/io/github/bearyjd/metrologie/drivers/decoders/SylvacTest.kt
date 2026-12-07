package io.github.bearyjd.metrologie.drivers.decoders

import io.github.bearyjd.metrologie.core.model.Decimal
import io.github.bearyjd.metrologie.core.model.Dimension
import io.github.bearyjd.metrologie.core.model.FrameKind
import io.github.bearyjd.metrologie.drivers.api.DecodedEvent
import io.github.bearyjd.metrologie.drivers.api.Hex
import io.github.bearyjd.metrologie.drivers.api.MeasureMode
import io.github.bearyjd.metrologie.drivers.api.ReadingKind
import io.github.bearyjd.metrologie.drivers.api.descriptorChannel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SylvacTest {
    private val m = Sylvac.SDS_MEASUREMENT
    private val d = SylvacSdsDecoder()

    // Presentation format 0x2904: format 0x10, exponent -9 (0xF7), unit 0x2701 (LE 01 27), namespace, description.
    private val pf = frame(descriptorChannel(m), "10f70127000000", 0, 1, FrameKind.DESCRIPTOR_READ)

    private fun readings(e: List<DecodedEvent>) = e.filterIsInstance<DecodedEvent.Reading>()

    @Test fun specExampleA0063A01Is20_58mm() {
        val r = readings(run(d, listOf(pf, frame(m, "a0063a01", 10, 2))))
        assertEquals(1, r.size)
        assertEquals("20.580000", r[0].mmText())
        assertTrue(r[0].exact().valueEquals(Decimal.parse("20.58")))
        assertEquals(ReadingKind.LIVE, r[0].kind)
        assertTrue(r[0].valid)
        assertTrue(r[0].assumptions.isEmpty())
        assertEquals(stampAt(10), r[0].at)
    }

    @Test fun withoutDescriptorTheExponentIsAssumedAndSaidSo() {
        val r = readings(run(d, listOf(frame(m, "a0063a01", 0))))
        assertEquals("20.580000", r[0].mmText())
        assertEquals(2, r[0].assumptions.size)
    }

    @Test fun negativeAndZero() {
        val r = readings(run(d, listOf(pf, frame(m, "2efbffff", 1, 2), frame(m, "00000000", 2, 3))))
        assertEquals("-0.001234", r[0].mmText())
        assertEquals("0.000000", r[1].mmText())
    }

    @Test fun invalidSentinelsGiveInvalidReadings() {
        val r = readings(run(d, listOf(pf, frame(m, "ffffff7f", 1, 2), frame(m, "00000080", 2, 3))))
        assertEquals(2, r.size)
        assertTrue(r.none { it.valid }); assertTrue(r.all { it.value == null })
    }

    @Test fun parameters0x1302IsMmMicronMax() {
        val e = run(d, listOf(frame(Sylvac.SDS_PARAMETERS, "0213", 0)))
        val s = e.filterIsInstance<DecodedEvent.Status>().single()
        assertEquals("mm", s.displayUnit); assertEquals(MeasureMode.MAX, s.mode)
        assertEquals("0.001", (s.resolution!!.magnitude as io.github.bearyjd.metrologie.core.model.Magnitude.Exact).d.toString())
    }

    @Test fun parametersTable() {
        fun p(bm: Int) = SylvacSdsDecoder.parseParameters(bm)
        assertEquals("0.1", (p(0x1100).resolution!!.magnitude as io.github.bearyjd.metrologie.core.model.Magnitude.Exact).d.toString())
        assertEquals("0.01", (p(0x1200).resolution!!.magnitude as io.github.bearyjd.metrologie.core.model.Magnitude.Exact).d.toString())
        assertEquals("0.00001", (p(0x1500).resolution!!.magnitude as io.github.bearyjd.metrologie.core.model.Magnitude.Exact).d.toString())
        assertEquals("0.127", (p(0x2100).resolution!!.magnitude as io.github.bearyjd.metrologie.core.model.Magnitude.Exact).d.toString())
        assertEquals("0.0127", (p(0x2200).resolution!!.magnitude as io.github.bearyjd.metrologie.core.model.Magnitude.Exact).d.toString())
        assertNull(p(0x2500).resolution)
        assertEquals(MeasureMode.MIN, p(0x1201).mode); assertEquals(MeasureMode.DELTA, p(0x1203).mode); assertEquals(MeasureMode.UNDEFINED, p(0x1200).mode)
        assertEquals("deg", p(0x5200).displayUnit); assertNull(p(0x0000).displayUnit); assertNull(p(0xF000).displayUnit)
    }

    @Test fun readingCarriesLatestParameters() {
        val r = readings(run(d, listOf(pf, frame(Sylvac.SDS_PARAMETERS, "0212", 0, 2), frame(m, "a0063a01", 1, 3))))
        assertEquals(MeasureMode.MAX, r.single().mode)
        assertEquals("mm", r.single().display!!.unit); assertEquals(2, r.single().display!!.decimals)
    }

    @Test fun degreesAndRadians() {
        val deg = frame(descriptorChannel(m), "10f76327000000", 0, 1, FrameKind.DESCRIPTOR_READ) // 0x2763, exponent -9
        val r = readings(run(d, listOf(deg, frame(m, "00e1f505", 1, 2)))) // 100_000_000 x 1e-9 = 0.1 deg
        assertEquals(Dimension.ANGLE, r.single().value!!.dimension); assertEquals("0.100000000", r.single().mmText())
        val rad = frame(descriptorChannel(m), "10f72027000000", 0, 1, FrameKind.DESCRIPTOR_READ) // unit 0x2720 radian
        val rr = readings(run(d, listOf(rad, frame(m, "00e1f505", 1, 2))))
        assertEquals(Dimension.ANGLE, rr.single().value!!.dimension)
    }

    @Test fun badPayloadsGiveDiagnosticsNotExceptions() {
        val e = run(d, listOf(frame(m, "a0063a", 0), frame(m, "", 1, 2), frame(Sylvac.SDS_PARAMETERS, "01", 2, 3), frame(descriptorChannel(m), "10", 3, 4, FrameKind.DESCRIPTOR_READ)))
        assertEquals(4, e.filterIsInstance<DecodedEvent.Diagnostic>().size)
    }

    @Test fun advertServiceDataExample() {
        assertEquals("20.5800", Sylvac.advertValue(Hex.decode("e8230300")!!)!!.toString())
        assertNull(Sylvac.advertValue(Hex.decode("ffffff7f")!!)); assertNull(Sylvac.advertValue(ByteArray(3)))
        assertEquals(Sylvac.BtProfile.SIMPLE, Sylvac.profileFromFlags(0x06))
        assertEquals(Sylvac.BtProfile.PAIR_BONDED, Sylvac.profileFromFlags(0x04))
        assertEquals(Sylvac.BtProfile.UNKNOWN, Sylvac.profileFromFlags(null))
    }

    @Test fun smsDataSendIsReassembledAcrossChunks() {
        val e = run(d, listOf(frame(Sylvac.SMS_DATA, Hex.encode("+001.2".encodeToByteArray()), 0, 1, FrameKind.INDICATE), frame(Sylvac.SMS_DATA, Hex.encode("34\r".encodeToByteArray()), 5, 2, FrameKind.INDICATE)))
        val r = readings(e).single()
        assertEquals("1.234", r.mmText()); assertEquals(ReadingKind.BUTTON, r.kind); assertEquals(2, r.frames.size)
        assertEquals(3, r.display!!.decimals); assertEquals("+001.234", r.rawText)
        assertTrue(r.assumptions.any { it.contains("assumed mm") })
    }

    @Test fun dataSendWithUnknownUnitInReceivedParametersIsADiagnosticNotAnMmAssumption() {
        val e = run(d, listOf(
            frame(Sylvac.SDS_PARAMETERS, "0000", 0, 1), // unit code 0: unknown
            frame(Sylvac.SMS_DATA, Hex.encode("+001.234\r".encodeToByteArray()), 5, 2, FrameKind.INDICATE),
        ))
        assertTrue(readings(e).isEmpty())
        assertTrue(e.filterIsInstance<DecodedEvent.Diagnostic>().any { it.message.contains("unit code unknown") })
        assertTrue(e.none { it is DecodedEvent.Reading && it.assumptions.any { a -> a.contains("assumed mm") } })
    }

    @Test fun smsDataSendHonoursInchParametersAndTwoLinesInOneChunk() {
        val e = run(d, listOf(
            frame(Sylvac.SDS_PARAMETERS, "0222", 0, 1), // inch, 0.0005 in
            frame(Sylvac.SMS_DATA, Hex.encode("+000.500\r-000.250\r".encodeToByteArray()), 5, 2, FrameKind.INDICATE),
        ))
        val r = readings(e)
        assertEquals(listOf("12.7000", "-6.3500"), r.map { it.mmText() })
        assertEquals("in", r[0].display!!.unit)
    }

    @Test fun smsBadTextAndOverflowAreDiagnostics() {
        val big = "9".repeat(300)
        val e = run(d, listOf(
            frame(Sylvac.SMS_DATA, Hex.encode("hello\r".encodeToByteArray()), 0, 1),
            frame(Sylvac.SMS_DATA, Hex.encode(big.encodeToByteArray()), 1, 2),
            frame(Sylvac.SMS_DATA, Hex.encode("+1.0\r".encodeToByteArray()), 2, 3),
        ))
        assertEquals(2, e.filterIsInstance<DecodedEvent.Diagnostic>().size)
        assertEquals("1.0", readings(e).single().mmText())
    }

    @Test fun smsResponseBatteryAndIdentity() {
        val e = run(d, listOf(
            frame(Sylvac.SMS_RESPONSE, Hex.encode("BAT 87".encodeToByteArray()), 0, 1),
            frame(Sylvac.SMS_RESPONSE, Hex.encode("%\r".encodeToByteArray()), 1, 2),
            frame(Sylvac.BATTERY_LEVEL, "55", 2, 3), frame(Sylvac.BATTERY_LEVEL, "ff", 3, 4),
            frame(Sylvac.DIS_MODEL, Hex.encode("S_Cal EVO".encodeToByteArray()), 4, 5, FrameKind.READ_RESPONSE),
        ))
        assertEquals("BAT 87%", e.filterIsInstance<DecodedEvent.Response>().single().text)
        assertEquals(85, e.filterIsInstance<DecodedEvent.Status>().single().battery)
        assertEquals("S_Cal EVO", e.filterIsInstance<DecodedEvent.Identity>().single().model)
        assertEquals(1, e.filterIsInstance<DecodedEvent.Diagnostic>().size)
    }

    @Test fun setupPlanSubscribesToWhatItUses() {
        val p = d.setupPlan(null)
        assertEquals(listOf(Sylvac.SDS_MEASUREMENT, Sylvac.SDS_PARAMETERS, Sylvac.SMS_DATA, Sylvac.SMS_RESPONSE), p.subscribe.map { it.characteristic })
        assertEquals(Sylvac.SDS_MEASUREMENT, p.descriptorReads.single().characteristic)
        val onlyButton = SylvacSdsDecoder(subscribeLive = false).setupPlan(null)
        assertTrue(onlyButton.subscribe.none { it.characteristic == Sylvac.SDS_MEASUREMENT })
    }
}
