package dev.madusha.sltv.core.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.core.content.IntentCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.drm.DefaultDrmSessionManagerProvider
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.session.MediaSession
import dev.madusha.sltv.BuildConfig
import dev.madusha.sltv.core.data.LiveLink
import dev.madusha.sltv.core.player.DeviceTier
import dev.madusha.sltv.core.prefs.StreamQuality
import dev.madusha.sltv.platform.PlatformProfile
import java.util.Locale
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

data class AudioOption(
    val label: String,
    val selected: Boolean,
    val group: TrackGroup,
    val index: Int,
    val language: String? = null,
)

/** A text/caption track menu entry. [group] is null for the "Off" entry. */
data class TextOption(
    val label: String,
    val selected: Boolean,
    val group: TrackGroup? = null,
    val index: Int = 0,
    val language: String? = null,
)

/** Now-playing metadata for the MediaSession (Assistant, Bluetooth displays): programme, channel, logo. */
data class NowPlaying(val title: String, val channel: String? = null, val artUri: String? = null)

/** A media button mapped onto the player action it drives. */
enum class MediaKeyAction { PLAY, PAUSE, PLAY_PAUSE, NEXT, PREVIOUS, REWIND, FAST_FORWARD }

@OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
class PlayerController(
    context: Context,
    httpClient: OkHttpClient,
    tier: DeviceTier,
    passthrough: Boolean,
    /** MediaSession id: the app and the TV input session can be alive in the same process. */
    sessionId: String = "free-tv-player",
) {
    private val appContext = context.applicationContext
    var onReady: (() -> Unit)? = null
    var onError: ((PlaybackException) -> Unit)? = null
    var onStalled: (() -> Unit)? = null
    var onFirstFrame: (() -> Unit)? = null
    var onAudioOptions: ((List<AudioOption>) -> Unit)? = null
    var onTextOptions: ((List<TextOption>) -> Unit)? = null
    var onVideoAspect: ((Float) -> Unit)? = null
    /** Media buttons from the Assistant, a headset or the remote: the ViewModel maps them to its actions. */
    var onMediaKey: ((MediaKeyAction) -> Unit)? = null
    var nowPlaying: NowPlaying? = null
    private val maxHeightCap = if (tier == DeviceTier.LOW) minOf(720, PlatformProfile.MAX_VIDEO_HEIGHT) else PlatformProfile.MAX_VIDEO_HEIGHT

    private val userAgent = "FreeTV/${BuildConfig.VERSION_NAME}"
    private val bitratePrefs = appContext.getSharedPreferences("player", Context.MODE_PRIVATE)
    private val bandwidthMeter = DefaultBandwidthMeter.Builder(context).apply {
        bitratePrefs.getLong("bitrate", 0L).takeIf { it > 0 }?.let { setInitialBitrateEstimate(it) }
    }.build()

    private companion object {
        const val STALL_TIMEOUT_MS = 20_000L
    }
    private val httpFactory = OkHttpDataSource.Factory(httpClient).setUserAgent(userAgent)

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                stopWatchdog()
                onReady?.invoke()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            stopWatchdog()
            onError?.invoke(error)
        }

        override fun onRenderedFirstFrame() {
            onFirstFrame?.invoke()
        }

        override fun onVideoSizeChanged(size: VideoSize) {
            if (size.width > 0 && size.height > 0) onVideoAspect?.invoke(size.width * size.pixelWidthHeightRatio / size.height)
        }

        override fun onTracksChanged(tracks: Tracks) {
            onAudioOptions?.invoke(audioOptions(tracks))
            onTextOptions?.invoke(textOptions(tracks))
        }
    }

    // ExoPlayer retries recoverable load errors silently forever (observed: unreachable CDN =
    // black screen with zero feedback). This loop surfaces it: no READY within the window → stall.
    private val watchdogScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main
    )
    private var watchdog: kotlinx.coroutines.Job? = null

    /** Arms the stall timer; called on every prepare. */
    fun armWatchdog() {
        watchdog?.cancel()
        val armedAt = android.os.SystemClock.elapsedRealtime()
        watchdog = watchdogScope.launch {
            while (isActive) {
                delay(2_000)
                val waiting = player.playbackState == Player.STATE_BUFFERING || player.playbackState == Player.STATE_IDLE
                if (!waiting) continue
                if (android.os.SystemClock.elapsedRealtime() - armedAt > STALL_TIMEOUT_MS) {
                    stopWatchdog()
                    onStalled?.invoke()
                    return@launch
                }
            }
        }
    }

    fun stopWatchdog() {
        watchdog?.cancel()
        watchdog = null
    }

    val player: ExoPlayer = run {
        val low = tier == DeviceTier.LOW
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                if (low) minOf(2_500, PlatformProfile.MIN_BUFFER_MS) else PlatformProfile.MIN_BUFFER_MS,
                if (low) minOf(8_000, PlatformProfile.MAX_BUFFER_MS) else PlatformProfile.MAX_BUFFER_MS,
                PlatformProfile.START_BUFFER_MS,
                PlatformProfile.REBUFFER_MS,
            )
            .setTargetBufferBytes(if (low) 6 * 1024 * 1024 else 20 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()

        ExoPlayer.Builder(context, AudioRenderersFactory(context, passthrough).setEnableDecoderFallback(true))
            .setBandwidthMeter(bandwidthMeter)
            .setLoadControl(loadControl)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                /* handleAudioFocus = */ true,
            )
            .build()
            .also { it.addListener(listener) }
    }
    // The session is the app's only consumer of media buttons (Assistant, headset, Bluetooth);
    // PlayerScreen keeps owning the D-pad map, so the two never act on the same key.
    private val sessionCallback = object : MediaSession.Callback {
        override fun onMediaButtonEvent(session: MediaSession, controller: MediaSession.ControllerInfo, intent: Intent): Boolean {
            val event = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java) ?: return false
            val action = mediaKeyAction(event.keyCode) ?: return false
            val handler = onMediaKey ?: return false
            if (event.action == KeyEvent.ACTION_UP) return true // handled on the way down
            if (event.repeatCount == 0) handler(action)
            return true
        }
    }
    private val mediaSession = MediaSession.Builder(appContext, player)
        .setId(sessionId)
        .setCallback(sessionCallback)
        .build()

    fun play(link: LiveLink, quality: StreamQuality) {
        applyQuality(quality)

        val drmHeaders = buildMap {
            put("User-Agent", userAgent)
            if (!link.authToken.isNullOrBlank()) {
                put("Authorization", "Bearer ${link.authToken}")
                put("X-User-Token", link.authToken)
            }
        }

        val meta = nowPlaying
        val item = MediaItem.Builder()
            .setUri(link.streamUrl)
            .setMimeType(link.mimeType ?: MimeTypes.APPLICATION_MPD)
            .setMediaMetadata(
                // The session shows this to the Assistant and to media buttons: programme, channel, logo.
                MediaMetadata.Builder()
                    .setTitle(meta?.title ?: "TV SL Free")
                    .setArtist(meta?.channel)
                    .setArtworkUri(meta?.artUri?.takeIf { it.isNotBlank() }?.let(Uri::parse))
                    .setIsPlayable(true)
                    .build(),
            )
            .apply {
                if (link.licenseUrl != null) {
                    setDrmConfiguration(
                        MediaItem.DrmConfiguration.Builder(C.WIDEVINE_UUID)
                            .setLicenseUri(link.licenseUrl)
                            .setLicenseRequestHeaders(drmHeaders)
                            .setMultiSession(false)
                            .setForceDefaultLicenseUri(true)
                            .build()
                    )
                }
            }
            .build()

        val drmProvider = DefaultDrmSessionManagerProvider().apply {
            setDrmHttpDataSourceFactory(httpFactory)
        }

        val isHls = link.mimeType == MimeTypes.APPLICATION_M3U8 || link.streamUrl.contains(".m3u8", ignoreCase = true)
        val mediaSource = if (isHls) {
            HlsMediaSource.Factory(httpFactory).createMediaSource(item) // PEO free channels: clear HLS, no DRM
        } else {
            DashMediaSource.Factory(httpFactory)
                .setDrmSessionManagerProvider(drmProvider)
                .createMediaSource(item)
        }

        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .build()

        player.setMediaSource(mediaSource)
        player.prepare()
        player.playWhenReady = true
    }

    fun applyQuality(q: StreamQuality) {
        val dm = appContext.resources.displayMetrics
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setMaxVideoSize(q.maxWidth, minOf(q.maxHeight, maxHeightCap))
            .setMaxVideoBitrate(q.maxBitrate)
            .setViewportSize(dm.widthPixels, dm.heightPixels, true)
            .build()
    }

    fun preferAudio(language: String?) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguage(language)
            .build()
    }

    fun selectAudio(option: AudioOption) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(option.group, option.index))
            .build()
    }

    /** [TextOption.group] null = "Off" (text tracks disabled). */
    fun selectText(option: TextOption) {
        val params = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT)
        val group = option.group
        if (group == null) {
            params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            // The override pins this exact track; the language preference keeps captions on the next zap.
            params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setSelectTextByDefault(true)
                .setPreferredTextLanguage(option.language)
                .setOverrideForType(TrackSelectionOverride(group, option.index))
        }
        player.trackSelectionParameters = params.build()
    }

    fun restartLive() {
        player.seekToDefaultPosition()
        player.prepare()
    }

    /** Playback speed (0.5x–4x). Live streams at the live edge ignore >1x. */
    fun setPlaybackSpeed(speed: Float) {
        player.playbackParameters = player.playbackParameters.withSpeed(speed.coerceIn(0.5f, 4f))
    }

    /** Relative seek inside the current window (works for the live DVR window and for VOD). */
    fun seekBy(deltaMs: Long) {
        val dur = player.duration
        var target = player.currentPosition + deltaMs
        target = if (dur != C.TIME_UNSET) target.coerceIn(0, dur) else target.coerceAtLeast(0)
        player.seekTo(target)
    }

    /**
     * Seek to a wall-clock instant (e.g. the start of the current programme) inside a live DVR window.
     * ExoPlayer positions are window-relative, NOT epoch millis — the old code seeked to epoch ms.
     * Returns false if the window doesn't reach that far back.
     */
    fun seekToEpoch(epochMs: Long): Boolean {
        val tl = player.currentTimeline
        if (tl.isEmpty) return false
        val w = tl.getWindow(player.currentMediaItemIndex, Timeline.Window())
        if (w.windowStartTimeMs == C.TIME_UNSET) return false
        val pos = epochMs - w.windowStartTimeMs
        if (pos < 0) return false
        player.seekTo(pos)
        return true
    }

    fun togglePause() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun pause() = player.pause()
    fun resume() = player.play()
    fun stopPlayback() {
        stopWatchdog()
        player.stop()
    }

    class Snapshot(val positionMs: Long, val durationMs: Long, val liveOffsetMs: Long, val playing: Boolean)

    /** Main-thread only. liveOffsetMs = -1 when the stream isn't live. */
    fun snapshot(): Snapshot {
        val dur = player.duration
        val off = player.currentLiveOffset
        return Snapshot(
            positionMs = player.currentPosition.coerceAtLeast(0),
            durationMs = if (dur == C.TIME_UNSET) 0 else dur,
            liveOffsetMs = if (off == C.TIME_UNSET) -1 else off,
            playing = player.isPlaying,
        )
    }

    /** Length of the seekable live window in ms (how far back a live stream can be rewound), or -1 if not live / unknown. */
    fun liveWindowMs(): Long {
        val tl = player.currentTimeline
        if (tl.isEmpty) return -1
        val w = tl.getWindow(player.currentMediaItemIndex, Timeline.Window())
        return if (w.isLive() && w.durationMs != C.TIME_UNSET) w.durationMs else -1
    }

    fun release() {
        stopWatchdog()
        watchdogScope.cancel()
        bandwidthMeter.bitrateEstimate.takeIf { it > 0 }?.let {
            bitratePrefs.edit().putLong("bitrate", it * 4 / 5).apply()
        }
        mediaSession.release()
        player.removeListener(listener)
        player.release()
    }

    private fun audioOptions(tracks: Tracks): List<AudioOption> = buildList {
        val labels = mutableSetOf<String>()
        tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.isSupported }.forEach { g ->
            for (i in 0 until g.length) {
                val f = g.getTrackFormat(i)
                val label = f.label
                    ?: f.language?.let { Locale.forLanguageTag(it).displayLanguage.takeIf { l -> l.isNotBlank() } }
                    ?: "Audio ${size + 1}"
                add(AudioOption(uniqueLabel(labels, label), g.isTrackSelected(i), g.mediaTrackGroup, i, f.language))
            }
        }
    }
}

/**
 * Passthrough is a property of the audio sink, not of track selection: with [passthrough] on the
 * sink advertises the HDMI sink's capabilities, so AC3/E-AC3/DTS bitstream to a receiver that
 * supports them and everything else stays PCM. With it off the stock PCM sink is kept, so devices
 * without passthrough support play exactly as before.
 */
@OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
private class AudioRenderersFactory(context: Context, private val passthrough: Boolean) :
    DefaultRenderersFactory(context) {
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink? {
        if (!passthrough) return super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)
        return DefaultAudioSink.Builder(context)
            .setAudioCapabilities(AudioCapabilities.getCapabilities(context))
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioOutputPlaybackParameters(enableAudioTrackPlaybackParams)
            .build()
    }
}

/** Text-track menu entries: "Off" first, then every supported text track. Labels are unique so duplicate tracks stay distinguishable. */
internal fun textOptions(tracks: Tracks): List<TextOption> = buildList {
    val groups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.isSupported }
    val anySelected = groups.any { g -> (0 until g.length).any { g.isTrackSelected(it) } }
    val labels = mutableSetOf("Off")
    add(TextOption("Off", selected = !anySelected))
    groups.forEach { g ->
        for (i in 0 until g.length) {
            val f = g.getTrackFormat(i)
            val base = f.label
                ?: f.language?.let { Locale.forLanguageTag(it).displayLanguage.takeIf { l -> l.isNotBlank() } }
                ?: "Subtitles"
            add(TextOption(uniqueLabel(labels, base), g.isTrackSelected(i), g.mediaTrackGroup, i, f.language))
        }
    }
}

/**
 * Media-button key codes → actions, for the MediaSession callback. D-pad and Enter keys are
 * deliberately absent: PlayerScreen owns those, and a key owned by both dispatchers acts twice.
 */
internal fun mediaKeyAction(keyCode: Int): MediaKeyAction? = when (keyCode) {
    KeyEvent.KEYCODE_MEDIA_PLAY -> MediaKeyAction.PLAY
    KeyEvent.KEYCODE_MEDIA_PAUSE -> MediaKeyAction.PAUSE
    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> MediaKeyAction.PLAY_PAUSE
    KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_CHANNEL_UP -> MediaKeyAction.NEXT
    KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_CHANNEL_DOWN -> MediaKeyAction.PREVIOUS
    KeyEvent.KEYCODE_MEDIA_REWIND -> MediaKeyAction.REWIND
    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> MediaKeyAction.FAST_FORWARD
    else -> null
}

private fun uniqueLabel(used: MutableSet<String>, base: String): String {
    var label = base
    var n = 2
    while (!used.add(label)) {
        label = "$base ($n)"
        n++
    }
    return label
}
