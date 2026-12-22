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
        for (kept in listOf("0.123456", "123456.7", "a123456b", "2026-12-22T06:24:07.123456Z")) assertEquals(kept, s.text(kept))
        assertEquals(JsonPrimitive("instrument-1"), s.obj(obj("serial" to "123456"))["serial"])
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
