package io.github.bearyjd.metrologie.feature.projects

import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class WallTimeFormatTest {
    // 12:00Z is 06:00 on 2026-12-16 in Chicago (UTC-6).
    private val clock = Clock.fixed(Instant.parse("2026-12-16T12:00:00Z"), ZoneId.of("America/Chicago"))
    private fun f(s: String) = WallTimeFormat.format(s, clock, Locale.US)

    @Test fun today() = assertEquals("Today 04:30", f("2026-12-16T10:30:00Z"))
    @Test fun yesterdayUsesLocalDate() = assertEquals("Yesterday 22:09", f("2026-12-16T04:09:17.694036Z"))
    @Test fun sameYear() = assertEquals("Dec 3 09:00", f("2026-12-03T15:00:00Z"))
    @Test fun otherYear() = assertEquals("Dec 3, 2025", f("2025-12-03T15:00:00Z"))
    @Test fun unparseableIsKept() = assertEquals("not a time", f("not a time"))
}
