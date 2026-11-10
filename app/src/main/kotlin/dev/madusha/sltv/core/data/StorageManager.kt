package dev.madusha.sltv.core.data

import android.content.Context
import coil3.SingletonImageLoader
import dev.madusha.sltv.core.db.AppDatabase
import dev.madusha.sltv.core.prefs.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cache


data class StorageUsage(val httpBytes: Long, val imageBytes: Long) {
    val totalBytes get() = httpBytes + imageBytes
}

/** Settings → Storage (§7.4): size + "Clear cache". Never touches favourites, PIN, device id or tokens. */
class StorageManager(
    private val context: Context,
    private val httpCache: Cache,
    private val db: AppDatabase,
    private val settings: SettingsRepository,
) {
    suspend fun usage(): StorageUsage = withContext(Dispatchers.IO) {
        StorageUsage(
            httpBytes = runCatching { httpCache.size() }.getOrDefault(0L),
            imageBytes = runCatching { SingletonImageLoader.get(context).diskCache?.size ?: 0L }.getOrDefault(0L),
        )
    }

    /** HTTP cache + Coil memory/disk + EPG rows + age ratings. */
    suspend fun clearCaches() = withContext(Dispatchers.IO) {
        runCatching { httpCache.evictAll() }
        SingletonImageLoader.get(context).let {
            it.memoryCache?.clear()
            it.diskCache?.clear()
        }
        db.epgDao().clear()
        db.ageRatingDao().clear()
        settings.setAgeRatingsAt(0)
    }

    /** Per-account API responses must not outlive the session. */
    suspend fun clearHttpOnly() = withContext(Dispatchers.IO) { runCatching { httpCache.evictAll() } }
}
