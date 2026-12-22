package dev.madusha.sltv.core.tv.input

import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentValues
import android.content.ComponentName
import android.content.Context
import android.media.tv.TvContract
import android.net.Uri
import android.os.Build
import android.provider.BaseColumns
import dev.madusha.sltv.AppContainer
import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.EpgEntry
import dev.madusha.sltv.core.util.catching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Best-effort publisher of the current provider lineup and guide into the system TV database
 * (`TvContract.Channels` / `TvContract.Programs`) for [FreeTvInputService]. The Live tab, the EPG and
 * the TV app read these rows; the data itself comes from ChannelSource/EpgSource only.
 *
 * Like [dev.madusha.sltv.core.provider.PreviewChannelsPublisher], every provider call catches
 * RuntimeException and runs off the main thread - a box without the TV provider must keep working.
 *
 * Channels are matched by their stable key in `COLUMN_SERVICE_ID` ([TvInputMapping.channelKey]), so a
 * resync updates rows in place instead of duplicating them.
 */
class TvInputSync(context: Context, private val container: AppContainer) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("tv_input", Context.MODE_PRIVATE)
    private val lock = Mutex()

    /**
     * The input's id exactly as the framework builds it: [android.content.ComponentName.flattenToShortString]
     * (`package/.ServiceClass`), see `TvInputInfo.generateInputId` in AOSP.
     */
    val inputId: String = ComponentName(appContext, FreeTvInputService::class.java).flattenToShortString()

    /** Set by the setup activity: without it nothing is written to the system TV database. */
    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_ENABLED, value).apply()
        }

    /**
     * Writes the current lineup (and, at most every [REFRESH_MS], its guide) into TvContract.
     * [force] also refreshes the guide from the source first - the setup activity uses it.
     * Returns the number of channels published, or null when the lineup never arrived / the write failed.
     */
    suspend fun sync(force: Boolean = false): Int? = withContext(Dispatchers.IO) {
        lock.withLock { catching { write(force) }.getOrNull() }
    }

    /** Removes this input's channels and programs (the user turned the Live tab row off). */
    suspend fun clear() = withContext(Dispatchers.IO) {
        lock.withLock {
            enabled = false
            clearRows()
            Unit
        }
    }

    /** The system channel row of one lineup channel, for zapping from a session. */
    suspend fun channelUri(channelId: Long): Uri? = withContext(Dispatchers.IO) {
        tryProvider {
            appContext.contentResolver.query(
                TvContract.Channels.CONTENT_URI,
                arrayOf(BaseColumns._ID),
                channelSelection(),
                arrayOf(inputId, channelId.toString()),
                null,
            )?.use { cursor -> if (cursor.moveToFirst()) TvContract.buildChannelUri(cursor.getLong(0)) else null }
        }
    }

    /** The lineup channel behind a tuned channel row (the key [sync] stored in COLUMN_SERVICE_ID). */
    suspend fun channelIdFor(channelUri: Uri): Long? = withContext(Dispatchers.IO) {
        tryProvider {
            appContext.contentResolver.query(
                channelUri,
                arrayOf(TvContract.Channels.COLUMN_SERVICE_ID),
                null,
                null,
                null,
            )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0)?.toLongOrNull() else null }
        }
    }

    // ---- writing -------------------------------------------------------------------------------

    private suspend fun write(force: Boolean): Int? {
        // A sync queued just before the user turned the input off must not re-add rows.
        if (!enabled) return null
        val lineup = withTimeoutOrNull(LINEUP_TIMEOUT_MS) {
            container.channels.channels.filterNotNull().first()
        } ?: return null
        if (lineup.isEmpty()) {
            clearRows()
            return 0
        }
        if (force) {
            // The user asked for channels in the Live tab: give the guide a bounded chance to load.
            withTimeoutOrNull(GUIDE_FETCH_TIMEOUT_MS) {
                container.epg.ensure(lineup.map { it.id }, lineup.map { it.id }, force = false)
            }
        }
        val now = System.currentTimeMillis()
        val resolver = appContext.contentResolver
        // A failed query must abort: treating it as "no rows" would re-insert every channel and
        // leave permanent duplicates that later syncs (matching by key) never delete.
        val existing = channelRows(resolver) ?: return null
        val wanted = lineup.mapTo(HashSet()) { TvInputMapping.channelKey(it) }
        existing.filterKeys { it !in wanted }.values.forEach { rowId ->
            tryProvider { resolver.delete(TvContract.buildChannelUri(rowId), null, null) }
        }

        var created = false
        val published = ArrayList<Pair<Channel, Long>>(lineup.size)
        lineup.forEachIndexed { index, channel ->
            val values = channelValues(channel, index)
            var rowId = existing[TvInputMapping.channelKey(channel)]?.let { id ->
                val updated = tryProvider { resolver.update(TvContract.buildChannelUri(id), values, null, null) } ?: 0
                if (updated > 0) {
                    id
                } else {
                    // Row vanished (provider reset / app data restored): drop the stale id, then recreate.
                    tryProvider { resolver.delete(TvContract.buildChannelUri(id), null, null) }
                    null
                }
            }
            if (rowId == null) {
                val insertedId = tryProvider { resolver.insert(TvContract.Channels.CONTENT_URI, values) }
                    ?.lastPathSegment?.toLongOrNull()
                rowId = insertedId
                if (insertedId != null) {
                    created = true
                    // COLUMN_BROWSABLE is provider-owned: the row is made visible by requestChannelBrowsable.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        tryProvider { TvContract.requestChannelBrowsable(appContext, insertedId) }
                    }
                }
            }
            if (rowId != null) published += channel to rowId
        }
        if (published.isEmpty()) return 0

        // The guide is a snapshot: rewriting every channel's programmes on each lineup change is
        // wasteful, so they are refreshed at most every REFRESH_MS - or now, for a new channel or a
        // forced setup sync.
        val rewritePrograms = force || created || now - prefs.getLong(KEY_PROGRAMS_AT, 0) >= REFRESH_MS
        if (rewritePrograms) {
            val guide = catching {
                container.epg.window(
                    lineup.map { it.id },
                    now - TvInputMapping.GUIDE_PAST_MS,
                    now + TvInputMapping.GUIDE_AHEAD_MS,
                )
            }.getOrNull()
            if (guide != null) {
                published.forEach { (channel, rowId) -> writePrograms(resolver, rowId, channel, guide, now) }
                prefs.edit().putLong(KEY_PROGRAMS_AT, now).apply()
            }
        }
        return published.size
    }

    private fun clearRows() {
        tryProvider { appContext.contentResolver.delete(channelsUri(), inputSelection(), arrayOf(inputId)) }
        prefs.edit().remove(KEY_PROGRAMS_AT).apply()
    }

    /** Existing channel rows of this input, keyed by the stable service id; null when the query failed. */
    private fun channelRows(resolver: ContentResolver): Map<String, Long>? = tryProvider {
        resolver.query(
            TvContract.Channels.CONTENT_URI,
            arrayOf(BaseColumns._ID, TvContract.Channels.COLUMN_SERVICE_ID),
            inputSelection(),
            arrayOf(inputId),
            null,
        )?.use { cursor ->
            buildMap {
                while (cursor.moveToNext()) {
                    val key = cursor.getString(1)?.takeIf { it.isNotBlank() && it != "0" } ?: continue
                    put(key, cursor.getLong(0))
                }
            }
        }
    }

    /** Replaces one channel's guide rows atomically (delete + inserts in one batch). */
    private fun writePrograms(
        resolver: ContentResolver,
        channelRowId: Long,
        channel: Channel,
        guide: List<EpgEntry>,
        now: Long,
    ) {
        val programs = TvInputMapping.programs(
            channel.id,
            guide,
            now - TvInputMapping.GUIDE_PAST_MS,
            now + TvInputMapping.GUIDE_AHEAD_MS,
        )
        val ops = ArrayList<ContentProviderOperation>(programs.size + 1)
        ops += ContentProviderOperation.newDelete(TvContract.buildProgramsUriForChannel(channelRowId)).build()
        programs.forEach { program ->
            ops += ContentProviderOperation.newInsert(TvContract.Programs.CONTENT_URI)
                .withValues(programValues(channelRowId, program))
                .build()
        }
        tryProvider { resolver.applyBatch(TvContract.AUTHORITY, ops) }
    }

    private fun channelValues(channel: Channel, index: Int): ContentValues = ContentValues().apply {
        put(TvContract.Channels.COLUMN_INPUT_ID, inputId)
        put(TvContract.Channels.COLUMN_TYPE, TvContract.Channels.TYPE_OTHER)
        put(TvContract.Channels.COLUMN_SERVICE_TYPE, TvContract.Channels.SERVICE_TYPE_AUDIO_VIDEO)
        put(TvContract.Channels.COLUMN_SERVICE_ID, TvInputMapping.channelKey(channel))
        put(TvContract.Channels.COLUMN_DISPLAY_NAME, channel.name)
        put(TvContract.Channels.COLUMN_DISPLAY_NUMBER, TvInputMapping.channelNumber(channel, index))
        // COLUMN_BROWSABLE is provider-owned: writing it throws SecurityException on Android 14.
    }

    private fun programValues(channelRowId: Long, program: TvProgram): ContentValues = ContentValues().apply {
        put(TvContract.Programs.COLUMN_CHANNEL_ID, channelRowId)
        put(TvContract.Programs.COLUMN_TITLE, program.title)
        put(TvContract.Programs.COLUMN_START_TIME_UTC_MILLIS, program.startMs)
        put(TvContract.Programs.COLUMN_END_TIME_UTC_MILLIS, program.endMs)
        program.description?.let { put(TvContract.Programs.COLUMN_SHORT_DESCRIPTION, it) }
    }

    // ---- helpers -------------------------------------------------------------------------------

    private fun channelsUri(): Uri = TvContract.Channels.CONTENT_URI

    private fun inputSelection(): String = "${TvContract.Channels.COLUMN_INPUT_ID}=?"

    private fun channelSelection(): String =
        "${TvContract.Channels.COLUMN_INPUT_ID}=? AND ${TvContract.Channels.COLUMN_SERVICE_ID}=?"

    private inline fun <T> tryProvider(block: () -> T): T? = try {
        block()
    } catch (e: RuntimeException) {
        null
    }

    companion object {
        /** Guide/programme refresh period while the app runs. */
        const val REFRESH_MS = 30 * 60 * 1000L
        private const val LINEUP_TIMEOUT_MS = 10_000L
        private const val GUIDE_FETCH_TIMEOUT_MS = 30_000L
        private const val KEY_ENABLED = "enabled"
        private const val KEY_PROGRAMS_AT = "programs_at"
    }
}
