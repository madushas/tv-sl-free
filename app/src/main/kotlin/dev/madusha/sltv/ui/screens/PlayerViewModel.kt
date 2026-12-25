package dev.madusha.sltv.ui.screens

import dev.madusha.sltv.core.data.zapStack
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlayer
import dev.madusha.sltv.AppContainer
import dev.madusha.sltv.R
import dev.madusha.sltv.core.data.favouriteNine
import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.EpgEntry
import dev.madusha.sltv.core.data.StreamUnavailableException
import dev.madusha.sltv.core.data.replayable
import dev.madusha.sltv.core.parental.BlockReason
import dev.madusha.sltv.core.parental.ParentalState
import dev.madusha.sltv.core.parental.VerifyResult
import dev.madusha.sltv.core.player.AudioOption
import dev.madusha.sltv.core.player.AudioLanguagePrefs
import dev.madusha.sltv.core.player.DeviceTier
import dev.madusha.sltv.core.player.MediaKeyAction
import dev.madusha.sltv.core.player.NowPlaying
import dev.madusha.sltv.core.player.NumberEntry
import dev.madusha.sltv.core.player.PlayerController
import dev.madusha.sltv.core.player.RetryPolicy
import dev.madusha.sltv.core.player.SleepSteps
import dev.madusha.sltv.core.player.SpeedSteps
import dev.madusha.sltv.core.player.StreamHeartbeat
import dev.madusha.sltv.core.player.TextOption
import dev.madusha.sltv.core.prefs.StreamQuality
import dev.madusha.sltv.core.provider.WatchNextItem
import dev.madusha.sltv.core.provider.watchNextPublishAllowed
import dev.madusha.sltv.core.util.catching
import dev.madusha.sltv.core.util.ticker
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull


enum class Panel { None, Favourites, Channels, Menu }

sealed interface PlayMode {
    data object Live : PlayMode
    /** Playing a finished programme from the archive (§3): VOD semantics, no live edge. */
    data class CatchUp(val entry: EpgEntry) : PlayMode
}

data class PlayerState(
    val channel: Channel? = null,
    val mode: PlayMode = PlayMode.Live,
    val now: EpgEntry? = null,
    val next: EpgEntry? = null,
    /** Channels around the one just zapped to (two each side), shown briefly as a flip strip. */
    val flip: List<Channel> = emptyList(),
    val overlay: Boolean = true,
    val expanded: Boolean = false,
    val numberEntry: String? = null,
    val notice: String? = null,
    val loading: Boolean = true,
    val error: String? = null,
    val panel: Panel = Panel.None,
    val quality: StreamQuality = StreamQuality.AUTO,
    val audio: List<AudioOption> = emptyList(),
    /** "Off" first, then the stream's text tracks; empty until the stream reports its tracks. */
    val text: List<TextOption> = emptyList(),
    val aspect: Float = 16f / 9f,
    val playbackSpeed: Float = 1f,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    /** Live only: how far behind the live edge (ms); 0 when at the edge. */
    val behindLiveMs: Long = 0,
    val paused: Boolean = false,
    /** Non-null = playback is held behind the parental PIN. */
    val gate: BlockReason? = null,
    val pinError: String? = null,
    val pinBusy: Boolean = false,
    val favoriteIds: Set<Long> = emptySet(),
    val favoritesOnly: Boolean = false,
    val sleepMinutes: Int = 0,
    val sleepFired: Boolean = false,
    /** Options panel: this channel's replayable past programmes, newest first (loaded when the panel opens). */
    val past: List<EpgEntry> = emptyList(),
) {
    val isLive get() = mode is PlayMode.Live
    val canWatchFromStart get() = isLive && channel?.timeshiftable == true && now?.showId != null
    /** A text track (not "Off") is selected: the banner shows the CC badge. */
    val captionsOn get() = text.any { it.selected && it.group != null }
}

/**
 * Owns the zapping logic: debounced tuning, last-channel toggle, number entry, link re-fetch +
 * bounded retries, live-window recovery, catch-up playback, and the parental PIN gate.
 * Activity-scoped; the screen calls start()/leave() and forwards lifecycle (release decoders on stop).
 */
class PlayerViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val _player = MutableStateFlow<ExoPlayer?>(null)
    val player: StateFlow<ExoPlayer?> = _player.asStateFlow()

    val channelList: StateFlow<List<Channel>?> = c.channels.channels
    val airing = c.airingNow

    private var controller: PlayerController? = null
    private var current: Channel? = null
    /** The channel id last passed to [start], so Retry can restart tuning if no channel resolved yet. */
    private var startedChannelId: Long? = null
    private var previous: Channel? = null
    private var tuneJob: Job? = null
    private var epgJob: Job? = null
    private var prefetchJob: Job? = null
    private var overlayJob: Job? = null
    private var numberJob: Job? = null
    private var progressJob: Job? = null
    private val heartbeat = StreamHeartbeat(viewModelScope) { c.channels.heartbeat(it) }
    private var zapStartedAtMs = 0L
    private var zapPlayAtMs = 0L
    private var zapReadyAtMs = 0L
    private var firstFrame = CompletableDeferred<Unit>()
    private var sleepJob: Job? = null
    private var flipJob: Job? = null
    private val audioPrefs = AudioLanguagePrefs(c.app)
    private var playbackRetries = 0
    private var quality = StreamQuality.AUTO
    private var playbackSpeed = 1f
    private var parentalState = ParentalState()
    private var ratings: Map<Long, Int> = emptyMap()

    /** Null until the stored setting loads; [watchNextPublishAllowed] keeps the opt-out fail-closed. */
    private var watchNextEnabled: Boolean? = null

    /** Read when the player is created; the controller is released when the player screen closes. */
    private var audioPassthrough = false

    init {
        viewModelScope.launch {
            c.settings.settings.map { it.quality }.distinctUntilChanged().collect { q ->
                quality = q
                _state.update { it.copy(quality = q) }
                controller?.applyQuality(q)
            }
        }
        viewModelScope.launch {
            c.settings.settings.map { it.watchNextEnabled }.distinctUntilChanged().collect { watchNextEnabled = it }
        }
        viewModelScope.launch {
            c.settings.settings.map { it.audioPassthrough }.distinctUntilChanged().collect { audioPassthrough = it }
        }
        viewModelScope.launch { c.favorites.ids.collect { ids -> _state.update { it.copy(favoriteIds = ids) } } }
        viewModelScope.launch {
            c.parental.state.collect { st ->
                parentalState = st
                ratings = c.parental.ratingMap()
                recheckGate()
            }
        }
        if (c.provider.hasAgeRatings) viewModelScope.launch { c.parental.refreshAgeRatings() }
    }

    // ---- lifecycle ---------------------------------------------------------------------------

    /** [catchupStartMs] non-null opens straight into that catch-up programme (from the Guide). */
    fun start(channelId: Long, catchupStartMs: Long? = null) {
        startedChannelId = channelId
        if (current?.id == channelId && controller != null) {
            val st = _state.value
            val alreadyPlaying = if (catchupStartMs == null) {
                st.isLive
            } else {
                (st.mode as? PlayMode.CatchUp)?.entry?.startMs == catchupStartMs
            }
            if (alreadyPlaying) return
        }
        // With resume-last-channel the app opens straight here, so Home may never run its own refresh.
        viewModelScope.launch { c.channels.refreshIfStale() }
        viewModelScope.launch {
            val list = c.channels.channels.filterNotNull().first()
            val channel = list.firstOrNull { it.id == channelId } ?: list.firstOrNull()
            if (channel == null) {
                _state.update { it.copy(loading = false, error = c.app.getString(R.string.player_no_channels)) }
                return@launch
            }
            ensurePlayer()
            val entry = catchupStartMs?.let { c.epg.byKey(channel.id, it) }
            if (entry != null) playCatchup(channel, entry) else tune(channel)
        }
    }

    /** Activity went to the background: save Watch Next progress, then free the codec/DRM session. */
    fun onHostStop() {
        publishWatchNext()
        releasePlayer()
    }

    fun onHostStart() {
        val ch = current ?: return
        if (controller == null) {
            ensurePlayer()
            val mode = _state.value.mode
            if (mode is PlayMode.CatchUp) playCatchup(ch, mode.entry) else tune(ch, remember = false)
        }
    }

    /** Leaving the player screen entirely — also re-locks every PIN-unlocked channel (§6). */
    fun leave() {
        publishWatchNext()
        sleepJob?.cancel()
        releasePlayer()
        c.parental.relockAll()
        current = null
        previous = null
        _state.value = PlayerState(quality = quality, favoriteIds = _state.value.favoriteIds)
    }

    private fun ensurePlayer() {
        if (controller != null) return
        controller = PlayerController(c.app, c.baseHttp, DeviceTier.of(c.app), passthrough = audioPassthrough).also { pc ->
            pc.onReady = {
                playbackRetries = 0
                if (zapStartedAtMs != 0L) {
                    val now = android.os.SystemClock.elapsedRealtime()
                    c.diagnostics.recordZap(now - zapStartedAtMs)
                    if (zapPlayAtMs != 0L) {
                        c.diagnostics.recordZapPhases(linkMs = zapPlayAtMs - zapStartedAtMs, loadMs = now - zapPlayAtMs)
                        zapReadyAtMs = now
                    }
                    zapStartedAtMs = 0L
                    zapPlayAtMs = 0L
                    noteLiveWindow()
                }
                _state.update { it.copy(loading = false, error = null) }
                if (_state.value.isLive) prefetchNeighbours()
            }
            pc.onFirstFrame = {
                firstFrame.complete(Unit)
                if (zapReadyAtMs != 0L) {
                    c.diagnostics.recordFirstFrame(android.os.SystemClock.elapsedRealtime() - zapReadyAtMs)
                    zapReadyAtMs = 0L
                }
            }
            pc.onError = ::onPlaybackError
            pc.onStalled = {
                _state.update {
                    it.copy(
                        loading = false,
                        error = if (c.provider.networkFenced) c.app.getString(R.string.player_stalled_fenced)
                        else c.app.getString(R.string.player_stalled),
                    )
                }
            }
            pc.onVideoAspect = { a -> _state.update { it.copy(aspect = a) } }
            pc.onAudioOptions = { opts -> _state.update { it.copy(audio = opts) } }
            pc.onTextOptions = { opts -> _state.update { it.copy(text = opts) } }
            pc.onMediaKey = ::onMediaKey
        }
        _player.value = controller?.player
        progressJob?.cancel()
        progressJob = viewModelScope.launch {
            ticker(500).collect {
                val st = _state.value
                // Only do work (and recompose) when the banner shows the numbers. It stays up while paused,
                // so the paused flag is still kept fresh; hidden overlays read the next tick when they open.
                if (!st.overlay) return@collect
                val snap = controller?.snapshot() ?: return@collect
                val behind = if (snap.liveOffsetMs > LIVE_EDGE_SLACK_MS) snap.liveOffsetMs - LIVE_EDGE_SLACK_MS else 0L
                _state.update {
                    // Live shows no clock, so don't change position every tick (that recomposed the banner twice a second).
                    // Behind-live is bucketed to 5 s for the same reason.
                    it.copy(
                        positionMs = if (it.isLive) 0 else snap.positionMs,
                        durationMs = if (it.isLive) 0 else snap.durationMs,
                        behindLiveMs = behind / 5_000 * 5_000,
                        paused = !snap.playing && !it.loading,
                    )
                }
            }
        }
    }

    private fun releasePlayer() {
        heartbeat.stop()
        tuneJob?.cancel()
        epgJob?.cancel()
        prefetchJob?.cancel()
        progressJob?.cancel()
        controller?.release()
        controller = null
        _player.value = null
    }

    // ---- zapping -----------------------------------------------------------------------------

    fun zap(delta: Int) {
        val next = c.channels.neighbor(current?.id, delta) ?: return
        tune(next)
        showFlip(next)
    }

    /** The channels UP and DOWN would reach from [centre]; hides itself after a few seconds. */
    private fun showFlip(centre: Channel) {
        val stack = zapStack(c.channels.channels.value.orEmpty(), centre.id)
        if (stack.isEmpty()) return
        _state.update { it.copy(flip = stack) }
        flipJob?.cancel()
        flipJob = viewModelScope.launch {
            delay(4_000L)
            _state.update { it.copy(flip = emptyList()) }
        }
    }

    fun toggleLast() {
        previous?.let { tune(it) }
    }

    fun tuneTo(channel: Channel) {
        closePanel()
        if (channel.id != current?.id || !_state.value.isLive) tune(channel) else showOverlay()
    }

    fun retry() {
        val ch = current
        if (ch == null) {
            // The first start can fail before any channel resolved (lineup not loaded yet): try that start again.
            startedChannelId?.let { start(it) }
            return
        }
        playbackRetries = 0
        val mode = _state.value.mode
        if (mode is PlayMode.CatchUp) playCatchup(ch, mode.entry) else tune(ch, remember = false)
    }

    private fun tune(channel: Channel, remember: Boolean = true) {
        zapStartedAtMs = if (remember) android.os.SystemClock.elapsedRealtime() else 0L
        tuneJob?.cancel()
        prefetchJob?.cancel() // links warmed for the previous channel are useless now
        heartbeat.stop()
        if (remember) current?.takeIf { it.id != channel.id }?.let { previous = it }
        current = channel
        _state.update {
            it.copy(
                channel = channel, mode = PlayMode.Live, now = null, next = null, past = emptyList(), loading = true,
                error = null, expanded = false, gate = null, pinError = null, positionMs = 0, durationMs = 0, behindLiveMs = 0,
            )
        }
        showOverlay()
        firstFrame = CompletableDeferred()
        observeEpg(channel)
        tuneJob = viewModelScope.launch {
            delay(ZAP_DEBOUNCE_MS) // rapid Channel-Up presses collapse into one network round-trip
            c.settings.setLastChannel(channel.id)
            if (gateIfBlocked(channel, null)) return@launch
            publishWatchNext()
            playWithRetry(channel)
        }
    }

    private suspend fun playWithRetry(channel: Channel) {
        var lastError: Throwable? = null
        repeat(RetryPolicy.LINK_ATTEMPTS) { attempt ->
            val link = catching { c.channels.liveLink(channel, allowCached = attempt == 0 && playbackRetries == 0) }
            if (link.isSuccess) {
                val l = link.getOrThrow()
                controller?.nowPlaying = NowPlaying(
                    title = _state.value.now?.title ?: channel.name,
                    channel = channel.name,
                    artUri = channel.logoUrl,
                )
                controller?.preferAudio(audioPrefs.get(channel.id))
                controller?.armWatchdog()
                if (zapStartedAtMs != 0L) zapPlayAtMs = android.os.SystemClock.elapsedRealtime()
                controller?.play(l, quality)
                heartbeat.start(l.limitToken)
                return
            }
            val err = link.exceptionOrNull()
            lastError = err
            if (err is StreamUnavailableException) {
                fail(err.message)
                return
            }
            delay(RetryPolicy.linkBackoffMs(attempt))
        }
        fail(c.app.getString(R.string.player_start_failed, lastError?.message ?: c.app.getString(R.string.player_unknown_error)))
    }

    /** Diagnostics: how far back this live stream can be rewound, and how far behind live playback started. */
    private fun noteLiveWindow() {
        val pc = controller ?: return
        if (!_state.value.isLive) return
        val window = pc.liveWindowMs()
        if (window < 0) return
        val behind = pc.snapshot().liveOffsetMs
        c.diagnostics.note(
            "live-window",
            "${current?.name}: rewind window ${window / 1000} s" + if (behind >= 0) " · started ${behind / 1000} s behind live" else "",
        )
    }

    private fun fail(message: String?) {
        _state.update { it.copy(loading = false, error = message ?: c.app.getString(R.string.player_playback_failed)) }
    }

    // ---- catch-up (§3) -----------------------------------------------------------------------

    /** "Watch from the start": resolve the current programme's show id and play it from the archive. */
    fun watchFromStart() {
        val ch = current ?: return
        val now = _state.value.now ?: return
        closePanel()
        playCatchup(ch, now)
    }

    fun playCatchup(channel: Channel, entry: EpgEntry) {
        if (entry.showId == null && entry.replayUrl == null) {
            notice(c.app.getString(R.string.player_cant_replay))
            return
        }
        tuneJob?.cancel()
        current = channel
        _state.update {
            it.copy(
                channel = channel, mode = PlayMode.CatchUp(entry), now = entry, next = null, loading = true, error = null,
                expanded = false, gate = null, pinError = null, positionMs = 0, durationMs = entry.endMs - entry.startMs,
            )
        }
        showOverlay()
        epgJob?.cancel()
        tuneJob = viewModelScope.launch {
            if (gateIfBlocked(channel, entry)) return@launch
            publishWatchNext()
            val link = catching { c.channels.catchupLink(channel, entry) }
            link.onSuccess {
                controller?.nowPlaying = NowPlaying(title = entry.title, channel = channel.name, artUri = channel.logoUrl)
                controller?.armWatchdog()
                controller?.play(it, quality)
                heartbeat.start(it.limitToken)
            }.onFailure { e -> fail((e as? StreamUnavailableException)?.message ?: c.app.getString(R.string.player_catchup_failed, e.message)) }
        }
    }

    /** Leave catch-up and go back to the live stream of the same channel. */
    fun backToLive() {
        closePanel()
        current?.let { tune(it, remember = false) }
    }

    // ---- parental gate (§6) ------------------------------------------------------------------

    /** Returns true when playback must be held. */
    private suspend fun gateIfBlocked(channel: Channel, entry: EpgEntry?): Boolean {
        val reason = c.parental.blockReason(parentalState, channel, entry ?: _state.value.now, ratings)
        if (reason != null) {
            controller?.stopPlayback()
            _state.update { it.copy(gate = reason, loading = false, pinError = null) }
            return true
        }
        return false
    }

    /** Settings changed or the current programme's rating just arrived (shows/info). */
    private fun recheckGate() {
        val ch = current ?: return
        if (_state.value.gate != null) return
        val reason = c.parental.blockReason(parentalState, ch, _state.value.now, ratings) ?: return
        controller?.stopPlayback()
        _state.update { it.copy(gate = reason, loading = false, pinError = null) }
    }

    fun submitPin(pin: String) {
        val ch = current ?: return
        if (_state.value.pinBusy) return
        viewModelScope.launch {
            _state.update { it.copy(pinBusy = true, pinError = null) }
            when (val r = c.parental.verify(pin)) {
                VerifyResult.Ok -> {
                    c.parental.unlockForSession(ch.id)
                    _state.update { it.copy(gate = null, pinBusy = false) }
                    retry()
                }
                is VerifyResult.Wrong -> _state.update {
                    it.copy(pinBusy = false, pinError = c.app.getString(if (r.attemptsLeft == 1) R.string.pin_wrong_attempt else R.string.pin_wrong_attempts, r.attemptsLeft))
                }
                is VerifyResult.LockedOut -> _state.update {
                    it.copy(pinBusy = false, pinError = c.app.getString(R.string.player_too_many_attempts, ((r.untilMs - System.currentTimeMillis()) / 60_000 + 1)))
                }
            }
        }
    }

    // ---- playback errors ---------------------------------------------------------------------

    private fun onPlaybackError(e: PlaybackException) {
        val channel = current ?: return
        if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            controller?.restartLive()
            return
        }
        // Stream health: count live-playback failures per channel (catch-up errors are not the channel's fault).
        if (_state.value.isLive) viewModelScope.launch { c.health.recordFailure(channel.id) }
        // Expired pre-signed URL, licence hiccup, network blip: fetch a FRESH link and re-prepare.
        if (RetryPolicy.exhausted(++playbackRetries)) {
            _state.update { it.copy(loading = false, error = describePlaybackError(c, e)) }
            return
        }
        _state.update { it.copy(loading = true) }
        tuneJob?.cancel()
        tuneJob = viewModelScope.launch {
            delay(RetryPolicy.playbackBackoffMs(playbackRetries))
            val mode = _state.value.mode
            if (mode is PlayMode.CatchUp) {
                val link = catching { c.channels.catchupLink(channel, mode.entry) }
                link.onSuccess { controller?.play(it, quality) }.onFailure { fail(it.message) }
            } else {
                playWithRetry(channel)
            }
        }
    }

    /** After the picture is up, warm the next/previous channel's link (1 RTT saved on the next zap). */
    private fun prefetchNeighbours() {
        val id = current?.id ?: return
        val targets = listOfNotNull(c.channels.neighbor(id, +1), c.channels.neighbor(id, -1)).distinctBy { it.id }.filter { it.id != id }
        prefetchJob?.cancel() // rapid zapping must not stack requests that compete with the zap that matters
        prefetchJob = viewModelScope.launch { c.channels.prefetch(targets) }
    }

    // ---- guide data --------------------------------------------------------------------------

    private fun observeEpg(channel: Channel) {
        epgJob?.cancel()
        epgJob = viewModelScope.launch {
            launch {
                // Network for the guide waits until the picture is up (or 5 s, e.g. if the first frame never comes):
                // it must not compete with the manifest/segment requests of the zap itself.
                withTimeoutOrNull(EPG_AFTER_FRAME_TIMEOUT_MS) { firstFrame.await() }
                val lineup = c.channels.lineupIds
                c.epg.ensureOne(lineup, channel.id)
                c.epg.ensureInfoSoon(listOf(channel.id), hoursAhead = 2) // description/rating/image for now + next
            }
            combine(c.epg.upcoming(channel.id), ticker(30_000)) { shows, now ->
                shows.firstOrNull { it.isLive(now) } to shows.firstOrNull { it.startMs > now }
            }.collect { (live, next) ->
                if (_state.value.isLive) {
                    val previous = _state.value.now
                    _state.update { it.copy(now = live, next = next) }
                    recheckGate()
                    if (live?.title != previous?.title || live?.description != previous?.description) publishWatchNext()
                }
            }
        }
    }

    // ---- Watch Next --------------------------------------------------------------------------

    /** Publishes the current channel/programme and, for catch-up, the latest player position. */
    private fun publishWatchNext() {
        if (!watchNextPublishAllowed(watchNextEnabled)) return
        val ch = current ?: return
        val st = _state.value
        if (st.gate != null) return
        val live = st.mode is PlayMode.Live
        val entry = when (val mode = st.mode) {
            PlayMode.Live -> st.now
            is PlayMode.CatchUp -> mode.entry
        }
        val snap = controller?.snapshot()
        val position = if (live) 0L else snap?.positionMs ?: st.positionMs
        val duration = if (live) {
            0L
        } else {
            snap?.durationMs?.takeIf { it > 0L }
                ?: st.durationMs.takeIf { it > 0L }
                ?: entry?.let { (it.endMs - it.startMs).coerceAtLeast(0L) }
                ?: 0L
        }
        c.watchNext.publish(
            WatchNextItem(
                channelId = ch.id,
                channelName = ch.name,
                live = live,
                epgTitle = entry?.title,
                epgDescription = entry?.description,
                programmeStartMs = entry?.startMs,
                programmeEndMs = entry?.endMs,
                catchupStartMs = (st.mode as? PlayMode.CatchUp)?.entry?.startMs,
                positionMs = position,
                durationMs = duration,
                logoUrl = ch.logoUrl,
                nowMs = System.currentTimeMillis(),
            ),
        )
    }

    // ---- number entry ------------------------------------------------------------------------

    fun digit(d: Int) {
        val entry = NumberEntry.append(_state.value.numberEntry, d)
        _state.update { it.copy(numberEntry = entry, overlay = true) }
        numberJob?.cancel()
        numberJob = viewModelScope.launch {
            delay(NUMBER_COMMIT_MS)
            val target = NumberEntry.toChannelNumber(entry)?.let { c.channels.byNumber(it) }
            _state.update { it.copy(numberEntry = null) }
            if (target != null) tune(target) else notice(c.app.getString(R.string.player_no_channel, entry))
        }
    }

    // ---- overlay / panels --------------------------------------------------------------------

    fun showOverlay() {
        _state.update { it.copy(overlay = true) }
        overlayJob?.cancel()
        overlayJob = viewModelScope.launch {
            delay(OVERLAY_MS)
            val s = _state.value
            if (s.panel == Panel.None && s.numberEntry == null && !s.paused) {
                _state.update { it.copy(overlay = false, expanded = false) }
            }
        }
    }

    /** OK/Select. Live: banner, then details. Catch-up: pause/resume. */
    fun onSelect() {
        if (!_state.value.isLive) {
            controller?.togglePause()
            showOverlay()
            publishWatchNext()
        } else if (!_state.value.overlay) {
            showOverlay()
        } else {
            toggleExpanded()
        }
    }

    /** Media buttons / Assistant: the same actions as the remote's media keys. */
    fun onMediaKey(action: MediaKeyAction) {
        when (action) {
            MediaKeyAction.PLAY -> { controller?.resume(); showOverlay() }
            MediaKeyAction.PAUSE -> { controller?.pause(); showOverlay() }
            MediaKeyAction.PLAY_PAUSE -> { controller?.togglePause(); showOverlay() }
            MediaKeyAction.NEXT -> zap(+1)
            MediaKeyAction.PREVIOUS -> zap(-1)
            MediaKeyAction.REWIND -> seekBy(-30_000)
            MediaKeyAction.FAST_FORWARD -> seekBy(30_000)
        }
    }

    fun toggleExpanded() {
        _state.update { it.copy(expanded = !it.expanded, overlay = true) }
        showOverlay()
    }

    /** OK while watching: the favourites screen. In catch-up OK stays pause/resume. */
    fun onOk() {
        if (!_state.value.isLive) return onSelect()
        overlayJob?.cancel()
        _state.update { it.copy(panel = Panel.Favourites, overlay = false, expanded = false) }
        val ids = favouriteNine(c.channels.channels.value.orEmpty(), _state.value.favoriteIds).map { it.id }
        viewModelScope.launch { c.epg.ensure(c.channels.lineupIds, ids, force = false) }
    }

    /** Picking the channel already playing shows its programme details, so OK, OK = "what is this?". */
    fun pickFavourite(channel: Channel) {
        val same = channel.id == current?.id && _state.value.isLive
        tuneTo(channel)
        if (same) _state.update { it.copy(expanded = true) }
    }

    fun openAllChannels() {
        _state.update { it.copy(favoritesOnly = false) }
        openChannels()
    }

    fun openChannels() = _state.update { it.copy(panel = Panel.Channels, overlay = false) }
    fun openMenu() {
        _state.update { it.copy(panel = Panel.Menu, overlay = false) }
        loadPast()
    }

    private var pastJob: Job? = null
    private fun loadPast() {
        val ch = current ?: return
        pastJob?.cancel()
        pastJob = viewModelScope.launch {
            val list = catching { c.epg.replayable(ch, c.channels.lineupIds, limit = 12) }.getOrDefault(emptyList())
            if (current?.id == ch.id) _state.update { it.copy(past = list) }
        }
    }

    fun playPast(entry: EpgEntry) {
        val ch = current ?: return
        closePanel()
        playCatchup(ch, entry)
    }
    fun closePanel() = _state.update { it.copy(panel = Panel.None) }
    fun toggleFavoritesOnly() = _state.update { it.copy(favoritesOnly = !it.favoritesOnly) }

    /** Returns true if Back was consumed here. */
    fun onBack(): Boolean {
        val s = _state.value
        return when {
            s.gate != null -> false // leaving the player is the way out of a PIN gate
            s.numberEntry != null -> { numberJob?.cancel(); _state.update { it.copy(numberEntry = null) }; true }
            s.panel != Panel.None -> { closePanel(); true }
            s.overlay && s.expanded -> { _state.update { it.copy(expanded = false) }; true }
            else -> false
        }
    }

    // ---- favourites (local, §5) --------------------------------------------------------------

    fun toggleFavorite(channel: Channel) {
        val fav = channel.id in _state.value.favoriteIds
        viewModelScope.launch { c.favorites.set(channel.id, !fav) }
        notice(c.app.getString(if (fav) R.string.live_removed_favourite else R.string.live_added_favourite))
    }

    // ---- menu actions ------------------------------------------------------------------------

    fun setQuality(q: StreamQuality) {
        viewModelScope.launch { c.settings.setQuality(q) }
    }

    fun selectAudio(option: AudioOption) {
        controller?.selectAudio(option)
        val id = current?.id
        val lang = option.language
        if (id != null && lang != null) audioPrefs.set(id, lang)
    }

    /** Captions pick from the menu; stays applied on the player for this session (also across zaps). */
    fun selectText(option: TextOption) {
        controller?.selectText(option)
    }

    /** Cycles Off -> 30 -> 60 -> 90 minutes and closes the player when it expires. */
    fun cycleSleepTimer() {
        val now = System.currentTimeMillis()
        val programmeEnd = _state.value.now?.endMs?.takeIf { it > now }
        var next = SleepSteps.next(_state.value.sleepMinutes)
        if (next == SleepSteps.UNTIL_PROGRAMME_END && programmeEnd == null) next = 0 // nothing to wait for: skip the step
        sleepJob?.cancel()
        _state.update { it.copy(sleepMinutes = next, sleepFired = false) }
        val waitMs = when {
            next == SleepSteps.UNTIL_PROGRAMME_END -> (programmeEnd ?: now) - now
            next > 0 -> next * 60_000L
            else -> null
        }
        if (waitMs != null) {
            sleepJob = viewModelScope.launch {
                delay(waitMs)
                controller?.stopPlayback()
                _state.update { it.copy(sleepFired = true) }
            }
        }
        notice(
            when (next) {
                0 -> c.app.getString(R.string.player_sleep_off)
                SleepSteps.UNTIL_PROGRAMME_END -> c.app.getString(R.string.player_sleep_when_ends)
                else -> c.app.getString(R.string.player_sleep_minutes, next)
            },
        )
    }

    /** Cycle playback speed: 1x → 1.5x → 2x → 4x → 0.5x → 1x. */
    fun cycleSpeed() {
        playbackSpeed = SpeedSteps.next(playbackSpeed)
        controller?.setPlaybackSpeed(playbackSpeed)
        _state.update { it.copy(playbackSpeed = playbackSpeed) }
    }

    fun seekBy(deltaMs: Long) {
        controller?.seekBy(deltaMs)
        notice(if (deltaMs > 0) c.app.getString(R.string.player_seek_forward, deltaMs / 1000) else c.app.getString(R.string.player_seek_back, -deltaMs / 1000))
        showOverlay()
    }

    /** Live DVR: jump back to the start of the current programme (window-relative seek). */
    fun rewindToProgrammeStart() {
        val now = _state.value.now ?: return
        closePanel()
        if (controller?.seekToEpoch(now.startMs) == true) notice(c.app.getString(R.string.player_start_of, now.title))
        else notice(c.app.getString(R.string.player_start_outside_window))
    }

    private fun notice(text: String) {
        _state.update { it.copy(notice = text) }
    }

    /** The notice has had its 3 s (see ToastHost). */
    fun dismissNotice() = _state.update { it.copy(notice = null) }

    override fun onCleared() {
        releasePlayer()
    }

    private companion object {
        const val ZAP_DEBOUNCE_MS = 150L
        const val EPG_AFTER_FRAME_TIMEOUT_MS = 5_000L
        const val NUMBER_COMMIT_MS = 1_500L
        const val OVERLAY_MS = 4_500L
        const val LIVE_EDGE_SLACK_MS = 20_000L
    }
}
