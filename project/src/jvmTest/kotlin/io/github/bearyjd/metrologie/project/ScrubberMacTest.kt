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
}
