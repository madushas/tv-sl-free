package dev.madusha.sltv.core.provider

import java.net.URI
import java.net.URLDecoder

/** Deep-link target for one TV SL Free channel, optionally a catch-up programme. */
data class WatchNextPlayLink(val channelId: Long, val catchupStartMs: Long? = null)

/**
 * Whether the player may publish to Watch Next. Fail-closed: the opt-out is read from DataStore
 * asynchronously, so anything but a loaded `true` leaves the launcher row untouched.
 */
fun watchNextPublishAllowed(enabled: Boolean?): Boolean = enabled == true

/** Everything the player knows when it publishes a Watch Next row. Pure data, no Android types. */
data class WatchNextItem(
    val channelId: Long,
    val channelName: String,
    val live: Boolean,
    val epgTitle: String? = null,
    val epgDescription: String? = null,
    val programmeStartMs: Long? = null,
    val programmeEndMs: Long? = null,
    val catchupStartMs: Long? = null,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val logoUrl: String? = null,
    val nowMs: Long = System.currentTimeMillis(),
)

/** The public Watch Next columns for one row, ready to become ContentValues. */
data class WatchNextRow(
    val title: String,
    val episodeTitle: String,
    val shortDescription: String,
    val watchNextType: Int,
    val type: Int,
    val intentUri: String,
    val lastEngagementTimeUtcMillis: Long,
    val lastPlaybackPositionMillis: Long,
    val durationMillis: Long,
    val posterArtUri: String?,
    val thumbnailArtUri: String?,
    val live: Int,
    val startTimeUtcMillis: Long?,
    val endTimeUtcMillis: Long?,
)

/**
 * Pure mapping between TV SL Free playback facts and Android TV's Watch Next contract.
 * The numeric constants mirror TvContract.WatchNextPrograms (public Android API, API 26+).
 */
object WatchNextMapping {
    const val PACKAGE_NAME = "dev.madusha.sltv"
    const val URI_SCHEME = "dev.madusha.sltv"
    const val URI_HOST = "play"
    const val PARAM_CHANNEL_ID = "channelId"
    const val PARAM_CATCHUP_START_MS = "catchupStartMs"

    const val WATCH_NEXT_TYPE_CONTINUE = 0 // TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE
    const val WATCH_NEXT_TYPE_NEW = 2 // TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_NEW
    const val TYPE_TV_EPISODE = 3 // TvContract.WatchNextPrograms.TYPE_TV_EPISODE

    private const val LIVE_DESCRIPTION = "Live on TV SL Free"
    private const val CATCHUP_DESCRIPTION = "Catch-up on TV SL Free"

    /** `dev.madusha.sltv://play?channelId=<long>[&catchupStartMs=<long>]` (plain VIEW data URI). */
    fun deepLink(channelId: Long, catchupStartMs: Long? = null): String {
        val base = "$URI_SCHEME://$URI_HOST?$PARAM_CHANNEL_ID=$channelId"
        return if (catchupStartMs != null) "$base&$PARAM_CATCHUP_START_MS=$catchupStartMs" else base
    }

    /** Parses a plain deep link; returns null for anything that is not our `play` URI. */
    fun parseDeepLink(raw: String?): WatchNextPlayLink? {
        if (raw.isNullOrBlank()) return null
        val uri = try {
            URI(raw.trim())
        } catch (e: Exception) {
            return null
        }
        if (!URI_SCHEME.equals(uri.scheme, ignoreCase = true)) return null
        if (!URI_HOST.equals(uri.host, ignoreCase = true)) return null
        val query = uri.rawQuery ?: return null
        val params = query.split('&')
            .mapNotNull { part ->
                if (part.isEmpty()) return@mapNotNull null
                val eq = part.indexOf('=')
                if (eq < 0) decode(part) to "" else decode(part.substring(0, eq)) to decode(part.substring(eq + 1))
            }
            .toMap()
        val channelId = params[PARAM_CHANNEL_ID]?.toLongOrNull() ?: return null
        val catchup = params[PARAM_CATCHUP_START_MS]?.toLongOrNull()?.takeIf { it > 0L }
        return WatchNextPlayLink(channelId, catchup)
    }

    fun toRow(item: WatchNextItem): WatchNextRow {
        val title = item.epgTitle?.trim()?.takeIf { it.isNotEmpty() } ?: item.channelName
        val description = item.epgDescription?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (item.live) LIVE_DESCRIPTION else CATCHUP_DESCRIPTION
        val logo = item.logoUrl?.trim()?.takeIf { it.startsWith("https://", ignoreCase = true) }
        val duration = if (item.live) 0L else item.durationMs.coerceAtLeast(0L)
        val position = if (item.live) {
            0L
        } else {
            val raw = item.positionMs.coerceAtLeast(0L)
            if (duration > 0) raw.coerceAtMost(duration) else raw
        }
        return WatchNextRow(
            title = title,
            episodeTitle = item.channelName,
            shortDescription = description,
            // Live is a current broadcast, not a resumable recording: NEW makes launchers say "Watch"/"New"
            // instead of claiming there is a resume position.
            watchNextType = if (item.live) WATCH_NEXT_TYPE_NEW else WATCH_NEXT_TYPE_CONTINUE,
            type = TYPE_TV_EPISODE,
            intentUri = deepLink(item.channelId, if (item.live) null else item.catchupStartMs),
            lastEngagementTimeUtcMillis = item.nowMs,
            lastPlaybackPositionMillis = position,
            durationMillis = duration,
            posterArtUri = logo,
            thumbnailArtUri = logo,
            live = if (item.live) 1 else 0,
            startTimeUtcMillis = item.programmeStartMs,
            endTimeUtcMillis = item.programmeEndMs,
        )
    }

    private fun decode(value: String): String = try {
        URLDecoder.decode(value, "UTF-8")
    } catch (e: IllegalArgumentException) {
        value
    }
}
