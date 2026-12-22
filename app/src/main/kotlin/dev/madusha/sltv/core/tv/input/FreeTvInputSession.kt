package dev.madusha.sltv.core.tv.input

import android.media.tv.TvContentRating
import android.media.tv.TvInputManager
import android.media.tv.TvInputService
import android.net.Uri
import android.os.Build
import android.util.Log
import android.view.KeyEvent
import android.view.Surface
import androidx.media3.common.C
import dev.madusha.sltv.App
import dev.madusha.sltv.BuildConfig
import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.LiveLink
import dev.madusha.sltv.core.parental.BlockReason
import dev.madusha.sltv.core.player.DeviceTier
import dev.madusha.sltv.core.player.NowPlaying
import dev.madusha.sltv.core.player.PlayerController
import dev.madusha.sltv.core.player.RetryPolicy
import dev.madusha.sltv.core.util.catching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One Live-tab playback session: maps the tuned TvContract channel back to the provider channel,
 * plays its live link with the app's [PlayerController] and renders into the surface the TV app
 * provides. Media keys and channel up/down are forwarded; timeshift and recording are deliberately
 * not implemented (there is nothing to record, and the stream decides how far it can be rewound).
 */
class FreeTvInputSession(service: FreeTvInputService) : TvInputService.Session(service) {
    private val app = service.applicationContext as App
    private val c = app.container
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var player: PlayerController? = null
    private var surface: Surface? = null
    private var channel: Channel? = null

    /** Set only while a tune is actually playing; cleared on error or stop so the same channel re-tunes. */
    private var tunedUri: Uri? = null
    private var captionsEnabled = false
    private var tuneJob: Job? = null

    init {
        // The system draws the channel banner and info; this input has no overlay of its own.
        setOverlayViewEnabled(false)
    }

    override fun onTune(channelUri: Uri): Boolean {
        if (channelUri == tunedUri) return true
        tuneJob?.cancel()
        tuneJob = scope.launch {
            val channelId = c.tvInputSync.channelIdFor(channelUri)
            val lineup = withTimeoutOrNull(LINEUP_TIMEOUT_MS) { c.channels.channels.filterNotNull().first() }.orEmpty()
            val target = channelId?.let { id -> lineup.firstOrNull { it.id == id } }
            if (target == null) {
                notifyVideoUnavailable(TvInputManager.VIDEO_UNAVAILABLE_REASON_UNKNOWN)
                return@launch
            }
            play(target, channelUri, retune = false)
        }
        return true
    }

    override fun onSetSurface(surface: Surface?): Boolean {
        this.surface = surface
        player?.player?.setVideoSurface(surface)
        return true
    }

    override fun onSetStreamVolume(volume: Float) {
        player?.player?.volume = volume
    }

    override fun onSetCaptionEnabled(enabled: Boolean) {
        captionsEnabled = enabled
        applyCaptions()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val pc = player
        if (pc != null && keyCode in HANDLED_KEYS) {
            when (keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY -> pc.resume()
                KeyEvent.KEYCODE_MEDIA_PAUSE -> pc.pause()
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> pc.togglePause()
                KeyEvent.KEYCODE_MEDIA_STOP -> pc.stopPlayback()
                KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_NEXT -> zap(+1)
                KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> zap(-1)
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        if (player != null && keyCode in HANDLED_KEYS) true else super.onKeyUp(keyCode, event)

    /** The TV app went away (or lost the tuner): hold playback instead of decoding to nobody. */
    override fun onStopPlayback(reason: Int) {
        tunedUri = null
        player?.pause()
    }

    override fun onResumePlayback() {
        player?.resume()
    }

    override fun onRelease() {
        tuneJob?.cancel()
        scope.cancel()
        player?.release()
        player = null
        surface = null
        channel = null
        tunedUri = null
    }

    // ---- playback ------------------------------------------------------------------------------

    private suspend fun play(target: Channel, channelUri: Uri, retune: Boolean) {
        channel = target
        val block = parentalBlock(target)
        if (block != null) {
            // The system Live tab must not bypass the app's PIN/channel locks. The TV app owns the
            // PIN dialog; the session only refuses the content and reports why.
            player?.stopPlayback()
            tunedUri = null
            notifyContentBlocked(TvContentRating.UNRATED)
            c.diagnostics.note("parental", "Live tab blocked ${target.name}: $block")
            if (BuildConfig.DEBUG) Log.w(TAG, "Parental lock, not playing channel ${target.id}: $block")
            return
        }
        notifyContentAllowed()
        notifyVideoUnavailable(TvInputManager.VIDEO_UNAVAILABLE_REASON_TUNING)
        val link = fetchLink(target)
        if (link == null) {
            notifyVideoUnavailable(TvInputManager.VIDEO_UNAVAILABLE_REASON_UNKNOWN)
            return
        }
        val settings = c.settings.current()
        val pc = ensurePlayer(settings.audioPassthrough)
        pc.nowPlaying = NowPlaying(title = target.name, channel = target.name, artUri = target.logoUrl)
        pc.armWatchdog()
        pc.play(link, settings.quality)
        tunedUri = channelUri
        notifyChannel(channelUri, retune)
    }

    /** Why the Live tab must not play [target], or null: the same PIN state and channel locks as the player. */
    private suspend fun parentalBlock(target: Channel): BlockReason? {
        val state = c.parental.state.first()
        // The input session has no EPG entry: channel locks are the part that can be checked here.
        return c.parental.blockReason(state, target, null, emptyMap())
    }

    /**
     * `notifyTuned` is API 33+; on older TV apps the retune notification is the only way to report
     * a tune, and it is still the right one when the session itself changed the channel.
     */
    private fun notifyChannel(channelUri: Uri, retune: Boolean) {
        if (retune || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            notifyChannelRetuned(channelUri)
        } else {
            notifyTuned(channelUri)
        }
    }

    /** The link is signed and short-lived: first try the cached one, then ask the provider again. */
    private suspend fun fetchLink(target: Channel): LiveLink? {
        repeat(RetryPolicy.LINK_ATTEMPTS) { attempt ->
            catching { c.channels.liveLink(target, allowCached = attempt == 0) }.onSuccess { return it }
            if (attempt < RetryPolicy.LINK_ATTEMPTS - 1) delay(RetryPolicy.linkBackoffMs(attempt))
        }
        return null
    }

    private fun ensurePlayer(passthrough: Boolean): PlayerController = player ?: PlayerController(
        app,
        c.baseHttp,
        DeviceTier.of(app),
        passthrough = passthrough,
        // The app's own player may be alive in the same process: the media session ids must differ.
        sessionId = "free-tv-input",
    ).also { pc ->
        pc.onReady = { notifyVideoAvailable() }
        pc.onError = {
            tunedUri = null
            notifyVideoUnavailable(TvInputManager.VIDEO_UNAVAILABLE_REASON_UNKNOWN)
        }
        pc.onStalled = {
            tunedUri = null
            notifyVideoUnavailable(TvInputManager.VIDEO_UNAVAILABLE_REASON_WEAK_SIGNAL)
        }
        pc.player.setVideoSurface(surface)
        player = pc
        applyCaptions()
    }

    /** The TV app owns captions for this input: enable or disable the text track type. */
    private fun applyCaptions() {
        val p = player?.player ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !captionsEnabled)
            .build()
    }

    /** Channel up/down inside the session: retune to the lineup neighbour and tell the TV app. */
    private fun zap(delta: Int) {
        val current = channel ?: return
        val next = c.channels.neighbor(current.id, delta) ?: return
        tuneJob?.cancel()
        tuneJob = scope.launch {
            val uri = c.tvInputSync.channelUri(next.id) ?: return@launch
            play(next, uri, retune = true)
        }
    }

    private companion object {
        const val TAG = "FreeTvInput"
        val HANDLED_KEYS = setOf(
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_HEADSETHOOK,
            KeyEvent.KEYCODE_MEDIA_STOP,
            KeyEvent.KEYCODE_MEDIA_NEXT,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            KeyEvent.KEYCODE_CHANNEL_UP,
            KeyEvent.KEYCODE_CHANNEL_DOWN,
        )
        const val LINEUP_TIMEOUT_MS = 10_000L
    }
}
