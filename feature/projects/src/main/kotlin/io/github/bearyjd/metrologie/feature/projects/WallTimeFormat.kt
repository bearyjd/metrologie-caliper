package io.github.bearyjd.metrologie.feature.projects

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/**
 * Human text for a stored ISO-8601 instant ("2026-12-16T04:09:17.694036Z"): "Today 23:09", "Yesterday 08:15",
 * "Dec 3 09:00", or "Dec 3, 2025" for another year. Clock and zone are injected so tests are deterministic.
 * Unparseable input is returned unchanged (never hidden).
 */
public object WallTimeFormat {
    public fun format(iso: String, clock: Clock = Clock.systemDefaultZone(), locale: Locale = Locale.getDefault()): String {
        val instant = try { Instant.parse(iso) } catch (_: DateTimeParseException) { return iso }
        val zone: ZoneId = clock.zone
        val local = instant.atZone(zone)
        val today: LocalDate = clock.instant().atZone(zone).toLocalDate()
        val date = local.toLocalDate()
        val time = DateTimeFormatter.ofPattern("HH:mm", locale).format(local)
        return when {
            date == today -> "Today $time"
            date == today.minusDays(1) -> "Yesterday $time"
            date.year == today.year -> DateTimeFormatter.ofPattern("MMM d", locale).format(local) + " " + time
            else -> DateTimeFormatter.ofPattern("MMM d, yyyy", locale).format(local)
        }
    }
}
