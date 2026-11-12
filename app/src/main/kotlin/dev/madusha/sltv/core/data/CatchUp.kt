package dev.madusha.sltv.core.data

enum class Availability { Available, NotFinished, Expired, Unsupported, Blocked }

/** Availability rules kept pure so the Guide never offers catch-up blindly. */
object CatchUp {
    private const val HOUR_MS = 3_600_000L

    fun availability(channel: Channel, show: EpgEntry, nowMs: Long): Availability = when {
        // PEO TV: the server hands out a manifest only for programmes the account may replay, so its presence IS the rule.
        show.replayUrl != null -> if (show.endMs > nowMs) Availability.NotFinished else Availability.Available
        !channel.timeshiftable || channel.tsHours <= 0 -> Availability.Unsupported
        show.blocked -> Availability.Blocked
        show.endMs > nowMs -> Availability.NotFinished
        show.startMs < nowMs - channel.tsHours * HOUR_MS -> Availability.Expired
        else -> Availability.Available
    }
}

/** Finished programmes of [channel] that can be replayed now, newest first. Fetches that channel's guide if it is stale. */
suspend fun EpgSource.replayable(channel: Channel, lineup: List<Long>, limit: Int = Int.MAX_VALUE): List<EpgEntry> {
    ensure(lineup, listOf(channel.id), false)
    val now = System.currentTimeMillis()
    return window(listOf(channel.id), gridWindow().first, now)
        .filter { CatchUp.availability(channel, it, now) == Availability.Available }
        .sortedByDescending { it.startMs }
        .take(limit)
}
