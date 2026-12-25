package dev.madusha.sltv.ui.screens

import dev.madusha.sltv.ui.util.clock
import dev.madusha.sltv.ui.theme.AppShape
import dev.madusha.sltv.ui.theme.AppColors
import dev.madusha.sltv.ui.components.ThinProgress
import coil3.compose.AsyncImage
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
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
import dev.madusha.sltv.ui.components.FilterChip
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
            else -> ChannelGrid(state, nowMs, vm, onChannelSelected, onOptions = { options = it }, unstableIds = unstableIds, memory = memory)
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

@Composable
private fun ChannelGrid(
    state: LiveState,
    nowMs: Long,
    vm: LiveViewModel,
    onChannelSelected: (Channel) -> Unit,
    onOptions: (Channel) -> Unit,
    unstableIds: Set<Long>,
    memory: TabMemory,
) {
    val all = state.channels.orEmpty()
    val favIds = state.favoriteIds
    val categoryIds = state.categories.firstOrNull { it.name == state.category }?.channelIds
    // Channel-list order, the same as the OK screen, so a favourite keeps its place on both.
    val favourites = all.filter { it.id in state.favoriteIds }
    val shown = when {
        state.filter == LiveFilter.Favorites -> favourites
        categoryIds != null -> all.filter { it.id in categoryIds }
        else -> all
    }
    val plain = state.filter == LiveFilter.All && categoryIds == null

    // The tab's scroll position comes back from the activity-scoped memory and is saved on the way out.
    val gridState = rememberLazyGridState(memory.index, memory.offset)
    DisposableEffect(gridState) {
        onDispose {
            memory.index = gridState.firstVisibleItemIndex
            memory.offset = gridState.firstVisibleItemScrollOffset
        }
    }

    // What the header describes: the focused card, or before any focus the channel last watched.
    var focusedId by remember { mutableStateOf<Long?>(null) }
    val focused = all.firstOrNull { it.id == focusedId } ?: state.lastChannel ?: all.first()

    // Coming from the player with no remembered card, start on the channel that was playing: one OK goes back to it.
    LaunchedEffect(memory.landing) {
        if (!memory.landing) return@LaunchedEffect
        val last = state.lastChannel
        if (last != null && plain) {
            // Grid order: chips, [favourites title, favourites], all-channels title, all channels.
            val favourite = favourites.indexOfFirst { it.id == last.id }
            val beforeAll = if (favourites.isEmpty()) 2 else 3 + favourites.size
            val index = if (favourite >= 0) 2 + favourite else beforeAll + all.indexOfFirst { it.id == last.id }
            if (gridState.layoutInfo.visibleItemsInfo.none { it.index == index }) gridState.scrollToItem(index)
            memory.restoreKey = if (favourite >= 0) "fav-${last.id}" else "grid-${last.id}"
        }
        memory.landing = false
    }

    @Composable
    fun card(ch: Channel, key: String, modifier: Modifier = Modifier) = ChannelCard(
        channel = ch,
        now = state.now[ch.id],
        nowMs = nowMs,
        isFavorite = ch.id in favIds,
        locked = ch.id in state.lockedIds,
        unstable = ch.id in unstableIds,
        onClick = { onChannelSelected(ch) },
        onOptions = { onOptions(ch) },
        modifier = modifier.onFocusChanged { if (it.isFocused) focusedId = ch.id }.focusMemory(key, memory),
    )

    Column(Modifier.fillMaxSize()) {
        FocusedChannel(focused, state.now[focused.id], nowMs, stringResource(R.string.live_subtitle, vm.engineName, all.size))
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(minSize = 180.dp),
            modifier = Modifier.fillMaxWidth().weight(1f).focusRestorer(),
            contentPadding = PaddingValues(start = 16.dp, end = Dimens.SafeH, top = 12.dp, bottom = Dimens.SafeV),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
                LazyRow(
                    modifier = Modifier.focusRestorer(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 2.dp),
                ) {
                    item(key = "all") { FilterChip(stringResource(R.string.live_filter_all, all.size), plain, { vm.setFilter(LiveFilter.All) }) }
                    item(key = "fav") { FilterChip(stringResource(R.string.live_filter_favourites, favourites.size), state.filter == LiveFilter.Favorites, { vm.setFilter(LiveFilter.Favorites) }) }
                    items(state.categories, key = { "cat-${it.name}" }) { cat ->
                        FilterChip(stringResource(R.string.live_filter_category, cat.name, cat.channelIds.size), state.category == cat.name, { vm.setCategory(cat.name) })
                    }
                }
            }

            if (plain) {
                if (favourites.isNotEmpty()) {
                    item(key = "favTitle", span = { GridItemSpan(maxLineSpan) }) {
                        Text(stringResource(R.string.live_favourites), style = MaterialTheme.typography.titleMedium)
                    }
                    items(favourites, key = { "fav-${it.id}" }, contentType = { "channel" }) { ch -> card(ch, "fav-${ch.id}") }
                }
                item(key = "allTitle", span = { GridItemSpan(maxLineSpan) }) {
                    Text(stringResource(R.string.live_all_channels, shown.size), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
                }
            } else if (shown.isEmpty()) {
                item(key = "noFav", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        stringResource(R.string.live_no_favourites),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 24.dp),
                    )
                }
            }

            items(shown, key = { it.id }, contentType = { "channel" }) { ch -> card(ch, "grid-${ch.id}") }
        }
    }
}

/** Large, readable-from-the-sofa description of the focused card, so the cards themselves can stay quiet. */
@Composable
private fun FocusedChannel(channel: Channel, now: NowInfo?, nowMs: Long, hint: String) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(120.dp).padding(start = 16.dp, end = Dimens.SafeH, top = Dimens.SafeV),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(150.dp).fillMaxHeight().background(scheme.surfaceVariant, AppShape), contentAlignment = Alignment.Center) {
            if (channel.logoUrl != null) {
                AsyncImage(channel.logoUrl, null, Modifier.fillMaxSize().padding(8.dp), contentScale = ContentScale.Fit)
            } else {
                Text(channel.number?.toString() ?: channel.name.take(3), style = MaterialTheme.typography.headlineMedium)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(listOfNotNull(channel.number?.toString(), channel.name).joinToString("  "), style = MaterialTheme.typography.titleMedium, color = scheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(now?.title ?: stringResource(R.string.channel_on_air), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (now != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(clock(now.startMs), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    ThinProgress(now.progress(nowMs), Modifier.width(220.dp), color = AppColors.Live, height = 6.dp)
                    Text(clock(now.endMs), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(clock(nowMs), style = MaterialTheme.typography.headlineMedium)
            Text(hint, Modifier.width(200.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, textAlign = TextAlign.End, maxLines = 2)
        }
    }
}
