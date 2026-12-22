package dev.madusha.sltv.core.tv.input

import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.EpgEntry

/**
 * One programme row destined for `TvContract.Programs`. Pure data: [TvInputSync] turns it into
 * ContentValues, so the mapping stays testable off-device.
 */
data class TvProgram(
    val title: String,
    val description: String?,
    val startMs: Long,
    val endMs: Long,
)

/**
 * Pure mapping between the provider-neutral lineup/guide and the system TV input's rows.
 * Nothing here knows which engine produced the data.
 */
object TvInputMapping {
    /** Guide published around now: enough for the Live tab's now/next and a day of EPG. */
    const val GUIDE_PAST_MS = 3 * 60 * 60 * 1000L
    const val GUIDE_AHEAD_MS = 24 * 60 * 60 * 1000L

    /**
     * Stable per-channel key stored in the channel row (`COLUMN_SERVICE_ID`): the provider channel
     * id, so a resync updates the same row instead of duplicating it when names or numbers change.
     */
    fun channelKey(channel: Channel): String = channel.id.toString()

    /** Channel number as the user sees it; channels without one fall back to their lineup position. */
    fun channelNumber(channel: Channel, index: Int): String =
        channel.number?.toString() ?: (index + 1).toString()

    /** Guide entries of one channel overlapping [fromMs, toMs), ordered, one per start time. */
    fun programs(channelId: Long, guide: List<EpgEntry>, fromMs: Long, toMs: Long): List<TvProgram> =
        guide.asSequence()
            .filter { it.channelId == channelId && it.endMs > fromMs && it.startMs < toMs && it.endMs > it.startMs }
            .sortedBy { it.startMs }
            .distinctBy { it.startMs }
            .map { TvProgram(it.title, it.description, it.startMs, it.endMs) }
            .toList()
}
