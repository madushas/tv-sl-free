package dev.madusha.sltv.core.provider

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.tv.TvContract
import android.net.Uri
import android.os.Build
import android.provider.BaseColumns
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Best-effort publisher for one app preview channel: a `TvContract.Channels.TYPE_PREVIEW` row plus
 * its `TvContract.PreviewPrograms` cards. Keeps the channel id in SharedPreferences and updates it
 * in place; when the id is gone it removes the package's leftover rows before inserting, so a
 * relaunch never duplicates the row.
 *
 * The launcher row is optional, so every provider call catches RuntimeException and runs off the
 * main thread, exactly like [WatchNextPublisher].
 */
class PreviewChannelsPublisher(
    context: Context,
    private val scope: CoroutineScope,
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("preview_channel", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private var job: Job? = null

    /** Replaces the row's cards with [programs]; a newer request supersedes an older one. */
    fun publish(programs: List<PreviewProgram>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        enqueue { write(programs) }
    }

    /** Removes the row and its cards (opt-out, or no lineup left). */
    fun clear() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        enqueue { deleteRows() }
    }

    private fun enqueue(block: () -> Unit) {
        // Only the newest snapshot matters: cancel the queued one before it can write stale data.
        // A write already in flight finishes (no suspension points inside), then the lock passes on.
        job?.cancel()
        job = scope.launch(Dispatchers.IO) {
            lock.withLock {
                try {
                    block()
                } catch (e: RuntimeException) {
                    // The launcher row is optional: a box without the provider must keep working.
                }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun write(programs: List<PreviewProgram>) {
        val resolver = appContext.contentResolver
        val channelId = ensureChannel() ?: return
        // The cards are a snapshot of the lineup: drop the old ones so nothing stale survives.
        tryProvider { resolver.delete(TvContract.buildPreviewProgramsUriForChannel(channelId), null, null) }
        programs.forEach { program ->
            tryProvider { resolver.insert(TvContract.PreviewPrograms.CONTENT_URI, program.toContentValues(channelId)) }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun ensureChannel(): Long? {
        val resolver = appContext.contentResolver
        val values = channelValues()
        val savedId = prefs.getLong(KEY_CHANNEL_ID, 0L)
        if (savedId > 0L) {
            val updated = tryProvider { resolver.update(TvContract.buildChannelUri(savedId), values, null, null) } ?: 0
            if (updated > 0) return savedId
        }
        deleteRows() // stale id, or rows left from a backup restore: start from nothing
        val inserted = tryProvider { resolver.insert(TvContract.Channels.CONTENT_URI, values) }
        val channelId = inserted?.lastPathSegment?.toLongOrNull()
        if (channelId == null || channelId <= 0L) return null
        prefs.edit().putLong(KEY_CHANNEL_ID, channelId).apply()
        // The first channel of a package is approved without a user prompt; later ones may prompt.
        tryProvider { TvContract.requestChannelBrowsable(appContext, channelId) }
        return channelId
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun deleteRows() {
        val resolver = appContext.contentResolver
        // No selection: the provider returns only rows this package may see; keep exactly ours.
        val channelIds = tryProvider {
            resolver.query(TvContract.Channels.CONTENT_URI, CHANNEL_PROJECTION, null, null, null)?.use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        if (cursor.getString(1) == TvContract.Channels.TYPE_PREVIEW &&
                            cursor.getString(2) == appContext.packageName
                        ) {
                            add(cursor.getLong(0))
                        }
                    }
                }
            }
        }.orEmpty()
        channelIds.forEach { channelId ->
            tryProvider { resolver.delete(TvContract.buildPreviewProgramsUriForChannel(channelId), null, null) }
            tryProvider { resolver.delete(TvContract.buildChannelUri(channelId), null, null) }
        }
        prefs.edit().remove(KEY_CHANNEL_ID).apply()
    }

    private fun channelValues(): ContentValues = ContentValues().apply {
        put(TvContract.Channels.COLUMN_TYPE, TvContract.Channels.TYPE_PREVIEW)
        put(TvContract.Channels.COLUMN_DISPLAY_NAME, PreviewChannelMapping.CHANNEL_NAME)
        put(TvContract.Channels.COLUMN_DESCRIPTION, PreviewChannelMapping.CHANNEL_DESCRIPTION)
        // COLUMN_BROWSABLE is provider-owned: the row is made visible by requestChannelBrowsable.
        launchIntentUri()?.let { put(TvContract.Channels.COLUMN_APP_LINK_INTENT_URI, it) }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun PreviewProgram.toContentValues(channelId: Long): ContentValues = ContentValues().apply {
        put(TvContract.PreviewPrograms.COLUMN_CHANNEL_ID, channelId)
        // TYPE_CHANNEL: each card stands for one live channel; a preview channel requires a type.
        put(TvContract.PreviewPrograms.COLUMN_TYPE, TvContract.PreviewPrograms.TYPE_CHANNEL)
        put(TvContract.PreviewPrograms.COLUMN_TITLE, title)
        put(TvContract.PreviewPrograms.COLUMN_SHORT_DESCRIPTION, description)
        // COLUMN_INTENT_URI is documented as Intent.toUri(Intent.URI_INTENT_SCHEME), not a plain URI.
        put(
            TvContract.PreviewPrograms.COLUMN_INTENT_URI,
            Intent(Intent.ACTION_VIEW, Uri.parse(playUri)).toUri(Intent.URI_INTENT_SCHEME),
        )
        artUri?.let {
            put(TvContract.PreviewPrograms.COLUMN_POSTER_ART_URI, it)
            put(TvContract.PreviewPrograms.COLUMN_THUMBNAIL_URI, it)
            put(TvContract.PreviewPrograms.COLUMN_POSTER_ART_ASPECT_RATIO, TvContract.PreviewPrograms.ASPECT_RATIO_16_9)
            put(TvContract.PreviewPrograms.COLUMN_THUMBNAIL_ASPECT_RATIO, TvContract.PreviewPrograms.ASPECT_RATIO_16_9)
        }
    }

    /** The row header's app link: tapping it returns to the TV SL Free app. */
    private fun launchIntentUri(): String? =
        appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)
            ?.toUri(Intent.URI_INTENT_SCHEME)

    private inline fun <T> tryProvider(block: () -> T): T? = try {
        block()
    } catch (e: RuntimeException) {
        null
    }

    private companion object {
        const val KEY_CHANNEL_ID = "channel_id"
        val CHANNEL_PROJECTION = arrayOf(
            BaseColumns._ID,
            TvContract.Channels.COLUMN_TYPE,
            TvContract.BaseTvColumns.COLUMN_PACKAGE_NAME,
        )
    }
}
