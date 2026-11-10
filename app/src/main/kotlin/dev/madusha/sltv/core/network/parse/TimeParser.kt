package dev.madusha.sltv.core.network.parse

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId

/** Epoch seconds/millis, ISO instant, ISO offset (with or without the colon), or zone-less local time (device zone). */
object TimeParser {
    /** 2000-01-01 — rejects small integers (ids, counters) that would otherwise parse as 1970 timestamps. */
    private const val MIN_PLAUSIBLE_MS = 946_684_800_000L
    private val OFFSET_NO_COLON = Regex("([+-]\\d{2})(\\d{2})$")

    fun parse(raw: String, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        s.toLongOrNull()?.let { n ->
            val ms = if (n > 100_000_000_000L) n else n * 1000
            return ms.takeIf { it >= MIN_PLAUSIBLE_MS }
        }
        // "2026-11-04 10:00:00+0530" is common and NOT valid ISO: normalise before parsing.
        val iso = OFFSET_NO_COLON.replace(s.replace(' ', 'T'), "$1:$2")
        return runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(iso).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { LocalDateTime.parse(iso).atZone(zone).toInstant().toEpochMilli() }.getOrNull()
    }
}
