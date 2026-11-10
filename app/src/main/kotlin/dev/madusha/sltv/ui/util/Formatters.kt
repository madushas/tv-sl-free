package dev.madusha.sltv.ui.util

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter


// One copy of the time formatters (Guide, Player and Search each had their own).
private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val DAY_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE HH:mm")

fun clock(ms: Long): String = CLOCK.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
fun dayTime(ms: Long): String = DAY_TIME.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

/** 75_000 → "1:15", 3_725_000 → "1:02:05". */
fun fmtDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
