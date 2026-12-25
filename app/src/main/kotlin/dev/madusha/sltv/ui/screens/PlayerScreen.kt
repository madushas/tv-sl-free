package dev.madusha.sltv.ui.screens

import dev.madusha.sltv.ui.theme.Dimens
import dev.madusha.sltv.ui.theme.AppShape
import androidx.tv.material3.LocalContentColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.border
import dev.madusha.sltv.ui.components.AppListItem
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import dev.madusha.sltv.core.player.SleepSteps

import android.view.KeyEvent as AKey
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.PlayerView
import androidx.media3.common.util.UnstableApi
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import dev.madusha.sltv.R
import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.ImageUrls
import dev.madusha.sltv.core.data.NowInfo
import dev.madusha.sltv.core.parental.BlockReason
import dev.madusha.sltv.core.player.AudioOption
import dev.madusha.sltv.core.player.TextOption
import dev.madusha.sltv.core.prefs.StreamQuality
import dev.madusha.sltv.ui.LocalContainer
import dev.madusha.sltv.ui.appViewModel
import dev.madusha.sltv.ui.components.Badge
import dev.madusha.sltv.ui.components.ErrorRetry
import dev.madusha.sltv.ui.components.FilterChip
import dev.madusha.sltv.ui.components.OfflineBanner
import dev.madusha.sltv.ui.components.PinOverlay
import dev.madusha.sltv.ui.components.SettingsRow
import dev.madusha.sltv.ui.components.ThinProgress
import dev.madusha.sltv.ui.components.ToastHost
import dev.madusha.sltv.ui.components.requestFocusWithRetry
import dev.madusha.sltv.ui.theme.LocalAppPalette
import dev.madusha.sltv.ui.util.androidKeyCode
import dev.madusha.sltv.ui.util.clock
import dev.madusha.sltv.ui.util.dayTime
import dev.madusha.sltv.ui.util.fmtDuration
import kotlinx.coroutines.flow.StateFlow


/*
 * Remote map (Google TV remotes lack CH+/-, INFO, MENU, so everything is reachable by D-pad):
 *  LIVE      ▲▼ next/prev channel   ◀ channel list   ▶ options   OK favourites (OK again = details)   0-9 number
 *  CATCH-UP  ◀▶ seek 10 s   OK pause/resume   ▲ options   ▼ channel list
 *  Both      CH±, LAST, INFO, GUIDE, MENU, ⏯, ⏪, ⏩ when the remote has them
 */
@Composable
@OptIn(markerClass = [UnstableApi::class])
fun PlayerScreen(channelId: Long, catchupStartMs: Long?, inPip: Boolean, onAspect: (Float) -> Unit, onExit: () -> Unit) {
    val vm = appViewModel { PlayerViewModel(it) }
    val palette = LocalAppPalette.current
    val state by vm.state.collectAsStateWithLifecycle()
    val exo by vm.player.collectAsStateWithLifecycle()
    val online by LocalContainer.current.connectivity.online.collectAsStateWithLifecycle(initialValue = true)
    val rootFocus = remember { FocusRequester() }
    // OK acts on release, and only if the press started here: otherwise the release would click the
    // favourite tile that has just taken focus.
    var okPressed by remember { mutableStateOf(false) }

    LaunchedEffect(channelId, catchupStartMs) {
        vm.start(channelId, catchupStartMs)
        runCatching { rootFocus.requestFocus() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.onHostStart() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.onHostStop() }
    DisposableEffect(Unit) { onDispose { vm.leave() } }
    LaunchedEffect(state.panel, state.gate) {
        if (state.panel == Panel.None && state.gate == null) runCatching { rootFocus.requestFocus() }
    }
    BackHandler { if (!vm.onBack()) onExit() }
    // A TV switched on before the network is ready should recover without anyone finding "Retry".
    LaunchedEffect(online) { if (online && state.error != null) vm.retry() }
    LaunchedEffect(state.sleepFired) { if (state.sleepFired) onExit() }
    // The PiP window follows the video shape; this also runs while the activity is paused in PiP.
    LaunchedEffect(state.aspect) { onAspect(state.aspect) }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onKeyEvent { e ->
                val ok = e.androidKeyCode in OK_KEYS
                when {
                    ok && state.gate == null && state.panel == Panel.None && state.error == null -> {
                        if (e.type == KeyEventType.KeyDown) {
                            okPressed = true
                        } else if (e.type == KeyEventType.KeyUp && okPressed) {
                            okPressed = false
                            vm.onOk()
                        }
                        true
                    }
                    e.type != KeyEventType.KeyDown -> false
                    else -> handleKey(e.androidKeyCode, vm, state)
                }
            },
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    keepScreenOn = true
                    setKeepContentOnPlayerReset(true) // keep the last frame while zapping instead of flashing black
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                }
            },
            update = { it.player = exo },
            modifier = Modifier.fillMaxSize(),
        )

        // PiP is video only: overlays, panels and the PIN gate come back when the window expands.
        if (!inPip) {
            if (state.loading && state.error == null && state.gate == null) {
                Text(stringResource(R.string.player_loading), Modifier.align(Alignment.Center), color = Color.White.copy(alpha = 0.75f))
            }
            state.error?.let { ErrorRetry(it, onRetry = vm::retry) }
            if (!online) OfflineBanner(Modifier.align(Alignment.TopCenter))
            ToastHost(
                message = state.notice,
                onTimeout = vm::dismissNotice,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 32.dp),
            )
            state.numberEntry?.let {
                Text(
                    it,
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(horizontal = Dimens.SafeH, vertical = Dimens.SafeV)
                        .background(palette.scrim, AppShape)
                        .border(1.dp, MaterialTheme.colorScheme.border, AppShape)
                        .padding(horizontal = 24.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.displayLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            AnimatedVisibility(
                visible = state.overlay && state.error == null && state.gate == null,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(),
                exit = fadeOut(),
            ) { PlayerBanner(state) }

            AnimatedVisibility(
                visible = state.flip.isNotEmpty() && state.error == null && state.panel == Panel.None,
                modifier = Modifier.align(Alignment.TopEnd).padding(horizontal = Dimens.SafeH, vertical = Dimens.SafeV),
                enter = fadeIn(),
                exit = fadeOut(),
            ) { ZapStack(state.flip, vm.airing, state.channel?.id) }

            when (state.panel) {
                Panel.Favourites -> FavouritesPanel(
                    channelsFlow = vm.channelList,
                    airingFlow = vm.airing,
                    currentId = state.channel?.id,
                    favoriteIds = state.favoriteIds,
                    onPick = vm::pickFavourite,
                    onAllChannels = vm::openAllChannels,
                    onIdle = vm::closePanel,
                )
                Panel.Channels -> ChannelPanel(
                    channelsFlow = vm.channelList,
                    airingFlow = vm.airing,
                    currentId = state.channel?.id,
                    favoriteIds = state.favoriteIds,
                    favoritesOnly = state.favoritesOnly,
                    onPick = vm::tuneTo,
                    onToggleFavorite = vm::toggleFavorite,
                    onToggleFilter = vm::toggleFavoritesOnly,
                    modifier = Modifier.align(Alignment.CenterStart),
                )
                Panel.Menu -> MenuPanel(state, vm, Modifier.align(Alignment.CenterEnd))
                Panel.None -> Unit
            }

            state.gate?.let { reason ->
                PinOverlay(
                    title = stringResource(R.string.pin_required),
                    subtitle = when (reason) {
                        BlockReason.ChannelLocked -> stringResource(R.string.player_channel_locked, state.channel?.name ?: stringResource(R.string.player_this_channel))
                        is BlockReason.Rating -> stringResource(R.string.player_programme_rated, reason.minAge)
                    },
                    error = state.pinError,
                    busy = state.pinBusy,
                    onSubmit = vm::submitPin,
                    onCancel = onExit,
                )
            }
        }
    }
}

private fun handleKey(code: Int, vm: PlayerViewModel, s: PlayerState): Boolean {
    if (s.gate != null) return false // the PIN pad owns the keys
    val panelOpen = s.panel != Panel.None
    if (!panelOpen) digitOf(code)?.let { vm.digit(it); return true }
    when (code) {
        AKey.KEYCODE_MEDIA_PLAY_PAUSE, AKey.KEYCODE_MEDIA_PLAY, AKey.KEYCODE_MEDIA_PAUSE -> { vm.onSelect(); return true }
        AKey.KEYCODE_MEDIA_REWIND -> { vm.seekBy(-30_000); return true }
        AKey.KEYCODE_MEDIA_FAST_FORWARD -> { vm.seekBy(30_000); return true }
        AKey.KEYCODE_CHANNEL_UP -> { vm.zap(+1); return true }
        AKey.KEYCODE_CHANNEL_DOWN -> { vm.zap(-1); return true }
        AKey.KEYCODE_LAST_CHANNEL -> { vm.toggleLast(); return true }
        AKey.KEYCODE_INFO -> { vm.toggleExpanded(); return true }
        AKey.KEYCODE_MENU, AKey.KEYCODE_SETTINGS -> { vm.openMenu(); return true }
        AKey.KEYCODE_GUIDE -> { vm.openChannels(); return true }
    }
    // The options panel hangs off the right edge and is a plain vertical list, so Left = "back out of it" (Back works too).
    if (s.panel == Panel.Menu && code == AKey.KEYCODE_DPAD_LEFT) { vm.closePanel(); return true }
    if (panelOpen) return false // D-pad belongs to the open panel
    val live = s.isLive
    when (code) {
        AKey.KEYCODE_DPAD_UP -> if (live) vm.zap(+1) else vm.openMenu()
        AKey.KEYCODE_DPAD_DOWN -> if (live) vm.zap(-1) else vm.openChannels()
        AKey.KEYCODE_DPAD_LEFT -> if (live) vm.openChannels() else vm.seekBy(-10_000)
        AKey.KEYCODE_DPAD_RIGHT -> if (live) vm.openMenu() else vm.seekBy(10_000)
        else -> return false
    }
    return true
}

private val OK_KEYS = setOf(AKey.KEYCODE_DPAD_CENTER, AKey.KEYCODE_ENTER, AKey.KEYCODE_NUMPAD_ENTER)

private fun digitOf(code: Int): Int? = when (code) {
    in AKey.KEYCODE_0..AKey.KEYCODE_9 -> code - AKey.KEYCODE_0
    in AKey.KEYCODE_NUMPAD_0..AKey.KEYCODE_NUMPAD_9 -> code - AKey.KEYCODE_NUMPAD_0
    else -> null
}

// ---- banner ----------------------------------------------------------------------------------

@Composable
private fun PlayerBanner(s: PlayerState) {
    val scheme = MaterialTheme.colorScheme
    val palette = LocalAppPalette.current
    val t = System.currentTimeMillis()
    val now = s.now
    Column(Modifier.fillMaxWidth().background(palette.scrim)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(scheme.border))
        Row(
            Modifier.fillMaxWidth().padding(start = Dimens.SafeH, end = Dimens.SafeH, top = 16.dp, bottom = Dimens.SafeV),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            // Which channel: the number is readable from across the room, the logo is recognisable without reading.
            Column(Modifier.width(140.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                s.channel?.number?.let { Text(it.toString(), style = MaterialTheme.typography.displayLarge, color = scheme.primary) }
                s.channel?.logoUrl?.let {
                    AsyncImage(it, null, Modifier.width(120.dp).height(56.dp), contentScale = ContentScale.Fit)
                }
                Text(s.channel?.name.orEmpty(), style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    when (val m = s.mode) {
                        PlayMode.Live -> if (s.behindLiveMs > 0) Badge(stringResource(R.string.player_behind_live, fmtDuration(s.behindLiveMs)), palette.warn) else Badge(stringResource(R.string.badge_live))
                        is PlayMode.CatchUp -> Badge(stringResource(R.string.player_catchup_time, dayTime(m.entry.startMs)), palette.warn)
                    }
                    if (s.paused) Badge(stringResource(R.string.badge_paused), Color.White)
                    if (s.playbackSpeed != 1f) Badge("${s.playbackSpeed}x", Color.White)
                    if (s.captionsOn) Badge(stringResource(R.string.player_cc), Color.White)
                    Box(Modifier.weight(1f))
                    Text(clock(t), style = MaterialTheme.typography.headlineSmall, color = Color.White)
                }
                if (now != null) {
                    Text(now.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val fraction = when {
                        s.isLive -> now.progress(t)
                        s.durationMs > 0 -> s.positionMs.toFloat() / s.durationMs
                        else -> 0f
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (s.isLive) clock(now.startMs) else fmtDuration(s.positionMs), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                        ThinProgress(fraction, Modifier.weight(1f), color = palette.live, height = 6.dp)
                        Text(if (s.isLive) clock(now.endMs) else fmtDuration(s.durationMs), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                    }
                    if (s.expanded) {
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 6.dp)) {
                            now.imageId?.let { id ->
                                val context = LocalContext.current
                                val req = remember(id) { ImageRequest.Builder(context).data(ImageUrls.show(id)).size(278, 156).build() }
                                AsyncImage(req, now.title, Modifier.width(200.dp).height(112.dp), contentScale = ContentScale.Crop)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                now.subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Color.White) }
                                Text(
                                    now.description ?: if (now.infoLoaded) stringResource(R.string.player_no_description) else stringResource(R.string.common_loading_details),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 5,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                } else if (s.isLive) {
                    Text(stringResource(R.string.player_programme_info_loading), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                }
                s.next?.takeIf { s.isLive }?.let {
                    Text(stringResource(R.string.player_next, clock(it.startMs), it.title), style = MaterialTheme.typography.bodyMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    if (s.isLive) stringResource(R.string.player_controls_live) else stringResource(R.string.player_controls_catchup),
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ---- panels ----------------------------------------------------------------------------------

@Composable
private fun ChannelPanel(
    channelsFlow: StateFlow<List<Channel>?>,
    airingFlow: StateFlow<Map<Long, NowInfo>>,
    currentId: Long?,
    favoriteIds: Set<Long>,
    favoritesOnly: Boolean,
    onPick: (Channel) -> Unit,
    onToggleFavorite: (Channel) -> Unit,
    onToggleFilter: () -> Unit,
    modifier: Modifier,
) {
    // Collected only while the panel is open; the EPG observer does not run during plain playback.
    val palette = LocalAppPalette.current
    val channels = channelsFlow.collectAsStateWithLifecycle().value.orEmpty()
    val airing by airingFlow.collectAsStateWithLifecycle()
    val shown = if (favoritesOnly) channels.filter { it.id in favoriteIds } else channels
    val index = shown.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (index - 3).coerceAtLeast(0))
    val currentFocus = remember { FocusRequester() }
    LaunchedEffect(favoritesOnly) { currentFocus.requestFocusWithRetry() }
    val nowMs = System.currentTimeMillis()
    Column(modifier.width(460.dp).fillMaxHeight().background(palette.scrim)) {
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = Dimens.SafeV, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilterChip(stringResource(R.string.player_all), !favoritesOnly, { if (favoritesOnly) onToggleFilter() })
            FilterChip(stringResource(R.string.player_star_favourites), favoritesOnly, { if (!favoritesOnly) onToggleFilter() })
        }
        if (shown.isEmpty()) {
            Text(stringResource(R.string.player_no_favourites), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).focusRestorer(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            itemsIndexed(shown, key = { _, ch -> ch.id }, contentType = { _, _ -> "ch" }) { i, ch ->
                AppListItem(
                    selected = ch.id == currentId,
                    onClick = { onPick(ch) },
                    onLongClick = { onToggleFavorite(ch) },
                    leadingContent = {
                        Box(Modifier.width(72.dp).height(44.dp).background(MaterialTheme.colorScheme.surfaceVariant, AppShape), contentAlignment = Alignment.Center) {
                            if (ch.logoUrl != null) {
                                AsyncImage(ch.logoUrl, null, Modifier.fillMaxSize().padding(4.dp), contentScale = ContentScale.Fit)
                            } else {
                                Text(ch.name.take(3), color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    },
                    headlineContent = { Text(listOfNotNull(ch.number?.toString(), ch.name).joinToString("  "), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = airing[ch.id]?.let { n ->
                        {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(n.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                ThinProgress(n.progress(nowMs), Modifier.width(160.dp), color = LocalContentColor.current)
                            }
                        }
                    },
                    trailingContent = if (ch.id in favoriteIds) {
                        { Icon(Icons.Filled.Star, stringResource(R.string.cd_favourite)) }
                    } else null,
                    modifier = if (i == index) Modifier.focusRequester(currentFocus) else Modifier,
                )
            }
        }
    }
}

/** What UP and DOWN lead to, stacked the way the keys point. */
@Composable
private fun ZapStack(channels: List<Channel>, airingFlow: StateFlow<Map<Long, NowInfo>>, currentId: Long?) {
    // Collected only while the stack is visible.
    val airing by airingFlow.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme
    val palette = LocalAppPalette.current
    val currentAt = channels.indexOfFirst { it.id == currentId }
    Column(
        Modifier.width(320.dp).background(palette.scrim, AppShape).border(1.dp, scheme.border, AppShape),
    ) {
        channels.forEachIndexed { i, ch ->
            val current = i == currentAt
            val ink = if (current) scheme.onPrimary else Color.White
            Row(
                Modifier.fillMaxWidth().background(if (current) scheme.primary else Color.Transparent).padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (current) "●" else if (i < currentAt) "▲" else "▼", style = MaterialTheme.typography.labelLarge, color = ink)
                Column {
                    Text(listOfNotNull(ch.number?.toString(), ch.name).joinToString("  "), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge, color = ink)
                    Text(
                        airing[ch.id]?.title ?: stringResource(R.string.channel_on_air),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = ink,
                    )
                }
            }
        }
    }
}

internal sealed interface MenuItem {
    data class Section(val title: String) : MenuItem
    data class Action(
        val title: String,
        val onClick: () -> Unit,
        val value: String? = null,
        val supporting: String? = null,
        val selected: Boolean = false,
        /** Stable LazyColumn identity; the track sections namespace theirs so equal labels can't collide. */
        val key: String = "$title:${supporting.orEmpty()}",
    ) : MenuItem
}

/**
 * Audio and subtitle rows for the menu. Keys are namespaced per section and indexed: the same label can
 * appear as both an audio and a text track, and LazyColumn keys must be unique.
 */
internal fun trackMenuItems(
    audio: List<AudioOption>,
    text: List<TextOption>,
    onAudio: (AudioOption) -> Unit,
    onText: (TextOption) -> Unit,
    audioTitle: String,
    subtitlesTitle: String,
): List<MenuItem> = buildList {
    if (audio.size > 1) {
        add(MenuItem.Section(audioTitle))
        audio.forEachIndexed { i, opt ->
            add(MenuItem.Action(opt.label, { onAudio(opt) }, value = if (opt.selected) "●" else null, selected = opt.selected, key = "audio:$i:${opt.label}"))
        }
    }
    if (text.size > 1) {
        add(MenuItem.Section(subtitlesTitle))
        text.forEachIndexed { i, opt ->
            add(MenuItem.Action(opt.label, { onText(opt) }, value = if (opt.selected) "●" else null, selected = opt.selected, key = "text:$i:${opt.label}"))
        }
    }
}

@Composable
private fun MenuPanel(s: PlayerState, vm: PlayerViewModel, modifier: Modifier) {
    val palette = LocalAppPalette.current
    val ch = s.channel
    val fav = ch != null && ch.id in s.favoriteIds
    // Built as data so the FIRST ACTION always gets the focus requester. Before, it was attached only to the
    // optional "Back to live"/"Watch from the start" rows, so on a normal live channel nothing could take
    // focus and the panel opened but the D-pad did nothing.
    val items = buildList<MenuItem> {
        add(MenuItem.Section(stringResource(R.string.player_section_playback)))
        if (!s.isLive) {
            add(MenuItem.Action(stringResource(R.string.player_back_to_live), vm::backToLive))
        } else if (s.canWatchFromStart) {
            add(MenuItem.Action(stringResource(R.string.player_watch_from_start), vm::watchFromStart, supporting = stringResource(R.string.player_watch_from_start_supporting, s.now?.title.orEmpty())))
        }
        if (s.isLive && s.now != null) {
            add(MenuItem.Action(stringResource(R.string.player_back_to_start), vm::rewindToProgrammeStart, supporting = stringResource(R.string.player_back_to_start_supporting)))
        }
        add(MenuItem.Action(stringResource(R.string.player_rewind_30), { vm.seekBy(-30_000) }))
        add(MenuItem.Action(stringResource(R.string.player_forward_30), { vm.seekBy(30_000) }))
        if (ch != null) add(MenuItem.Action(stringResource(if (fav) R.string.channel_remove_favourite else R.string.channel_add_favourite), { vm.toggleFavorite(ch) }))
        add(MenuItem.Action(stringResource(R.string.player_sleep_timer), vm::cycleSleepTimer, value = when (s.sleepMinutes) {
            0 -> stringResource(R.string.player_sleep_off_value)
            SleepSteps.UNTIL_PROGRAMME_END -> stringResource(R.string.player_sleep_until_end_value)
            else -> stringResource(R.string.player_sleep_min_value, s.sleepMinutes)
        }, supporting = stringResource(R.string.player_sleep_supporting)))
        add(MenuItem.Action(stringResource(R.string.player_speed), vm::cycleSpeed, value = "${s.playbackSpeed}x"))
        addAll(trackMenuItems(s.audio, s.text, vm::selectAudio, vm::selectText, stringResource(R.string.player_section_audio), stringResource(R.string.player_section_subtitles)))
        add(MenuItem.Section(stringResource(R.string.player_section_quality)))
        StreamQuality.entries.forEach { q ->
            add(MenuItem.Action(stringResource(q.labelRes), { vm.setQuality(q) }, value = if (q == s.quality) "●" else null, selected = q == s.quality))
        }
        if (s.past.isNotEmpty()) {
            add(MenuItem.Section(stringResource(R.string.player_section_past)))
            s.past.forEach { e ->
                add(MenuItem.Action(e.title, { vm.playPast(e) }, supporting = stringResource(R.string.player_past_supporting, dayTime(e.startMs), (e.endMs - e.startMs) / 60_000)))
            }
        }
    }
    val firstAction = items.indexOfFirst { it is MenuItem.Action }
    val listFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { listFocus.requestFocusWithRetry() }
    LazyColumn(
        modifier = modifier
            .width(400.dp)
            .fillMaxHeight()
            .background(palette.scrim)
            .focusRequester(listFocus)
            .focusRestorer(),
        contentPadding = PaddingValues(12.dp),
    ) {
        itemsIndexed(
            items,
            // Stable identity: inserting "Past programmes" after load must not re-key (and blur) the list.
            key = { _, it ->
                when (it) {
                    is MenuItem.Section -> "s:${it.title}"
                    is MenuItem.Action -> "a:${it.key}"
                }
            },
            contentType = { _, it -> it::class },
        ) { i, item ->
            when (item) {
                is MenuItem.Section -> Header(item.title)
                is MenuItem.Action -> SettingsRow(
                    title = item.title,
                    onClick = item.onClick,
                    value = item.value,
                    supporting = item.supporting,
                    selected = item.selected,
                )
            }
        }
    }
}

@Composable
private fun Header(text: String) {
    Text(text, Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}
