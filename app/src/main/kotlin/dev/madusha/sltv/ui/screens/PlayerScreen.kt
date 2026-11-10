package dev.madusha.sltv.ui.screens

import androidx.annotation.OptIn
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.PlayerView
import androidx.media3.common.util.UnstableApi
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.ImageUrls
import dev.madusha.sltv.core.data.NowInfo
import dev.madusha.sltv.core.parental.BlockReason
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
import dev.madusha.sltv.ui.components.ToastBubble
import dev.madusha.sltv.ui.theme.AppColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/*
 * Remote map (Google TV remotes lack CH+/-, INFO, MENU, so everything is reachable by D-pad):
 *  LIVE      ▲▼ next/prev channel   ◀ channel list   ▶ options   OK banner → details   0-9 number
 *  CATCH-UP  ◀▶ seek 10 s   OK pause/resume   ▲ options   ▼ channel list
 *  Both      CH±, LAST, INFO, GUIDE, MENU, ⏯, ⏪, ⏩ when the remote has them
 */
@Composable
@OptIn(markerClass = [UnstableApi::class])
fun PlayerScreen(channelId: Long, catchupStartMs: Long?, onExit: () -> Unit) {
    val vm = appViewModel { PlayerViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val exo by vm.player.collectAsStateWithLifecycle()
    val channels by vm.channelList.collectAsStateWithLifecycle()
    val airing by vm.airing.collectAsStateWithLifecycle()
    val online by LocalContainer.current.connectivity.online.collectAsStateWithLifecycle(initialValue = true)
    val rootFocus = remember { FocusRequester() }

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

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) false else handleKey(e.key, vm, state)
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

        if (state.loading && state.error == null && state.gate == null) {
            Text("Loading…", Modifier.align(Alignment.Center), color = Color.White.copy(alpha = 0.75f))
        }
        state.error?.let { ErrorRetry(it, onRetry = vm::retry) }
        if (!online) OfflineBanner(Modifier.align(Alignment.TopCenter))
        state.notice?.let { ToastBubble(it, Modifier.align(Alignment.TopCenter).padding(top = 32.dp)) }
        state.numberEntry?.let {
            Text(it, Modifier.align(Alignment.TopEnd).padding(48.dp), style = MaterialTheme.typography.displayLarge, color = Color.White)
        }

        AnimatedVisibility(
            visible = state.overlay && state.error == null && state.gate == null,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(),
            exit = fadeOut(),
        ) { PlayerBanner(state) }

        when (state.panel) {
            Panel.Channels -> ChannelPanel(
                channels = channels.orEmpty(),
                airing = airing,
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
                title = "PIN required",
                subtitle = when (reason) {
                    BlockReason.ChannelLocked -> "${state.channel?.name ?: "This channel"} is locked."
                    is BlockReason.Rating -> "This programme is rated ${reason.minAge}+."
                },
                error = state.pinError,
                busy = state.pinBusy,
                onSubmit = vm::submitPin,
                onCancel = onExit,
            )
        }
    }
}

private fun handleKey(key: Key, vm: PlayerViewModel, s: PlayerState): Boolean {
    if (s.gate != null) return false // the PIN pad owns the keys
    val panelOpen = s.panel != Panel.None
    if (!panelOpen) digitOf(key)?.let { vm.digit(it); return true }
    when (key) {
        Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> { vm.onSelect(); return true }
        Key.MediaRewind -> { vm.seekBy(-30_000); return true }
        Key.MediaFastForward -> { vm.seekBy(30_000); return true }
        Key.ChannelUp -> { vm.zap(+1); return true }
        Key.ChannelDown -> { vm.zap(-1); return true }
        Key.LastChannel -> { vm.toggleLast(); return true }
        Key.Info -> { vm.toggleExpanded(); return true }
        Key.Menu, Key.Settings -> { vm.openMenu(); return true }
        Key.Guide -> { vm.openChannels(); return true }
    }
    if (panelOpen) return false // D-pad belongs to the open panel
    val live = s.isLive
    when (key) {
        Key.DirectionUp -> if (live) vm.zap(+1) else vm.openMenu()
        Key.DirectionDown -> if (live) vm.zap(-1) else vm.openChannels()
        Key.DirectionLeft -> if (live) vm.openChannels() else vm.seekBy(-10_000)
        Key.DirectionRight -> if (live) vm.openMenu() else vm.seekBy(10_000)
        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> vm.onSelect()
        else -> return false
    }
    return true
}

private fun digitOf(key: Key): Int? = when (key) {
    Key.Zero -> 0; Key.One -> 1; Key.Two -> 2; Key.Three -> 3; Key.Four -> 4
    Key.Five -> 5; Key.Six -> 6; Key.Seven -> 7; Key.Eight -> 8; Key.Nine -> 9
    Key.NumPad0 -> 0; Key.NumPad1 -> 1; Key.NumPad2 -> 2; Key.NumPad3 -> 3; Key.NumPad4 -> 4
    Key.NumPad5 -> 5; Key.NumPad6 -> 6; Key.NumPad7 -> 7; Key.NumPad8 -> 8; Key.NumPad9 -> 9
    else -> null
}

// ---- banner ----------------------------------------------------------------------------------

@Composable
private fun PlayerBanner(s: PlayerState) {
    val scheme = MaterialTheme.colorScheme
    val t = System.currentTimeMillis()
    val now = s.now
    Column(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF2050810))))
            .padding(start = 56.dp, end = 56.dp, top = 56.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                listOfNotNull(s.channel?.number?.toString(), s.channel?.name).joinToString("   "),
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
            )
            when (val m = s.mode) {
                PlayMode.Live -> if (s.behindLiveMs > 0) Badge("−${fmt(s.behindLiveMs)} behind live", AppColors.Warn) else Badge("LIVE")
                is PlayMode.CatchUp -> Badge("CATCH-UP · ${dayTime(m.entry.startMs)}", AppColors.Warn)
            }
            if (s.paused) Badge("PAUSED", Color.White)
            if (s.playbackSpeed != 1f) Badge("${s.playbackSpeed}x", Color.White)
        }
        if (now != null) {
            Text(
                "${clock(now.startMs)}–${clock(now.endMs)}   ${now.title}",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (s.isLive) {
                ThinProgress(now.progress(t))
            } else {
                ThinProgress(if (s.durationMs > 0) s.positionMs.toFloat() / s.durationMs else 0f)
                Text("${fmt(s.positionMs)} / ${fmt(s.durationMs)}", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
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
                            now.description ?: if (now.infoLoaded) "No description available." else "Loading details…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                            maxLines = 5,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        } else if (s.isLive) {
            Text("Programme information loading…", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        }
        s.next?.takeIf { s.isLive }?.let {
            Text("Next ${clock(it.startMs)}   ${it.title}", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            if (s.isLive) "◀ Channels    ▶ Options    ▲▼ Zap    OK Details" else "◀▶ Seek 10 s    OK Pause    ▲ Options    ▼ Channels",
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant.copy(alpha = 0.7f),
        )
    }
}

// ---- panels ----------------------------------------------------------------------------------

@Composable
private fun ChannelPanel(
    channels: List<Channel>,
    airing: Map<Long, NowInfo>,
    currentId: Long?,
    favoriteIds: Set<Long>,
    favoritesOnly: Boolean,
    onPick: (Channel) -> Unit,
    onToggleFavorite: (Channel) -> Unit,
    onToggleFilter: () -> Unit,
    modifier: Modifier,
) {
    val shown = if (favoritesOnly) channels.filter { it.id in favoriteIds } else channels
    val index = shown.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (index - 3).coerceAtLeast(0))
    val currentFocus = remember { FocusRequester() }
    LaunchedEffect(favoritesOnly) { runCatching { currentFocus.requestFocus() } }
    Column(modifier.width(400.dp).fillMaxHeight().background(AppColors.Scrim)) {
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilterChip("All", !favoritesOnly, { if (favoritesOnly) onToggleFilter() })
            FilterChip("★ Favourites", favoritesOnly, { if (!favoritesOnly) onToggleFilter() })
        }
        if (shown.isEmpty()) {
            Text("No favourites yet — hold OK on a channel to add one.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(state = listState, modifier = Modifier.weight(1f).focusRestorer(), contentPadding = PaddingValues(12.dp)) {
            itemsIndexed(shown, key = { _, ch -> ch.id }, contentType = { _, _ -> "ch" }) { i, ch ->
                ListItem(
                    selected = ch.id == currentId,
                    onClick = { onPick(ch) },
                    onLongClick = { onToggleFavorite(ch) },
                    headlineContent = { Text(listOfNotNull(ch.number?.toString(), ch.name).joinToString("  "), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = airing[ch.id]?.let { n -> { Text(n.title, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                    trailingContent = if (ch.id in favoriteIds) {
                        { Icon(Icons.Filled.Star, "Favourite", tint = AppColors.Star) }
                    } else null,
                    modifier = if (i == index) Modifier.focusRequester(currentFocus) else Modifier,
                )
            }
        }
    }
}

@Composable
private fun MenuPanel(s: PlayerState, vm: PlayerViewModel, modifier: Modifier) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    val ch = s.channel
    val fav = ch != null && ch.id in s.favoriteIds
    LazyColumn(
        modifier = modifier.width(400.dp).fillMaxHeight().background(AppColors.Scrim).focusRestorer(),
        contentPadding = PaddingValues(12.dp),
    ) {
        item { Header("Playback") }
        if (!s.isLive) {
            item { SettingsRow("Back to live", vm::backToLive, Modifier.focusRequester(first)) }
        } else if (s.canWatchFromStart) {
            item { SettingsRow("Watch from the start", vm::watchFromStart, Modifier.focusRequester(first), supporting = "Catch-up · ${s.now?.title}") }
        }
        if (s.isLive && s.now != null) {
            item { SettingsRow("Back to programme start", vm::rewindToProgrammeStart, supporting = "Uses the live buffer") }
        }
        item { SettingsRow("Rewind 30 s", { vm.seekBy(-30_000) }) }
        item { SettingsRow("Forward 30 s", { vm.seekBy(30_000) }) }
        item { SettingsRow("Speed", vm::cycleSpeed, value = "${s.playbackSpeed}x") }
        if (ch != null) {
            item { SettingsRow(if (fav) "Remove from favourites" else "Add to favourites", { vm.toggleFavorite(ch) }) }
        }

        item { Header("Video quality") }
        itemsIndexed(StreamQuality.entries.toList(), key = { _, q -> q.name }) { _, q ->
            SettingsRow(q.label, { vm.setQuality(q) }, selected = q == s.quality, value = if (q == s.quality) "●" else null)
        }
        if (s.audio.size > 1) {
            item { Header("Audio") }
            itemsIndexed(s.audio, key = { i, _ -> "a$i" }) { _, opt ->
                SettingsRow(opt.label, { vm.selectAudio(opt) }, selected = opt.selected, value = if (opt.selected) "●" else null)
            }
        }
    }
}

@Composable
private fun Header(text: String) {
    Text(text, Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}

// ---- formatting ------------------------------------------------------------------------------

private val clockFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val dayFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE HH:mm")
private fun clock(ms: Long): String = clockFormat.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
private fun dayTime(ms: Long): String = dayFormat.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

private fun fmt(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val sec = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
