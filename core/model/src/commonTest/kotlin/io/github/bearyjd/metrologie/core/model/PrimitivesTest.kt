package io.github.bearyjd.metrologie.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PrimitivesTest {
    @Test fun sha256KnownVectors() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", Sha256.hex(""))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Sha256.hex("abc"))
        assertEquals(
            "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
            Sha256.hex("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq"),
        )
        // 55, 56 and 64 byte inputs cross the padding boundaries.
        assertEquals(64, Sha256.hex("a".repeat(55)).length)
        assertTrue(Sha256.hex("a".repeat(56)) != Sha256.hex("a".repeat(55)))
        assertEquals("cdc76e5c9914fb9281a1c7e284d73e67f1809a48a497200e046d39ccc7112cd0", Sha256.hex("a".repeat(1_000_000)))
    }

    @Test fun sha256AcrossThePaddingBoundaries() {
        // Reference values from Python hashlib for "a" repeated n times (the tail is padded in a separate buffer).
        for ((n, h) in listOf(
            55 to "9f4390f8d30c2dd92ec9f095b65e2b9ae9b0a925a5258e241c9f1e910f734318",
            56 to "b35439a4ac6f0948b6d6f9e3c6af0f5f590ce20f1bde7090ef7970686ec6738a",
            63 to "7d3e74a05d7db15bce4ad9ec0658ea98e3f06eeecf16b4c6fff2da457ddc2f34",
            64 to "ffe054fe7ae0cb6dc65c3af9b61d5209f439851db43d0ba5997337df154668eb",
            65 to "635361c48bb9eab14198e76ea8ab7f1a41685d6ad62aa9146d301d4f17eb0ae0",
            119 to "31eba51c313a5c08226adf18d4a359cfdfd8d2e816b13f4af952f7ea6584dcfb",
            120 to "2f3d335432c70b580af0e8e1b3674a7c020d683aa5f73aaaedfdc55af904c21c",
            128 to "6836cf13bac400e9105071cd6af47084dfacad4e5e302c94bfed24e013afb73e",
        )) assertEquals(h, Sha256.hex("a".repeat(n)), "length $n")
    }

    @Test fun decimalParsePrintAndRoundTrip() {
        for (s in listOf("20.580", "0.01", "60.120", "-1.5", "0", "100", "-0.05")) assertEquals(s, Decimal.parse(s).toString())
        assertEquals(Decimal(20580, 3), Decimal.parse("20.580"))
        assertTrue(Decimal.parse("20.58").valueEquals(Decimal.parse("20.580")))
        assertEquals(20.58, Decimal.parse("20.580").asDouble)
        assertFailsWith<IllegalArgumentException> { Decimal.parse("1e3") }
        assertFailsWith<IllegalArgumentException> { Decimal.parse("") }
    }

    @Test fun sylvacGoldenVectorIsExact() {
        // BLUETOOTH_PROTOCOLS section 7: 0x013A06A0 x 10^-9 m = 20.58 mm; and 0x03955BC0 = 60.12 mm.
        val a = Decimal.millimetresFromMetreCount(0x013A06A0L, -9)
        assertTrue(a.valueEquals(Decimal(20_580, 3)))
        assertEquals("20.580000", a.toString())
        assertEquals("60.120000", Decimal.millimetresFromMetreCount(0x03955BC0L, -9).toString())
        assertEquals("5", Decimal.millimetresFromMetreCount(5, 0).let { Decimal(it.unscaled / 1000, 0).toString() })
    }

    @Test fun quantityJsonShape() {
        val j = ModelJson.json
        assertEquals("""{"dimension":"LENGTH","exact":"60.120"}""", j.encodeToString(Quantity.serializer(), Quantity.mm("60.120")))
        assertEquals("""{"dimension":"LENGTH","approx":1.5}""", j.encodeToString(Quantity.serializer(), Quantity.mmApprox(1.5)))
        assertEquals(Quantity.mm("0.01"), j.decodeFromString(Quantity.serializer(), """{"dimension":"LENGTH","exact":"0.01"}"""))
        assertFailsWith<Exception> { j.decodeFromString(Quantity.serializer(), """{"dimension":"LENGTH"}""") }
    }

    @Test fun idsSerialiseAsPlainStrings() {
        assertEquals("\"m-1\"", ModelJson.json.encodeToString(MeasurementId.serializer(), MeasurementId("m-1")))
    }

    @Test fun uncertaintyExpandedAndPlaceholder() {
        val u = Uncertainty.placeholder(0.02, "x")
        assertEquals(0.04, u.expanded(2.0))
        assertTrue(u.isPlaceholder)
        assertTrue(UncertaintyBasis.PLACEHOLDER < UncertaintyBasis.GAUGE_BLOCK_CHECK)
    }

    @Test fun ledgerChainDetectsTampering() {
        val e = { seq: Long -> LedgerEntry<String>(seq, null, "measurement", entityId = "m$seq", revision = 1, op = LedgerOp.PUT, at = T.stamp(), actor = T.user, payload = "x") }
        val ser = LedgerEntry.serializer(kotlinx.serialization.serializer<String>())
        val l0 = LedgerChain.encodeNext(ser, null, e(0))
        val l1 = LedgerChain.encodeNext(ser, l0, e(1))
        val l2 = LedgerChain.encodeNext(ser, l1, e(2))
        assertEquals(emptyList(), LedgerChain.verify("m", listOf(l0, l1, l2)))
        assertEquals(LedgerChain.hashLine(l2), LedgerChain.head(listOf(l0, l1, l2)))
        assertTrue(LedgerChain.verify("m", listOf(l0, l1.replace("\"x\"", "\"y\""), l2)).isNotEmpty())
        assertTrue(LedgerChain.verify("m", listOf(l0, l2)).isNotEmpty())
        assertTrue(LedgerChain.verify("m", listOf("not json")).isNotEmpty())
    }
}
