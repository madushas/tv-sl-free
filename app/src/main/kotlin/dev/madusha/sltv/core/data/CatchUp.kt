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
