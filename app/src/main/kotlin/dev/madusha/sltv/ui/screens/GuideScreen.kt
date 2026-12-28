package dev.madusha.sltv.ui.screens

import androidx.tv.material3.LocalContentColor
import dev.madusha.sltv.ui.components.AppButton
import dev.madusha.sltv.ui.theme.AppShape
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import dev.madusha.sltv.AppContainer
import dev.madusha.sltv.R
import dev.madusha.sltv.core.data.Availability
import dev.madusha.sltv.core.data.CatchUp
import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.EpgEntry
import dev.madusha.sltv.core.data.ImageUrls
import dev.madusha.sltv.core.data.Reminder
import dev.madusha.sltv.core.util.catching
import dev.madusha.sltv.ui.LocalContainer
import dev.madusha.sltv.ui.TabMemory
import dev.madusha.sltv.ui.appViewModel
import dev.madusha.sltv.ui.components.Badge
import dev.madusha.sltv.ui.components.ErrorRetry
import dev.madusha.sltv.ui.components.ToastHost
import dev.madusha.sltv.ui.components.focusMemory
import dev.madusha.sltv.ui.theme.LocalAppPalette
import dev.madusha.sltv.ui.theme.AppShape
import dev.madusha.sltv.ui.theme.Dimens
import dev.madusha.sltv.ui.util.clock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private val DP_PER_MINUTE = 4.dp
private val CHANNEL_COL = 176.dp
private val ROW_HEIGHT = 64.dp
private val RULER_HEIGHT = 28.dp
private const val HOUR_MS = 3_600_000L
private const val LOAD_TIMEOUT_MS = 8_000L

/**
 * Where the Guide opens horizontally: the remembered offset when returning, otherwise "now"
 * (a negative lead-in is clamped to the start). Both are clamped into the measured range.
 */
internal fun guideOpenX(rememberedX: Int?, nowX: Int, maxX: Int): Int =
    (rememberedX ?: nowX).coerceIn(0, maxX.coerceAtLeast(0))

data class GuideState(
    val channels: List<Channel> = emptyList(),
    val shows: Map<Long, List<EpgEntry>> = emptyMap(),
    val windowStartMs: Long = 0,
    val windowEndMs: Long = 0,
    val selected: Selected? = null,
    /** Programmes with a reminder set — the bell on their block. */
    val reminders: List<Reminder> = emptyList(),
    /** Transient message for the toast host (long-press result, refused action). */
    val notice: String? = null,
    /** Why guide data is missing (HTTP code / unrecognised response), or null. */
    val epgError: String? = null,
    /** The grid never resolved (lineup or fetch timed out/failed): offer Retry instead of "Loading" forever. */
    val loadError: String? = null,
)

/** The programme under focus (drives the detail panel). */
data class Selected(val channel: Channel, val entry: EpgEntry)

/** What OK does on a focused programme - one decision shared by the click handler and the detail panel. */
internal sealed interface GuideAction {
    data object PlayLive : GuideAction
    data class PlayFrom(val startMs: Long) : GuideAction
    /** Catch-up is not possible; [messageRes] (with [formatArgs]) explains why. */
    data class Refused(val messageRes: Int, val formatArgs: List<Any> = emptyList()) : GuideAction
}

internal fun guideAction(channel: Channel, entry: EpgEntry, nowMs: Long): GuideAction = when {
    entry.isLive(nowMs) || entry.startMs > nowMs -> GuideAction.PlayLive
    else -> when (CatchUp.availability(channel, entry, nowMs)) {
        Availability.Available -> GuideAction.PlayFrom(entry.startMs)
        Availability.Unsupported -> GuideAction.Refused(R.string.guide_refused_unsupported)
        Availability.Expired -> GuideAction.Refused(R.string.guide_refused_expired, listOf(channel.tsHours))
        Availability.Blocked -> GuideAction.Refused(R.string.guide_refused_blocked)
        Availability.NotFinished -> GuideAction.PlayLive
    }
}

/**
 * Scroll distance to bring a programme block of [size] fully into a viewport of [containerSize],
 * keeping a fitting block clear of the sticky channel label ([inset]) on the left.
 * Positive scrolls the content left (offset decreases); negative scrolls it right.
 */
internal fun bringIntoViewDistance(offset: Float, size: Float, containerSize: Float, inset: Float): Float {
    val start = if (size <= containerSize - inset) inset else 0f
    val endOverflow = offset + size - containerSize
    return when {
        offset < start -> offset - start
        endOverflow > 0f -> endOverflow
        else -> 0f
    }
}

/** The label's string id, for callers (and tests) that cannot resolve resources. */
internal fun GuideAction.labelRes(): Int = when (this) {
    GuideAction.PlayLive -> R.string.guide_action_play_live
    is GuideAction.PlayFrom -> R.string.guide_action_play_from
    is GuideAction.Refused -> R.string.guide_action_no_catchup
}

/** The exact OK action, stated in the detail panel. */
@Composable
internal fun GuideAction.label(): String = when (this) {
    GuideAction.PlayLive -> stringResource(R.string.guide_action_play_live)
    is GuideAction.PlayFrom -> stringResource(R.string.guide_action_play_from, clock(startMs))
    is GuideAction.Refused -> stringResource(R.string.guide_action_no_catchup)
}

class GuideViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(GuideState())
    val state: StateFlow<GuideState> = _state.asStateFlow()
    private val requested = HashSet<Long>()
    private var selectJob: Job? = null
    private var loadJob: Job? = null
    private var lineup = emptyList<Long>()
    private var lastVisible = emptyList<Long>()

    init {
        viewModelScope.launch { c.epg.lastError.collect { e -> _state.update { it.copy(epgError = e) } } }
        viewModelScope.launch { c.reminders.all.collect { list -> _state.update { it.copy(reminders = list) } } }
        load()
    }

    /**
     * Initial load, also the Retry action: resolves the lineup and window, then prefetches the cached grid.
     * Bounded, so a lineup that never resolves shows an error instead of "Loading guide…" forever.
     */
    fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.update { it.copy(loadError = null) }
            val loaded = catching {
                withTimeoutOrNull(LOAD_TIMEOUT_MS) {
                    val list = c.channels.channels.filterNotNull().first()
                    lineup = c.channels.lineupIds
                    val (start, end) = c.epg.gridWindow()
                    // Cache only: the grid opens instantly; rows fetch themselves as they scroll into view.
                    val shows = withContext(Dispatchers.Default) { group(c.epg.window(lineup, start, end)) }
                    Triple(list, shows, start to end)
                }
            }.getOrNull()
            if (loaded == null) {
                _state.update { it.copy(loadError = c.app.getString(R.string.guide_load_failed)) }
            } else {
                val (list, shows, window) = loaded
                _state.update { it.copy(channels = list, shows = shows, windowStartMs = window.first, windowEndMs = window.second) }
            }
        }
    }

    /** Ids of visible rows (+ a few ahead). Fetches the deterministic 25-channel chunks that contain them. */
    fun onVisible(ids: List<Long>, force: Boolean = false) {
        lastVisible = ids
        val todo = if (force) ids else ids.filter { requested.add(it) }
        if (todo.isEmpty()) return
        viewModelScope.launch {
            val s = _state.value
            c.epg.ensure(lineup, todo, force)
            c.epg.ensureInfoSoon(todo, hoursAhead = 3)
            val fresh = withContext(Dispatchers.Default) { group(c.epg.window(todo, s.windowStartMs, s.windowEndMs)) }
            _state.update { it.copy(shows = it.shows + fresh) }
        }
    }

    /** Retry button: bypass freshness checks and the 15-minute failure back-off. */
    fun retry() = onVisible(lastVisible, force = true)

    /**
     * Long-press OK on a Guide block: adds or removes that programme's reminder. Only upcoming
     * programmes can get one (a reminder for what is already airing would fire instantly);
     * an existing one can always be removed.
     */
    fun toggleReminder(channel: Channel, entry: EpgEntry, nowMs: Long) {
        viewModelScope.launch {
            val has = _state.value.reminders.any { it.channelId == channel.id && it.startMs == entry.startMs }
            if (!has && entry.startMs <= nowMs) {
                notify(c.app.getString(R.string.guide_reminder_upcoming_only))
                return@launch
            }
            val added = c.reminders.toggle(channel, entry)
            notify(
                if (added) c.app.getString(R.string.guide_reminder_set, entry.title, clock(entry.startMs))
                else c.app.getString(R.string.guide_reminder_removed, entry.title),
            )
        }
    }

    fun notify(text: String) = _state.update { it.copy(notice = text) }

    /** The notice has had its 3 s (see ToastHost). */
    fun dismissNotice() = _state.update { it.copy(notice = null) }

    /** Debounced: skimming across blocks must not fire a request per block. */
    fun select(channel: Channel, entry: EpgEntry) {
        selectJob?.cancel()
        selectJob = viewModelScope.launch {
            delay(140)
            var e = entry
            val id = entry.showId
            if (!entry.infoLoaded && id != null) {
                c.epg.ensureInfo(listOf(id)) // immutable per show id → fetched once, ever
                e = c.epg.byShowId(id) ?: entry
                _state.update { st ->
                    val row = st.shows[e.channelId] ?: return@update st
                    st.copy(shows = st.shows + (e.channelId to row.map { if (it.showId == id) e else it }))
                }
            }
            _state.update { it.copy(selected = Selected(channel, e)) }
        }
    }

    private fun group(entries: List<EpgEntry>) = entries.groupBy { it.channelId }
}

@OptIn(FlowPreview::class, ExperimentalFoundationApi::class)
@Composable
fun GuideScreen(onWatchLive: (Channel) -> Unit, onCatchup: (Channel, Long) -> Unit, entryFocus: FocusRequester, memory: TabMemory) {
    val vm = appViewModel { GuideViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val palette = LocalAppPalette.current
    val diagnostics = LocalContainer.current.diagnostics
    val trace = remember(diagnostics) { { tag: String -> diagnostics.focus(tag) } }
    val nowMs by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(60_000)
            value = System.currentTimeMillis()
        }
    }
    // The notification is a best-effort extra: ask for POST_NOTIFICATIONS once per visit, when a reminder is first set.
    val context = LocalContext.current
    val resources = LocalResources.current
    var askedNotifications by remember { mutableStateOf(false) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun askForNotifications() {
        if (askedNotifications || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        askedNotifications = true
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    val loadError = state.loadError
    if (state.windowEndMs == 0L) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (loadError != null) ErrorRetry(loadError, onRetry = vm::load) else Text(stringResource(R.string.guide_loading))
        }
        return
    }

    val density = LocalDensity.current
    val scroll = rememberScrollState(memory.scrollX ?: 0)
    val listState = rememberLazyListState(memory.index, memory.offset)
    // Where to open: the offset remembered from the last visit, null on the first one (jump to "now").
    val openX = memory.scrollX
    val totalWidth = DP_PER_MINUTE * ((state.windowEndMs - state.windowStartMs) / 60_000f)
    val pxPerMs = with(density) { DP_PER_MINUTE.toPx() } / 60_000f
    val labelPx = with(density) { CHANNEL_COL.toPx() }
    // The sticky channel label covers the viewport's left edge, so plain bring-into-view can scroll a
    // focused block exactly underneath it. Keep that edge inset when the block fits.
    val bringIntoViewSpec = remember(labelPx) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                bringIntoViewDistance(offset, size, containerSize, labelPx)
        }
    }

    // Open on the remembered position when returning; the first visit still jumps to "now".
    LaunchedEffect(state.windowStartMs) {
        snapshotFlow { scroll.maxValue }.first { it > 0 }
        val nowX = ((System.currentTimeMillis() - state.windowStartMs) * pxPerMs).toInt() - with(density) { 120.dp.roundToPx() }
        scroll.scrollTo(guideOpenX(openX, nowX, scroll.maxValue))
    }
    // Keep the tab's memory current: Home is disposed when the player or a sub-screen opens, and the
    // remembered offset must not be the one from the last visit.
    LaunchedEffect(scroll) {
        snapshotFlow { scroll.value }.collect { memory.scrollX = it }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (index, offset) ->
                memory.index = index
                memory.offset = offset
            }
    }
    // Rows request their own EPG as they become visible.
    LaunchedEffect(state.channels) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.map { it.index } }
            .distinctUntilChanged()
            .collect { idx ->
                val all = vm.state.value.channels
                val lo = idx.minOrNull() ?: 0
                val hi = minOf((idx.maxOrNull() ?: 0) + 8, all.size - 1)
                if (lo <= hi) vm.onVisible(all.subList(lo, hi + 1).map { it.id })
            }
    }

    // Horizontal virtualisation: only blocks within ±1 viewport of the scroll position are composed.
    // Quantised to 30 min so scrolling doesn't recompose every row on every pixel.
    val slot = 30 * 60_000L
    val visFrom by remember {
        derivedStateOf { Math.floorDiv(state.windowStartMs + (scroll.value / pxPerMs).toLong() - 3 * HOUR_MS, slot) * slot }
    }
    val visTo = visFrom + 9 * HOUR_MS
    val firstChannelId = state.channels.firstOrNull()?.id // the rail's Right/OK lands on this row's "now" block

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(start = Dimens.SafeH, end = Dimens.SafeH, top = 8.dp, bottom = Dimens.SafeV)) {
            state.epgError?.let { ErrorBanner(it, vm::retry) }
            val selected = state.selected
            val reminded = selected != null && state.reminders.any { it.channelId == selected.channel.id && it.startMs == selected.entry.startMs }
            DetailPanel(selected, nowMs, reminded, Modifier.fillMaxWidth().height(144.dp))
            Spacer(Modifier.height(10.dp))

            // ONE horizontal scroller around the whole grid: focus-driven scrolling, row alignment and
            // the time ruler all come for free (the old per-row scroll sync made every row scroll on every change).
            CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoViewSpec) {
                Box(Modifier.fillMaxSize().horizontalScroll(scroll)) {
                    Column(Modifier.width(totalWidth)) {
                        Ruler(state.windowStartMs, state.windowEndMs, visFrom, visTo)
                        LazyColumn(state = listState, modifier = Modifier.weight(1f)) {
                            items(state.channels, key = { it.id }, contentType = { "row" }) { channel ->
                                GuideRow(
                                    channel = channel,
                                    shows = state.shows[channel.id].orEmpty(),
                                    windowStartMs = state.windowStartMs,
                                    visFrom = visFrom,
                                    visTo = visTo,
                                    nowMs = nowMs,
                                    scrollX = { scroll.value },
                                    entry = if (channel.id == firstChannelId) entryFocus else null,
                                    memory = memory,
                                    trace = trace,
                                    onFocused = { vm.select(channel, it) },
                                    onClick = { show ->
                                        // An upcoming programme: OK sets a reminder rather than switching channel.
                                        if (show.startMs > nowMs) {
                                            val has = state.reminders.any { it.channelId == channel.id && it.startMs == show.startMs }
                                            vm.toggleReminder(channel, show, nowMs)
                                            if (!has) askForNotifications()
                                        } else when (val action = guideAction(channel, show, nowMs)) {
                                            GuideAction.PlayLive -> onWatchLive(channel)
                                            is GuideAction.PlayFrom -> onCatchup(channel, action.startMs)
                                            is GuideAction.Refused -> vm.notify(resources.getString(action.messageRes, *action.formatArgs.toTypedArray()))
                                        }
                                    },
                                    onLongClick = { show ->
                                        val has = state.reminders.any { it.channelId == channel.id && it.startMs == show.startMs }
                                        vm.toggleReminder(channel, show, nowMs)
                                        if (!has && show.startMs > nowMs) askForNotifications()
                                    },
                                    reminders = state.reminders,
                                )
                            }
                        }
                    }
                    // "Now" marker, drawn above the rows; reads scroll position in the draw phase only.
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .width(totalWidth)
                            .drawBehind {
                                val x = (nowMs - state.windowStartMs) * pxPerMs
                                drawRect(palette.live.copy(alpha = 0.85f), Offset(x, 0f), Size(2.dp.toPx(), size.height))
                            },
                    )
                }
            }
        }
        ToastHost(
            message = state.notice,
            onTimeout = vm::dismissNotice,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = Dimens.SafeV + 8.dp),
        )
    }
}

@Composable
private fun Ruler(startMs: Long, endMs: Long, visFrom: Long, visTo: Long) {
    // 102 hourly labels would be 102 Text nodes measured up front; compose only the ones near the viewport.
    val firstHour = ((maxOf(visFrom, startMs) - startMs) / HOUR_MS).toInt()
    val lastHour = ((minOf(visTo, endMs) - startMs) / HOUR_MS).toInt().coerceAtMost(((endMs - startMs) / HOUR_MS).toInt() - 1)
    Row(Modifier.height(RULER_HEIGHT)) {
        Spacer(Modifier.width(DP_PER_MINUTE * 60 * firstHour))
        for (i in firstHour..lastHour) {
            Text(
                clock(startMs + i * HOUR_MS),
                modifier = Modifier.width(DP_PER_MINUTE * 60).padding(start = 8.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun GuideRow(
    channel: Channel,
    shows: List<EpgEntry>,
    windowStartMs: Long,
    visFrom: Long,
    visTo: Long,
    nowMs: Long,
    scrollX: () -> Int,
    entry: FocusRequester?,
    memory: TabMemory,
    trace: (String) -> Unit,
    onFocused: (EpgEntry) -> Unit,
    onClick: (EpgEntry) -> Unit,
    onLongClick: (EpgEntry) -> Unit,
    reminders: List<Reminder>,
) {
    val scheme = MaterialTheme.colorScheme
    val palette = LocalAppPalette.current
    val liveShow = shows.firstOrNull { it.isLive(nowMs) }
    Box(Modifier.height(ROW_HEIGHT).fillMaxWidth()) {
        // Programme blocks, absolutely positioned by time; only the visible slice is composed.
        Row(Modifier.fillMaxSize()) {
            var cursor = windowStartMs
            var first = true
            for (show in shows) {
                if (show.endMs <= visFrom || show.startMs >= visTo) continue
                val start = maxOf(show.startMs, if (first) windowStartMs else cursor)
                val gapFrom = if (first) windowStartMs else cursor
                if (start > gapFrom) Spacer(Modifier.width(DP_PER_MINUTE * ((start - gapFrom) / 60_000f)))
                first = false
                androidx.compose.runtime.key(show.startMs) {
                    ProgrammeBlock(
                        channel, show, nowMs, widthMs = show.endMs - start,
                        entry = if (entry != null && show.startMs == liveShow?.startMs) entry else null,
                        memory = memory,
                        trace = trace,
                        hasReminder = reminders.any { it.channelId == channel.id && it.startMs == show.startMs },
                        onFocused = { onFocused(show) },
                        onClick = { onClick(show) },
                        onLongClick = { onLongClick(show) },
                    )
                }
                cursor = show.endMs
            }
        }
        // Sticky channel label: pinned to the viewport's left edge by offsetting with the scroll value
        // (read in the layout phase → no recomposition while scrolling).
        Surface(
            onClick = { if (liveShow != null) onClick(liveShow) },
            modifier = Modifier
                .offset { IntOffset(scrollX(), 0) }
                .width(CHANNEL_COL)
                .fillMaxHeight()
                .padding(end = 4.dp)
                .focusMemory("label-${channel.id}", memory)
                .then(if (entry != null && liveShow == null) Modifier.focusRequester(entry) else Modifier)
                .onFocusChanged { trace("guide label ${channel.name} ${if (it.isFocused) "+" else "−"}") },
            shape = ClickableSurfaceDefaults.shape(AppShape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = scheme.surface,
                contentColor = scheme.onSurface,
                focusedContainerColor = palette.focus,
                focusedContentColor = palette.ink,
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        ) {
            Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    listOfNotNull(channel.number?.toString(), channel.name).joinToString("  "),
                    modifier = Modifier.semantics { heading() }, // channel = one section of the grid
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun ProgrammeBlock(
    channel: Channel,
    show: EpgEntry,
    nowMs: Long,
    widthMs: Long,
    entry: FocusRequester?,
    memory: TabMemory,
    trace: (String) -> Unit,
    hasReminder: Boolean,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val palette = LocalAppPalette.current
    val live = show.isLive(nowMs)
    val past = show.endMs <= nowMs
    val availability = if (past) CatchUp.availability(channel, show, nowMs) else null
    val replayable = availability == Availability.Available
    val textAlpha = if (past && !replayable) 0.45f else 1f
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = Modifier
            .width(DP_PER_MINUTE * (widthMs / 60_000f))
            .fillMaxHeight()
            .padding(horizontal = 3.dp, vertical = 3.dp)
            .focusMemory("block-${channel.id}-${show.startMs}", memory)
            .then(if (entry != null) Modifier.focusRequester(entry) else Modifier)
            .onFocusChanged {
                trace("guide block ${channel.name} ${clock(show.startMs)} ${if (it.isFocused) "+" else "−"}")
                if (it.isFocused) onFocused()
            },
        shape = ClickableSurfaceDefaults.shape(AppShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (live) scheme.surfaceVariant else scheme.surface,
            contentColor = scheme.onSurface,
            focusedContainerColor = palette.focus,
            focusedContentColor = palette.ink,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    show.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelLarge,
                    color = LocalContentColor.current.copy(alpha = textAlpha),
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (replayable) Icon(Icons.Filled.Refresh, stringResource(R.string.cd_catchup), Modifier.padding(start = 4.dp).size(14.dp))
                if (hasReminder) Icon(Icons.Filled.Notifications, stringResource(R.string.cd_reminder_set), Modifier.padding(start = 4.dp).size(14.dp))
            }
            Text(
                clock(show.startMs),
                style = MaterialTheme.typography.labelSmall,
                color = LocalContentColor.current.copy(alpha = textAlpha * 0.75f),
            )
        }
    }
}

@Composable
private fun ErrorBanner(error: String, onRetry: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), AppShape).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            stringResource(R.string.guide_error_banner, error),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        AppButton(onClick = onRetry) { Text(stringResource(R.string.common_retry)) }
    }
}

/** What's under focus: still image, title/subtitle, time, description, and what OK will do. */
@Composable
private fun DetailPanel(sel: Selected?, nowMs: Long, reminded: Boolean, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val palette = LocalAppPalette.current
    Row(
        modifier.background(scheme.surface, AppShape).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (sel == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                Text(stringResource(R.string.guide_move_over), color = scheme.onSurfaceVariant)
            }
            return@Row
        }
        val e = sel.entry
        Box(Modifier.width(184.dp).fillMaxHeight().background(Color(0x14FFFFFF), AppShape)) {
            e.imageId?.let { id ->
                val context = LocalContext.current
                val req = remember(id) { ImageRequest.Builder(context).data(ImageUrls.show(id)).size(278, 156).build() }
                AsyncImage(req, e.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    e.title,
                    modifier = Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    when {
                        e.startMs <= nowMs -> guideAction(sel.channel, e, nowMs).label()
                        reminded -> stringResource(R.string.guide_reminded)
                        else -> stringResource(R.string.guide_remind)
                    },
                    modifier = Modifier.padding(start = 8.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.primary,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.guide_detail_meta, sel.channel.name, clock(e.startMs), clock(e.endMs), (e.endMs - e.startMs) / 60_000),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
                when {
                    e.isLive(nowMs) -> Badge(stringResource(R.string.badge_live))
                    e.endMs <= nowMs -> when (CatchUp.availability(sel.channel, e, nowMs)) {
                        Availability.Available -> Badge(stringResource(R.string.badge_catchup), palette.live)
                        Availability.Expired -> Badge(stringResource(R.string.badge_expired), palette.warn)
                        else -> Unit
                    }
                }
            }
            e.subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Text(
                e.description ?: if (e.infoLoaded) stringResource(R.string.guide_no_description) else stringResource(R.string.common_loading_details),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
