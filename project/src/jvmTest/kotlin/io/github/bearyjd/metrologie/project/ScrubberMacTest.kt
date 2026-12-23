package io.github.bearyjd.metrologie.project

import io.github.bearyjd.metrologie.core.model.ExportProfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

class ScrubberMacTest {
    private val macLike = Regex("(?i)(?<![0-9a-f])([0-9a-f]{2}[:-]){5}[0-9a-f]{2}|(?<![0-9a-f])[0-9a-f]{12}(?![0-9a-f])")

    @Test fun unseparatedMacsInSessionIdsAndPathsAreAliasedConsistently() {
        val s = Scrubber(false, null)
        val a = s.text("ble-AABBCCDDEEFF-1700000000000")
        assertTrue(!macLike.containsMatchIn(a), a)
        assertEquals("ble-ble-1-1700000000000", a)
        assertEquals("ble-ble-1-7", s.text("ble-aabbccddeeff-7"))
        val p = s.text("raw/ble-aabbccddeeff-1700000000000/000001.bin")
        assertTrue(!macLike.containsMatchIn(p), p)
        // separated and unseparated forms of the same address are different keys but both removed
        assertTrue(!macLike.containsMatchIn(s.text("AA:BB:CC:DD:EE:FF")))
        // longer hex runs (hashes) are untouched
        val h = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        assertEquals(h, s.text(h))
    }

    @Test fun shareRewriteScrubsMacsFromEntriesAndPaths() {
        val rw = RedactionRewrite(ExportOptions(ExportProfile.SHARE), Instant.fromEpochMilliseconds(0))
        val e = rw.entry("raw", JsonObject(mapOf("session" to JsonPrimitive("ble-A1B2C3D4E5F6-99"), "file" to JsonPrimitive("raw/ble-A1B2C3D4E5F6-99/000.bin"))))
        assertTrue(!macLike.containsMatchIn(e.toString()), e.toString())
        assertTrue(!macLike.containsMatchIn(rw.mapPath("raw/ble-A1B2C3D4E5F6-99/000.bin")))
    }

    @Test fun rawFramePayloadsAndTimestampsOfTwelveHexDigitsAreNotRewritten() {
        val rw = RedactionRewrite(ExportOptions(ExportProfile.SHARE), Instant.fromEpochMilliseconds(0))
        // A 6-byte notification payload and a 12-digit stamp look exactly like an unseparated MAC; they must survive.
        val e = rw.entry("raw", JsonObject(mapOf("hex" to JsonPrimitive("a1b2c3d4e5f6"), "stamp" to JsonPrimitive("202612071201"))))
        assertEquals(JsonPrimitive("a1b2c3d4e5f6"), e["hex"])
        assertEquals(JsonPrimitive("202612071201"), e["stamp"])
    }

    private fun obj(vararg p: Pair<String, String>) = JsonObject(p.associate { it.first to JsonPrimitive(it.second) })

    @Test fun aKnownSerialIsReplacedInTextButNotInsideNumbersHashesOrTimes() {
        val s = Scrubber(false, null)
        s.learn(obj("serial" to "123456"))
        s.learn(obj("serial" to "AB-7.1(x)"))
        assertEquals("caliper instrument-1, spare instrument-2.", s.text("caliper 123456, spare ab-7.1(X)."))
        for (kept in listOf("0.123456", "123456.7", "-0,123456 mm", "9123456", "1234567", "2026-12-22T06:24:07.123456Z")) assertEquals(kept, s.text(kept))
        assertEquals(JsonPrimitive("instrument-1"), s.obj(obj("serial" to "123456"))["serial"])
    }

    @Test fun aKnownSerialIsFoundNextToLettersAndPunctuation() {
        val s = Scrubber(false, null)
        s.learn(obj("serial" to "12345678"))
        s.learn(obj("serial" to "AB12345"))
        for ((written, shared) in listOf(
            "Plate SN12345678" to "Plate SNinstrument-1", "Mitutoyo12345678" to "Mitutoyoinstrument-1", "x 12345678.5" to "x instrument-1.5",
            "12345678mm_plate" to "instrument-1mm_plate", "SNAB12345" to "SNinstrument-2", "7ab12345x" to "7instrument-2x",
            "S/N 12345678" to "S/N instrument-1", "caliper#AB12345" to "caliper#instrument-2",
        )) assertEquals(shared, s.text(written))
        val hash = "12345678ab12345c".repeat(4)
        for (kept in listOf(hash, "photos/$hash.jpg", "12345678-0000-1000-8000-00805f9b34fb", "ble-1-1712345678000", "2026-12-22T06:24:07.12345678Z")) assertEquals(kept, s.text(kept))
    }

    @Test fun aShortSerialNextToLettersIsLeftSoThatFieldNamesSurvive() {
        val s = Scrubber(false, null)
        s.learn(obj("serial" to "A256"))
        assertEquals("sourceManifestSha256", s.text("sourceManifestSha256"))
        assertEquals("caliper instrument-1", s.text("caliper a256"))
    }

    @Test fun aKnownAddressIsFoundNextToLetters() {
        val s = Scrubber(false, null)
        s.learn(obj("address" to "A1B2C3D4E5F6"))
        assertEquals("MACble-1x", s.text("MACa1b2c3d4e5f6x"))
    }

    @Test fun aBlankSerialBecomesAnAlias() {
        val s = Scrubber(false, null)
        val o = obj("serial" to "")
        s.learn(o)
        assertEquals(JsonPrimitive("instrument-1"), s.obj(o)["serial"])
        assertEquals(JsonPrimitive("instrument-1"), s.obj(obj("serial" to "  "))["serial"])
        assertEquals("a note", s.text("a note"))
    }

    @Test fun aliasesOfAnEarlierRedactionKeepTheirNumbers() {
        val s = Scrubber(false, null)
        val lines = listOf(obj("serial" to "BBBB-2222", "id" to "11:22:33:44:55:66"), obj("serial" to "instrument-1", "id" to "ble-1"), obj("notes" to "not instrument-2"))
        lines.forEach { s.learn(it) }
        assertEquals(listOf("instrument-3", "instrument-1"), lines.take(2).map { (s.obj(it)["serial"] as JsonPrimitive).content })
        assertEquals(listOf("ble-2", "ble-1"), lines.take(2).map { (s.obj(it)["id"] as JsonPrimitive).content })
    }

    @Test fun aSerialTooShortToBeToldApartIsReplacedUnderItsKeyOnly() {
        val s = Scrubber(false, null)
        s.learn(obj("serial" to "60"))
        assertEquals("60 mm", s.text("60 mm"))
        assertEquals(JsonPrimitive("instrument-1"), s.obj(obj("serial" to "60"))["serial"])
        assertEquals(JsonPrimitive("3630"), s.obj(obj("channel" to "5010", "bytesHex" to "3630"))["bytesHex"])
        // ... and in the frame of the serial characteristic, whatever way its id is written
        for (c in listOf("2a25", "0x2A25", "00002A25-0000-1000-8000-00805F9B34FB", "180a/2a25")) assertEquals(JsonPrimitive(""), s.obj(obj("channel" to c, "bytesHex" to "3630"))["bytesHex"], c)
        assertEquals(JsonPrimitive("3630"), s.obj(obj("channel" to "f2a25000-0000-1000-8000-00805f9b34fb", "bytesHex" to "3630"))["bytesHex"])
    }

    @Test fun aShortOrPlainSerialIsFoundWhereTheTextSaysItIsOne() {
        val s = Scrubber(false, null)
        for (v in listOf("60", "A256", "PORT", "12345")) s.learn(obj("serial" to v))
        s.learn(JsonObject(mapOf("make" to JsonPrimitive("Make"), "model" to JsonPrimitive("X1"), "serial" to JsonPrimitive("60"))))
        for ((written, shared) in listOf(
            "S/N 60" to "S/N instrument-1", "sn:60, 60 mm" to "sn:instrument-1, 60 mm", "Serial no. 60" to "Serial no. instrument-1",
            "serial number is 60." to "serial number is instrument-1.", "Make X1 (60)" to "Make X1 (instrument-1)", "SNA256" to "SNinstrument-2",
            "serial: port" to "serial: instrument-3", "S/N PORT" to "S/N instrument-3", "serial 12345" to "serial instrument-4", "serial=\"60\"" to "serial=\"instrument-1\"",
        )) assertEquals(shared, s.text(written))
        for (kept in listOf("60 mm", "(60)", "serial 600", "serial 60.5", "S/N 60a", "sensor 60", "serial port", "USB port", "sha256", "12345", "12345 mm")) assertEquals(kept, s.text(kept))
    }

    @Test fun aSerialIsFoundWhenItIsWrittenWithOtherSeparators() {
        val s = Scrubber(false, null)
        for (v in listOf("AB-1234", "CD5678X", "12345678", "00987654", "CAL0001", "1234-9876")) s.learn(obj("serial" to v))
        for ((written, shared) in listOf(
            "AB1234" to "instrument-1", "ab 1234" to "instrument-1", "x AB_1234, y" to "x instrument-1, y", "CD-5678-X" to "instrument-2", "cd 5678x" to "instrument-2",
            "0012345678" to "instrument-3", "1234 5678" to "instrument-3", "123-456-78" to "123-456-78", "no 987654" to "no instrument-4", "CAL 0001" to "instrument-5",
            "12349876" to "instrument-6", "1234 9876" to "instrument-6",
        )) assertEquals(shared, s.text(written), written)
        for (kept in listOf(
            "AB-12345", "AB-123", "912345678", "123456789", "0.0012345678", "12 34 56 78", "12, 345678", "1234.5678", "1234.9876", "1234\n5678", "2026-12-22", "cal-0001", "m-0001", "CD 56 78X",
        )) assertEquals(kept, s.text(kept), kept)
    }

    @Test fun aSerialSeenOnlyInAFrameIsReplacedInTheLedgersToo() {
        val rw = RedactionRewrite(ExportOptions(ExportProfile.SHARE), Instant.fromEpochMilliseconds(0))
        rw.prepare(sequenceOf(obj("channel" to "2a25", "bytesHex" to "534e2d343200")))
        assertEquals(JsonPrimitive("read with instrument-1"), rw.entry("measurements", obj("notes" to "read with SN-42"))["notes"])
    }

    @Test fun aTornRawLineIsReplacedByAnEmptyRecord() {
        val rw = RedactionRewrite(ExportOptions(ExportProfile.SHARE), Instant.fromEpochMilliseconds(0))
        val f = io.github.bearyjd.metrologie.core.model.ManifestFile("raw/x/s-0001.jsonl", 1, "0".repeat(64), "raw-log", "application/x-ndjson", true, Instant.fromEpochMilliseconds(0))
        assertEquals("{\"a\":\"b\"}\n{}\n", rw.file(f, "{\"a\":\"b\"}\n{\"channel\":\"2a25\",\"bytesHex\":\"534e".encodeToByteArray())!!.decodeToString())
    }
}
