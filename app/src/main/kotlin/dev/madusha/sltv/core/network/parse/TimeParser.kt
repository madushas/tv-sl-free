package dev.madusha.sltv.core.network.parse

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId


/** Epoch seconds, epoch millis, ISO instant, ISO offset, or zone-less local time (device zone). */
object TimeParser {
    fun parse(raw: String, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val s = raw.trim()
        s.toLongOrNull()?.let { return if (it > 100_000_000_000L) it else it * 1000 }
        return runCatching { Instant.parse(s).toEpochMilli() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching {
                LocalDateTime.parse(s.replace(' ', 'T')).atZone(zone).toInstant().toEpochMilli()
            }.getOrNull()
    }
}
