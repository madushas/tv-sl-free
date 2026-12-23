package dev.madusha.sltv.core.provider

import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.EpgEntry

/**
 * One card in the launcher's TV SL Free preview row. Pure data: [PreviewChannelsPublisher] turns it
 * into TvContract.PreviewPrograms values, so the mapping stays testable off-device.
 */
data class PreviewProgram(
    val title: String,
    val description: String,
    val artUri: String?,
    /** Plain `dev.madusha.sltv://play?channelId=<id>`; the publisher wraps it in a VIEW intent. */
    val playUri: String,
)

/**
 * Pure mapping from the visible lineup (plus whatever the guide cache holds) to the launcher row.
 * One card per channel in lineup order: the row is a snapshot of the current provider's channels,
 * so nothing here knows which engine produced the data.
 */
object PreviewChannelMapping {
    /** Row name on the launcher: the app name, never an engine name. */
    const val CHANNEL_NAME = "TV SL Free"
    const val CHANNEL_DESCRIPTION = "Live channels and what's on now"
    const val LIVE_DESCRIPTION = "Live on TV SL Free"

    /** Cards per snapshot; a launcher row only shows a handful before scrolling. */
    const val MAX_PROGRAMS = 8

    /** How far ahead the guide read looks when the snapshot is taken. */
    const val LOOKAHEAD_MS = 3 * 60 * 60 * 1000L

    fun programs(channels: List<Channel>, guide: List<EpgEntry>, nowMs: Long): List<PreviewProgram> =
        channels.take(MAX_PROGRAMS).map { channel ->
            val entries = guide.filter { it.channelId == channel.id }
            val live = entries.firstOrNull { it.isLive(nowMs) }
            val next = entries.filter { it.startMs > nowMs }.minByOrNull { it.startMs }
            PreviewProgram(
                title = channel.name,
                description = when {
                    live != null -> live.title
                    next != null -> "Next: ${next.title}"
                    else -> LIVE_DESCRIPTION
                },
                artUri = channel.logoUrl?.takeIf { it.startsWith("https://", ignoreCase = true) },
                playUri = WatchNextMapping.deepLink(channel.id),
            )
        }
}
