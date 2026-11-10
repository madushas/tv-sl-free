package dev.madusha.sltv.core.player

import android.content.Context

/** Remote number-key entry ("1", "12", "123", "1234", then the oldest digit scrolls off). */
object NumberEntry {
    const val MAX_DIGITS = 4

    fun append(current: String?, digit: Int): String = ((current ?: "") + digit).takeLast(MAX_DIGITS)
    fun toChannelNumber(entry: String): Int? = entry.toIntOrNull()
}

/** Retry timing and limits for stream links and playback errors. */
object RetryPolicy {
    const val LINK_ATTEMPTS = 3
    const val MAX_PLAYBACK_RETRIES = 3

    fun linkBackoffMs(attempt: Int): Long = 800L * (attempt + 1)
    fun playbackBackoffMs(retry: Int): Long = 700L * retry
    fun exhausted(playbackRetries: Int): Boolean = playbackRetries > MAX_PLAYBACK_RETRIES
}

/** Remembers the selected audio language per channel across launches. */
class AudioLanguagePrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("audio_language", Context.MODE_PRIVATE)

    fun get(channelId: Long): String? = prefs.getString("c$channelId", null)
    fun set(channelId: Long, language: String) = prefs.edit().putString("c$channelId", language).apply()
}
