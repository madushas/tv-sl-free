package dev.madusha.sltv.ui.screens

import dev.madusha.sltv.core.util.catching
import dev.madusha.sltv.core.data.ImageUrls
import dev.madusha.sltv.core.data.EpgEntry
import coil3.request.ImageRequest
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyColumn
import dev.madusha.sltv.ui.util.clock
import dev.madusha.sltv.ui.theme.AppShape
import dev.madusha.sltv.ui.theme.AppColors
import dev.madusha.sltv.ui.components.ThinProgress
import coil3.compose.AsyncImage
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.background
import dev.madusha.sltv.core.data.StreamHealth
import dev.madusha.sltv.ui.LocalContainer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.madusha.sltv.AppContainer
import dev.madusha.sltv.R
import dev.madusha.sltv.core.data.Category
import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.NowInfo
import dev.madusha.sltv.core.util.stateInUi
import dev.madusha.sltv.ui.TabMemory
import dev.madusha.sltv.ui.appViewModel
import dev.madusha.sltv.ui.components.ChannelActionsDialog
import dev.madusha.sltv.ui.components.ChannelCard
import dev.madusha.sltv.ui.components.ErrorRetry
import dev.madusha.sltv.ui.components.ToastHost
import dev.madusha.sltv.ui.components.focusMemory
import dev.madusha.sltv.core.data.ChannelOrder
import dev.madusha.sltv.ui.theme.Dimens
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch


enum class LiveFilter { All, Favorites }

data class LiveState(
    val channels: List<Channel>? = null,
    /** Favourites, newest first (§5). */
    val favorites: List<Channel> = emptyList(),
    val lastChannel: Channel? = null,
    val now: Map<Long, NowInfo> = emptyMap(),
    val lockedIds: Set<Long> = emptySet(),
    val hasPin: Boolean = false,
    val favoriteIds: Set<Long> = emptySet(),
    val filter: LiveFilter = LiveFilter.All,
    /** Selected category chip (null = no category filter). */
    val category: String? = null,
    val categories: List<Category> = emptyList(),
    val error: String? = null,
    val toast: String? = null,
)

private data class Base(
    val channels: List<Channel>?,
    val favoriteOrder: List<Long>,
    val lastId: Long?,
    val now: Map<Long, NowInfo>,
    val parental: dev.madusha.sltv.core.parental.ParentalState,
)

private data class Bits(
    val filter: LiveFilter = LiveFilter.All,
    val category: String? = null,
    val error: String? = null,
    val toast: String? = null,
)

class LiveViewModel(private val c: AppContainer) : ViewModel() {
    val engineName: String = c.provider.displayName
    private val bits = MutableStateFlow(Bits())

    private val base = combine(
        c.channels.channels,
        c.favorites.orderedIds,
        c.settings.settings.map { it.lastChannelId },
        c.airingNow,
        c.parental.state,
    ) { list, favs, lastId, now, parental -> Base(list, favs, lastId, now, parental) }

    private val categories = MutableStateFlow<List<Category>>(emptyList())

    val state: StateFlow<LiveState> = combine(base, bits, categories) { b, u, cats ->
        val byId = b.channels?.associateBy { it.id }.orEmpty()
        LiveState(
            channels = b.channels,
            favorites = b.favoriteOrder.mapNotNull { byId[it] }, // hidden/removed channels drop out automatically
            favoriteIds = b.favoriteOrder.toHashSet(),
            lastChannel = b.lastId?.let { byId[it] },
            now = b.now,
            lockedIds = b.parental.lockedChannelIds,
            hasPin = b.parental.hasPin,
            filter = u.filter,
            category = u.category,
            categories = cats,
            error = u.error,
            toast = u.toast,
        )
    }.stateInUi(viewModelScope, LiveState())

    init {
        refresh(force = false)
        viewModelScope.launch {
            // Titles + progress for the first screen of cards; the rest comes from the guide/player on demand.
            val lineup = c.channels.channels.filterNotNull().first { it.isNotEmpty() }.map { it.id }
            delay(600)
            c.epg.ensure(lineup, lineup.take(25), force = false)
            if (c.provider.hasCategories) {
                c.account.categories(lineup.toSet()).onSuccess { categories.value = it } // chips appear only if the tree parses
            }
        }
    }

    fun refresh(force: Boolean) {
        viewModelScope.launch {
            bits.update { it.copy(error = null) }
            val result = if (force) c.channels.refresh(force = true) else c.channels.refreshIfStale()
            result?.onFailure { e ->
                if (c.channels.channels.value.isNullOrEmpty()) bits.update { it.copy(error = e.message ?: c.app.getString(R.string.live_couldnt_load)) }
            }
        }
    }

    /** The programme on air, with artwork and description when the guide has them: for the featured area. */
    suspend fun onAir(channelId: Long): EpgEntry? = catching {
        val now = System.currentTimeMillis()
        val entry = c.epg.window(listOf(channelId), now - 1, now + 1).firstOrNull { it.startMs <= now && it.endMs > now }
        val showId = entry?.showId
        if (entry != null && !entry.infoLoaded && showId != null) {
            c.epg.ensureInfo(listOf(showId))
            c.epg.byShowId(showId) ?: entry
        } else {
            entry
        }
    }.getOrNull()

    fun setFilter(f: LiveFilter) = bits.update { it.copy(filter = f, category = null) }
    fun setCategory(name: String?) = bits.update { it.copy(filter = LiveFilter.All, category = name) }

    fun toggleFavorite(channel: Channel) {
        val fav = channel.id in state.value.favoriteIds
        viewModelScope.launch { c.favorites.set(channel.id, !fav) }
        toast(c.app.getString(if (fav) R.string.live_removed_favourite else R.string.live_added_favourite))
    }

    fun hide(channel: Channel) {
        viewModelScope.launch { c.hidden.hide(channel.id) }
        toast(c.app.getString(R.string.live_channel_hidden, channel.name))
    }

    /** Moves one step within the full lineup and saves the whole order (see ChannelOrder). */
    fun moveChannel(channel: Channel, delta: Int) {
        val visible = c.channels.channels.value.orEmpty().map { it.id }
        val ids = ChannelOrder.moved(visible, channel.id, delta)
        if (ids == null) {
            toast(c.app.getString(if (delta < 0) R.string.live_already_top else R.string.live_already_bottom))
            return
        }
        viewModelScope.launch { c.channelOrder.save(ids) }
    }

    fun toggleLock(channel: Channel) {
        val locked = channel.id in state.value.lockedIds
        viewModelScope.launch { c.parental.setChannelLocked(channel.id, !locked) }
        toast(c.app.getString(if (locked) R.string.live_pin_removed else R.string.live_locked_pin))
    }

    private fun toast(text: String) = bits.update { it.copy(toast = text) }

    /** The toast has had its 3 s (see ToastHost). */
    fun dismissToast() = bits.update { it.copy(toast = null) }
}

@Composable
fun LiveScreen(onChannelSelected: (Channel) -> Unit, onOpenParental: () -> Unit, memory: TabMemory) {
    val vm = appViewModel { LiveViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    var options by remember { mutableStateOf<Channel?>(null) }
    val container = LocalContainer.current
    val healthCounts by remember(container) { container.health.observe() }.collectAsStateWithLifecycle(initialValue = emptyMap())
    val unstableIds = healthCounts.filterValues { it >= StreamHealth.UNSTABLE_AT }.keys
    val nowMs by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(60_000)
            value = System.currentTimeMillis()
        }
    }

    val all = state.channels
    Box(Modifier.fillMaxSize()) {
        when {
            all == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(R.string.common_loading_channels)) }
            all.isEmpty() && state.error != null -> ErrorRetry(state.error.orEmpty(), onRetry = { vm.refresh(force = true) })
            all.isEmpty() -> ErrorRetry(
                stringResource(R.string.live_empty_lineup),
                onRetry = { vm.refresh(force = true) },
            )
            else -> ChannelRows(state, nowMs, vm, onChannelSelected, onOptions = { options = it }, unstableIds = unstableIds, memory = memory)
        }

        ToastHost(
            message = state.toast,
            onTimeout = vm::dismissToast,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = Dimens.SafeV + 8.dp),
        )
    }

    options?.let { ch ->
        val fav = ch.id in state.favoriteIds
        ChannelActionsDialog(
            channel = ch,
            isFavorite = fav,
            isLocked = if (state.hasPin) ch.id in state.lockedIds else null,
            onPlay = { options = null; onChannelSelected(ch) },
            onToggleFavorite = { vm.toggleFavorite(ch); options = null },
            onToggleLock = { vm.toggleLock(ch); options = null },
            onHide = { vm.hide(ch); options = null },
            canMove = state.filter == LiveFilter.All && state.category == null,
            onMoveUp = { vm.moveChannel(ch, -1); options = null },
            onMoveDown = { vm.moveChannel(ch, 1); options = null },
            onDismiss = { options = null },
        )
    }
}

private data class ChannelRow(val key: String, val title: String, val channels: List<Channel>)

/** Google TV style: a featured area that follows the remote, with rows of channels under it. */
@Composable
private fun ChannelRows(
    state: LiveState,
    nowMs: Long,
    vm: LiveViewModel,
    onChannelSelected: (Channel) -> Unit,
    onOptions: (Channel) -> Unit,
    unstableIds: Set<Long>,
    memory: TabMemory,
) {
    val all = state.channels.orEmpty()
    // Channel-list order, the same as the OK screen, so a favourite keeps its place on both.
    val favourites = all.filter { it.id in state.favoriteIds }
    val favouritesTitle = stringResource(R.string.live_favourites)
    val allTitle = stringResource(R.string.live_all_channels, all.size)
    val rows = buildList {
        if (favourites.isNotEmpty()) add(ChannelRow("fav", favouritesTitle, favourites))
        state.categories.forEach { category ->
            val inCategory = all.filter { it.id in category.channelIds }
            if (inCategory.isNotEmpty()) add(ChannelRow("cat-${category.name}", category.name, inCategory))
        }
        add(ChannelRow("all", allTitle, all))
    }

    // The tab's scroll position comes back from the activity-scoped memory and is saved on the way out.
    val columnState = rememberLazyListState(memory.index, memory.offset)
    DisposableEffect(columnState) {
        onDispose {
            memory.index = columnState.firstVisibleItemIndex
            memory.offset = columnState.firstVisibleItemScrollOffset
        }
    }

    // What the featured area describes: the focused card, or before any focus the channel last watched.
    var focusedId by remember { mutableStateOf<Long?>(null) }
    val focused = all.firstOrNull { it.id == focusedId } ?: state.lastChannel ?: all.first()
    val details by produceState<EpgEntry?>(null, focused.id, state.now[focused.id]) {
        value = null
        delay(250) // skimming along a row must not fetch details per card
        value = vm.onAir(focused.id)
    }

    // Coming from the player with no remembered card, start on the channel that was playing: one OK goes back to it.
    LaunchedEffect(memory.landing) {
        if (!memory.landing) return@LaunchedEffect
        state.lastChannel?.let { last ->
            val row = if (favourites.any { it.id == last.id }) "fav" else "all"
            memory.restoreKey = "$row-${last.id}"
        }
        memory.landing = false
    }
    // The card to restore must be composed before it can take focus: bring its row, then the card, into view.
    LaunchedEffect(memory.restoreKey) {
        val row = rows.indexOfFirst { r -> r.channels.any { "${r.key}-${it.id}" == memory.restoreKey } }
        if (row >= 0 && columnState.layoutInfo.visibleItemsInfo.none { it.index == row }) columnState.scrollToItem(row)
    }

    Column(Modifier.fillMaxSize()) {
        Featured(focused, state.now[focused.id], details, nowMs, stringResource(R.string.live_subtitle, vm.engineName, all.size))
        LazyColumn(
            state = columnState,
            modifier = Modifier.fillMaxWidth().weight(1f).focusRestorer(),
            contentPadding = PaddingValues(bottom = Dimens.SafeV),
        ) {
            items(rows, key = { it.key }) { row ->
                val rowState = rememberLazyListState()
                LaunchedEffect(memory.restoreKey) {
                    val at = row.channels.indexOfFirst { "${row.key}-${it.id}" == memory.restoreKey }
                    if (at >= 0 && rowState.layoutInfo.visibleItemsInfo.none { it.index == at }) rowState.scrollToItem(at)
                }
                Column {
                    Text(row.title, Modifier.padding(start = Dimens.SafeH, top = 6.dp), style = MaterialTheme.typography.titleMedium)
                    LazyRow(
                        state = rowState,
                        modifier = Modifier.focusRestorer(),
                        contentPadding = PaddingValues(horizontal = Dimens.SafeH, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        items(row.channels, key = { it.id }, contentType = { "channel" }) { ch ->
                            ChannelCard(
                                channel = ch,
                                now = state.now[ch.id],
                                nowMs = nowMs,
                                isFavorite = ch.id in state.favoriteIds,
                                locked = ch.id in state.lockedIds,
                                unstable = ch.id in unstableIds,
                                onClick = { onChannelSelected(ch) },
                                onOptions = { onOptions(ch) },
                                modifier = Modifier
                                    .width(196.dp)
                                    .onFocusChanged { if (it.isFocused) focusedId = ch.id }
                                    .focusMemory("${row.key}-${ch.id}", memory),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Artwork on the right fading into the details on the left; the channel logo where there is no artwork. */
@Composable
private fun Featured(channel: Channel, now: NowInfo?, details: EpgEntry?, nowMs: Long, hint: String) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().height(200.dp)) {
        val imageId = details?.imageId
        if (imageId != null) {
            val context = LocalContext.current
            val request = remember(imageId) { ImageRequest.Builder(context).data(ImageUrls.show(imageId)).size(960, 540).build() }
            Box(Modifier.align(Alignment.TopEnd).width(440.dp).fillMaxHeight()) {
                AsyncImage(request, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.width(200.dp).fillMaxHeight().background(Brush.horizontalGradient(listOf(AppColors.Background, Color.Transparent))))
            }
        } else if (channel.logoUrl != null) {
            Box(
                Modifier.align(Alignment.CenterEnd).padding(end = Dimens.SafeH).width(260.dp).height(150.dp).background(scheme.surface, AppShape),
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(channel.logoUrl, null, Modifier.fillMaxSize().padding(24.dp), contentScale = ContentScale.Fit)
            }
        }
        Column(
            Modifier.align(Alignment.CenterStart).padding(start = Dimens.SafeH).width(460.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(listOfNotNull(channel.number?.toString(), channel.name).joinToString("  "), style = MaterialTheme.typography.titleMedium, color = scheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(now?.title ?: stringResource(R.string.channel_on_air), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (now != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(clock(now.startMs), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    ThinProgress(now.progress(nowMs), Modifier.width(220.dp), color = AppColors.Live, height = 6.dp)
                    Text(clock(now.endMs), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
            details?.description?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Text(hint, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, maxLines = 1)
        }
    }
}
