package dev.madusha.sltv.core.prefs

import android.content.Context
import androidx.annotation.StringRes
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.madusha.sltv.R
import dev.madusha.sltv.ui.theme.ThemePreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map


private val Context.settingsStore by preferencesDataStore(name = "settings")
private val K_QUALITY = stringPreferencesKey("quality")
private val K_LAST = longPreferencesKey("last_channel")
private val K_RESUME = booleanPreferencesKey("resume_last")
private val K_REFRESHED = longPreferencesKey("channels_refreshed_at")
private val K_AGE_AT = longPreferencesKey("age_ratings_at")
private val K_LAST_TAB = stringPreferencesKey("last_tab")
private val K_SIGNED_IN = booleanPreferencesKey("signed_in_hint")
private val K_WATCH_NEXT = booleanPreferencesKey("watch_next")
private val K_AUDIO_PASSTHROUGH = booleanPreferencesKey("audio_passthrough")
private val K_THEME = stringPreferencesKey("theme")

/** Video caps applied through Media3 track selection (no extra stream variants needed). */
enum class StreamQuality(@StringRes val labelRes: Int, val maxWidth: Int, val maxHeight: Int, val maxBitrate: Int) {
    AUTO(R.string.quality_auto, Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE),
    FHD(R.string.quality_fhd, 1920, 1080, 8_000_000),
    HD(R.string.quality_hd, 1280, 720, 4_000_000),
    DATA_SAVER(R.string.quality_data_saver, 854, 480, 1_500_000),
}

/**
 * NON-SENSITIVE cold-start hint: whether the active account was signed in and which Home tab was last open.
 * It lives in the plain settings store on purpose - it is only a guess shown while the real session is
 * decrypted, and it must never hold tokens or anything else from the auth store.
 */
data class StartupHint(val signedIn: Boolean, val lastTab: String?)

data class UserSettings(
    val quality: StreamQuality = StreamQuality.AUTO,
    val lastChannelId: Long? = null,
    val resumeLastChannel: Boolean = true,
    val channelsRefreshedAt: Long = 0,
    val ageRatingsAt: Long = 0,
    val lastTab: String? = null,
    val signedInHint: Boolean? = null,
    /** Publish viewing activity and the TV SL Free preview row to the TV launcher. */
    val watchNextEnabled: Boolean = true,
    /** Bitstream AC3/E-AC3/DTS to an HDMI AV receiver; off keeps the PCM sink. */
    val audioPassthrough: Boolean = false,
    /** Colour preset chosen in Settings; applies immediately. */
    val theme: ThemePreset = ThemePreset.AUBERGINE,
) {
    /** The route hint, or null when nothing was recorded yet (first run, or an install upgraded from before it existed). */
    val startupHint: StartupHint? get() = signedInHint?.let { StartupHint(it, lastTab) }
}

class SettingsRepository(private val context: Context) {
    val settings: Flow<UserSettings> = context.settingsStore.data.map { p ->
        UserSettings(
            quality = StreamQuality.entries.firstOrNull { it.name == p[K_QUALITY] } ?: StreamQuality.AUTO,
            lastChannelId = p[K_LAST],
            resumeLastChannel = p[K_RESUME] ?: true,
            channelsRefreshedAt = p[K_REFRESHED] ?: 0,
            ageRatingsAt = p[K_AGE_AT] ?: 0,
            lastTab = p[K_LAST_TAB],
            signedInHint = p[K_SIGNED_IN],
            watchNextEnabled = p[K_WATCH_NEXT] ?: true,
            audioPassthrough = p[K_AUDIO_PASSTHROUGH] ?: false,
            theme = ThemePreset.entries.firstOrNull { it.name == p[K_THEME] } ?: ThemePreset.AUBERGINE,
        )
    }

    suspend fun current(): UserSettings = settings.first()
    suspend fun setQuality(q: StreamQuality) = context.settingsStore.edit { it[K_QUALITY] = q.name }
    suspend fun setLastChannel(id: Long) = context.settingsStore.edit { it[K_LAST] = id }
    suspend fun setResumeLast(on: Boolean) = context.settingsStore.edit { it[K_RESUME] = on }
    suspend fun setChannelsRefreshedAt(ms: Long) = context.settingsStore.edit { it[K_REFRESHED] = ms }
    suspend fun setAgeRatingsAt(ms: Long) = context.settingsStore.edit { it[K_AGE_AT] = ms }
    suspend fun setLastTab(tab: String) = context.settingsStore.edit { it[K_LAST_TAB] = tab }
    suspend fun setSignedInHint(signedIn: Boolean) = context.settingsStore.edit { it[K_SIGNED_IN] = signedIn }
    suspend fun setWatchNextEnabled(on: Boolean) = context.settingsStore.edit { it[K_WATCH_NEXT] = on }
    suspend fun setAudioPassthrough(on: Boolean) = context.settingsStore.edit { it[K_AUDIO_PASSTHROUGH] = on }
    suspend fun setTheme(theme: ThemePreset) = context.settingsStore.edit { it[K_THEME] = theme.name }
}
