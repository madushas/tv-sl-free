package dev.madusha.sltv.core.data

/** Where a channel's programme list opens: on air now, else the next one, else the last. -1 when empty. */
fun guideAnchor(shows: List<EpgEntry>, nowMs: Long): Int {
    val current = shows.indexOfFirst { it.endMs > nowMs }
    return if (current >= 0) current else shows.lastIndex
}
