package dev.madusha.sltv.core.provider

import android.content.ContentValues
import android.content.Context
import android.media.tv.TvContract
import android.os.Build
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Best-effort publisher for one row in Android TV's Watch Next list
 * (`content://android.media.tv/watch_next_program`). Keeps the row id in SharedPreferences and updates
 * it in place; falls back to clearing our own rows and inserting a new one.
 *
 * Playback must never be affected by a missing provider/permission, so every provider call catches
 * RuntimeException and runs off the main thread.
 */
class WatchNextPublisher(
    context: Context,
    private val scope: CoroutineScope,
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("watch_next", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private var lastEngagementMs = Long.MIN_VALUE

    /** Schedules an update; older snapshots that arrive late are ignored. */
    fun publish(item: WatchNextItem) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        scope.launch(Dispatchers.IO) {
            lock.withLock {
                if (item.nowMs < lastEngagementMs) return@withLock
                try {
                    val row = WatchNextMapping.toRow(item)
                    writeRow(row)
                    lastEngagementMs = item.nowMs
                } catch (e: RuntimeException) {
                    // Watch Next is optional: keep playback working on boxes without the provider.
                }
            }
        }
    }

    /** One-shot removal of this app's Watch Next entries when the user opts out. */
    fun clear() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        scope.launch(Dispatchers.IO) {
            lock.withLock { clearRows() }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun clearRows() {
        // No selection: TvProvider scopes this to the calling package's own rows without ACCESS_ALL_EPG_DATA.
        tryProvider { appContext.contentResolver.delete(TvContract.WatchNextPrograms.CONTENT_URI, null, null) }
        prefs.edit().remove(KEY_ROW_ID).apply()
        // Anything already queued is older than this clear, so publish's engagement guard drops it.
        lastEngagementMs = System.currentTimeMillis()
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun writeRow(row: WatchNextRow) {
        val resolver = appContext.contentResolver
        val values = row.toContentValues()
        val savedId = prefs.getLong(KEY_ROW_ID, 0L)

        if (savedId > 0L) {
            val updated = tryProvider { resolver.update(TvContract.buildWatchNextProgramUri(savedId), values, null, null) } ?: 0
            if (updated > 0) return
            // Row vanished (provider reset / app data restored): remove the stale id, then recreate.
            tryProvider { resolver.delete(TvContract.buildWatchNextProgramUri(savedId), null, null) }
        }
        // No selection: TvProvider scopes this to the calling package's own rows without needing ACCESS_ALL_EPG_DATA.
        tryProvider { resolver.delete(TvContract.WatchNextPrograms.CONTENT_URI, null, null) }
        val inserted = tryProvider { resolver.insert(TvContract.WatchNextPrograms.CONTENT_URI, values) }
        val newId = inserted?.lastPathSegment?.toLongOrNull()
        if (newId != null && newId > 0L) {
            prefs.edit().putLong(KEY_ROW_ID, newId).apply()
        } else {
            prefs.edit().remove(KEY_ROW_ID).apply()
        }
    }

    private inline fun <T> tryProvider(block: () -> T): T? = try {
        block()
    } catch (e: RuntimeException) {
        null
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun WatchNextRow.toContentValues(): ContentValues = ContentValues().apply {
        put(TvContract.BaseTvColumns.COLUMN_PACKAGE_NAME, WatchNextMapping.PACKAGE_NAME)
        put(TvContract.WatchNextPrograms.COLUMN_TITLE, title)
        put(TvContract.WatchNextPrograms.COLUMN_EPISODE_TITLE, episodeTitle)
        put(TvContract.WatchNextPrograms.COLUMN_SHORT_DESCRIPTION, shortDescription)
        put(TvContract.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE, watchNextType)
        put(TvContract.WatchNextPrograms.COLUMN_TYPE, type)
        put(TvContract.WatchNextPrograms.COLUMN_INTENT_URI, intentUri)
        put(TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, lastEngagementTimeUtcMillis)
        put(TvContract.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, lastPlaybackPositionMillis)
        put(TvContract.WatchNextPrograms.COLUMN_DURATION_MILLIS, durationMillis)
        put(TvContract.WatchNextPrograms.COLUMN_LIVE, live)
        // COLUMN_BROWSABLE is a provider-owned system column: setting it throws SecurityException
        // on Android 14. Watch Next rows are browsable by the provider without writing it.
        put(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_ASPECT_RATIO, TvContract.WatchNextPrograms.ASPECT_RATIO_16_9)
        put(TvContract.WatchNextPrograms.COLUMN_THUMBNAIL_ASPECT_RATIO, TvContract.WatchNextPrograms.ASPECT_RATIO_16_9)
        putNullable(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_URI, posterArtUri)
        putNullable(TvContract.WatchNextPrograms.COLUMN_THUMBNAIL_URI, thumbnailArtUri)
        putNullable(TvContract.WatchNextPrograms.COLUMN_START_TIME_UTC_MILLIS, startTimeUtcMillis)
        putNullable(TvContract.WatchNextPrograms.COLUMN_END_TIME_UTC_MILLIS, endTimeUtcMillis)
    }

    private fun ContentValues.putNullable(key: String, value: String?) {
        if (value == null) putNull(key) else put(key, value)
    }

    private fun ContentValues.putNullable(key: String, value: Long?) {
        if (value == null) putNull(key) else put(key, value)
    }

    private companion object {
        const val KEY_ROW_ID = "row_id"
    }
}
