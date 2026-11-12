package dev.madusha.sltv.core.data

data class Channel(
    val id: Long,
    /** Backend slug ("channelone") — keys stream-link and catch-up endpoints. */
    val uid: String,
    val name: String,
    val logoUrl: String?,
    val number: Int?,
    val isEntitled: Boolean,
    val timeshiftable: Boolean = false,
    val tsHours: Int = 0,
)

data class EpgEntry(
    val channelId: Long,
    val title: String,
    val description: String?,
    val startMs: Long,
    val endMs: Long,
    val showId: Long? = null,
    val imageId: Long? = null,
    val ageRatingId: Long? = null,
    val subtitle: String? = null,
    val blocked: Boolean = false,
    val infoLoaded: Boolean = false,
    /** PEO TV: direct replay manifest of this programme (null = none offered). */
    val replayUrl: String? = null,
) {
    fun isLive(nowMs: Long) = nowMs in startMs until endMs
    fun progress(nowMs: Long): Float =
        ((nowMs - startMs).toFloat() / (endMs - startMs).coerceAtLeast(1)).coerceIn(0f, 1f)
}

/** What is on right now, per channel (for card titles + progress bars). */
data class NowInfo(val title: String, val startMs: Long, val endMs: Long) {
    fun progress(nowMs: Long): Float =
        ((nowMs - startMs).toFloat() / (endMs - startMs).coerceAtLeast(1)).coerceIn(0f, 1f)
}

data class LiveLink(
    val streamUrl: String,
    val licenseUrl: String?,
    val authToken: String? = null,
    /** Hint for the player; null = let it infer (Dialog manifests are DASH .mpd). */
    val mimeType: String? = null,
    /** Concurrency slot token (kept for a future heartbeat; contract unconfirmed). */
    val limitToken: String? = null,
    /** false = catch-up / VOD semantics (seek bar spans start→end, no live edge). */
    val isLive: Boolean = true,
    val startMs: Long? = null,
    val endMs: Long? = null,
)

/** Raised when the backend says a channel/programme can't be played right now (rights, concurrency…). */
class StreamUnavailableException(message: String) : Exception(message)

/** Wraps around the ends so Channel Up on the last channel lands on the first. */
fun List<Channel>.neighborOf(currentId: Long?, delta: Int): Channel? {
    if (isEmpty()) return null
    val i = indexOfFirst { it.id == currentId }
    if (i < 0) return if (delta >= 0) first() else last()
    return this[Math.floorMod(i + delta, size)]
}
