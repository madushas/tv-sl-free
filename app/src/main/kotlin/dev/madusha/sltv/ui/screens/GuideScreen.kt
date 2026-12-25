package dev.madusha.sltv.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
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
import dev.madusha.sltv.core.data.guideAnchor
import dev.madusha.sltv.core.provider.TvProvider
import dev.madusha.sltv.core.util.catching
import dev.madusha.sltv.ui.TabMemory
import dev.madusha.sltv.ui.appViewModel
import dev.madusha.sltv.ui.components.AppButton
import dev.madusha.sltv.ui.components.AppListItem
import dev.madusha.sltv.ui.components.Badge
import dev.madusha.sltv.ui.components.ErrorRetry
import dev.madusha.sltv.ui.components.ThinProgress
import dev.madusha.sltv.ui.components.ToastHost
import dev.madusha.sltv.ui.components.focusMemory
import dev.madusha.sltv.ui.theme.LocalAppPalette
import dev.madusha.sltv.ui.theme.AppShape
import dev.madusha.sltv.ui.theme.Dimens
import dev.madusha.sltv.ui.util.androidKeyCode
import dev.madusha.sltv.ui.util.clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val LOAD_TIMEOUT_MS = 8_000L

data class GuideState(
    /** Favourites first, each group in channel-list order: the same order as the OK screen. */
    val channels: List<Channel> = emptyList(),
    val favoriteIds: Set<Long> = emptySet(),
    val channelId: Long? = null,
    val shows: List<EpgEntry> = emptyList(),
    /** The channel [shows] belongs to; differs from [channelId] while loading. */
    val showsFor: Long? = null,
    val selected: Selected? = null,
    val reminders: List<Reminder> = emptyList(),
    /** Transient message for the toast host (long-press result, refused action). */
    val notice: String? = null,
    /** Why guide data is missing (HTTP code / unrecognised response), or null. */
    val epgError: String? = null,
    /** The channel list never resolved: offer Retry instead of "Loading" forever. */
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
    val provider: TvProvider = c.provider
    private var loadJob: Job? = null
    private var showsJob: Job? = null
    private var selectJob: Job? = null
    private var lineup = emptyList<Long>()

    init {
        viewModelScope.launch { c.epg.lastError.collect { e -> _state.update { it.copy(epgError = e) } } }
        viewModelScope.launch { c.reminders.all.collect { list -> _state.update { it.copy(reminders = list) } } }
        load()
    }

    /** Initial load, also the Retry action. Opens on the channel last watched. */
    fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.update { it.copy(loadError = null) }
            val ready = catching {
                withTimeoutOrNull(LOAD_TIMEOUT_MS) { c.channels.channels.filterNotNull().first { it.isNotEmpty() } }
            }.getOrNull()
            if (ready == null) {
                _state.update { it.copy(loadError = c.app.getString(R.string.guide_load_failed)) }
                return@launch
            }
            val lastId = c.settings.settings.first().lastChannelId
            combine(c.channels.channels.filterNotNull(), c.favorites.ids) { list, favourites -> list to favourites }
                .collect { (list, favourites) ->
                    lineup = c.channels.lineupIds
                    val ordered = list.sortedByDescending { it.id in favourites }
                    _state.update { it.copy(channels = ordered, favoriteIds = favourites) }
                    if (_state.value.channelId == null) {
                        (ordered.firstOrNull { it.id == lastId } ?: ordered.firstOrNull())?.let { show(it.id) }
                    }
                }
        }
    }

    /** Debounced by focus: skimming down the channels must not fetch a guide per row. */
    fun show(channelId: Long) {
        if (_state.value.channelId == channelId) return
        selectJob?.cancel()
        _state.update { it.copy(channelId = channelId, selected = null) }
        fetch(channelId, force = false)
    }

    /** Retry button: bypass freshness checks and the failure back-off. */
    fun retry() {
        _state.value.channelId?.let { fetch(it, force = true) }
    }

    private fun fetch(channelId: Long, force: Boolean) {
        showsJob?.cancel()
        showsJob = viewModelScope.launch {
            delay(200)
            val (start, end) = c.epg.gridWindow()
            suspend fun read() = withContext(Dispatchers.Default) {
                c.epg.window(listOf(channelId), start, end).sortedBy { it.startMs }.distinctBy { it.startMs }
            }
            val cached = read()
            if (cached.isNotEmpty()) _state.update { it.copy(shows = cached, showsFor = channelId) }
            c.epg.ensure(lineup, listOf(channelId), force)
            c.epg.ensureInfoSoon(listOf(channelId), hoursAhead = 3)
            val fresh = read()
            _state.update { it.copy(shows = fresh, showsFor = channelId) }
        }
    }

    /**
     * OK on an upcoming programme (or long-press on any): adds or removes that programme's reminder. Only upcoming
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

    /** Debounced: skimming the programmes must not fire a request per row. */
    fun select(channel: Channel, entry: EpgEntry) {
        selectJob?.cancel()
        selectJob = viewModelScope.launch {
            delay(140)
            var e = entry
            val id = entry.showId
            if (!entry.infoLoaded && id != null) {
                c.epg.ensureInfo(listOf(id)) // immutable per show id → fetched once, ever
                e = c.epg.byShowId(id) ?: entry
                _state.update { st -> st.copy(shows = st.shows.map { if (it.showId == id && it.channelId == e.channelId) e else it }) }
            }
            _state.update { it.copy(selected = Selected(channel, e)) }
        }
    }
}

private sealed interface GuideLine {
    data class Day(val label: String) : GuideLine
    data class Show(val entry: EpgEntry) : GuideLine
}

private fun dayLabel(context: Context, ms: Long): String {
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    val today = LocalDate.now(zone)
    return when (day) {
        today -> context.getString(R.string.guide_today)
        today.minusDays(1) -> context.getString(R.string.guide_yesterday)
        else -> DateTimeFormatter.ofPattern("EEEE d MMM", Locale.getDefault()).format(day)
    }
}

private fun showKey(entry: EpgEntry) = "guide-show-${entry.channelId}-${entry.startMs}"

/**
 * Two plain lists: channels on the left, the focused channel's programmes on the right, from yesterday's
 * replays through upcoming ones. UP/DOWN always picks, RIGHT goes into the programmes, LEFT comes back.
 */
@Composable
fun GuideScreen(onWatchLive: (Channel) -> Unit, onCatchup: (Channel, Long) -> Unit, entryFocus: FocusRequester, memory: TabMemory) {
    val vm = appViewModel { GuideViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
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
    if (state.channels.isEmpty()) {
        val loadError = state.loadError
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (loadError != null) ErrorRetry(loadError, onRetry = vm::load) else Text(stringResource(R.string.guide_loading))
        }
        return
    }

    val channel = state.channels.firstOrNull { it.id == state.channelId }
    val ready = channel != null && state.showsFor == state.channelId
    val lines = remember(state.shows, ready) {
        buildList<GuideLine> {
            if (!ready) return@buildList
            var last: String? = null
            state.shows.forEach { e ->
                val label = dayLabel(context, e.startMs)
                if (label != last) {
                    add(GuideLine.Day(label))
                    last = label
                }
                add(GuideLine.Show(e))
            }
        }
    }
    // RIGHT from the channels lands on this programme.
    val anchorStart = state.shows.getOrNull(guideAnchor(state.shows, nowMs))?.startMs
    val anchorFocus = remember { FocusRequester() }

    val channelList = rememberLazyListState(memory.index, memory.offset)
    val programmeList = rememberLazyListState()
    LaunchedEffect(channelList) {
        snapshotFlow { channelList.firstVisibleItemIndex to channelList.firstVisibleItemScrollOffset }
            .collect { (index, offset) ->
                memory.index = index
                memory.offset = offset
            }
    }
    // First visit: bring the channel being opened into view.
    LaunchedEffect(channel != null) {
        if (channel == null || memory.focusKey != null) return@LaunchedEffect
        val at = state.channels.indexOfFirst { it.id == channel.id }
        if (channelList.layoutInfo.visibleItemsInfo.none { it.index == at }) channelList.scrollToItem(at.coerceAtLeast(0))
    }
    // Anchored once per channel visit: fresh EPG arriving later must not yank the list back to "now" mid-browse.
    var anchoredFor by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(state.showsFor, lines.isEmpty()) {
        if (lines.isEmpty() || anchoredFor == state.showsFor) return@LaunchedEffect
        anchoredFor = state.showsFor
        var at = lines.indexOfFirst { it is GuideLine.Show && showKey(it.entry) == memory.restoreKey }
        if (at < 0) at = lines.indexOfFirst { it is GuideLine.Show && it.entry.startMs == anchorStart }
        if (at >= 0) programmeList.scrollToItem((at - 1).coerceAtLeast(0))
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(start = 16.dp, end = Dimens.SafeH, top = Dimens.SafeV, bottom = Dimens.SafeV)) {
            state.epgError?.let { ErrorBanner(it, vm::retry) }
            if (vm.provider == TvProvider.PEO_PUBLIC) {
                Text(stringResource(R.string.rewind_needs_account), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val selected = state.selected
            val reminded = selected != null && state.reminders.any { it.channelId == selected.channel.id && it.startMs == selected.entry.startMs }
            DetailPanel(selected, nowMs, reminded, Modifier.fillMaxWidth().height(152.dp))
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LazyColumn(
                    state = channelList,
                    modifier = Modifier.width(260.dp).fillMaxHeight().onPreviewKeyEvent { e ->
                        e.type == KeyEventType.KeyDown && e.androidKeyCode == AndroidKeyEvent.KEYCODE_DPAD_RIGHT &&
                            runCatching { anchorFocus.requestFocus() }.getOrDefault(false)
                    },
                ) {
                    items(state.channels, key = { it.id }, contentType = { "channel" }) { ch ->
                        var modifier = Modifier.focusMemory("guide-ch-${ch.id}", memory).onFocusChanged { if (it.isFocused) vm.show(ch.id) }
                        if (ch.id == state.channelId) modifier = modifier.focusRequester(entryFocus)
                        AppListItem(
                            selected = ch.id == state.channelId,
                            onClick = { vm.show(ch.id); runCatching { anchorFocus.requestFocus() } },
                            modifier = modifier,
                            headlineContent = { Text(listOfNotNull(ch.number?.toString(), ch.name).joinToString("  "), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            trailingContent = if (ch.id in state.favoriteIds) {
                                { Icon(Icons.Filled.Star, stringResource(R.string.cd_favourite), Modifier.size(16.dp)) }
                            } else null,
                        )
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    if (channel == null || !ready) {
                        Text(stringResource(R.string.guide_loading), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else if (lines.isEmpty()) {
                        Text(stringResource(R.string.guide_empty, channel.name), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        LazyColumn(
                            state = programmeList,
                            modifier = Modifier.fillMaxSize().onPreviewKeyEvent { e ->
                                e.type == KeyEventType.KeyDown && e.androidKeyCode == AndroidKeyEvent.KEYCODE_DPAD_LEFT &&
                                    runCatching { entryFocus.requestFocus() }.getOrDefault(false)
                            },
                        ) {
                            items(lines, key = { line -> when (line) { is GuideLine.Day -> "d${line.label}"; is GuideLine.Show -> "s${line.entry.startMs}" } }) { line ->
                                when (line) {
                                    is GuideLine.Day -> Text(
                                        line.label,
                                        modifier = Modifier.padding(start = 14.dp, top = 12.dp, bottom = 4.dp),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    is GuideLine.Show -> {
                                        val show = line.entry
                                        val reminderSet = state.reminders.any { it.channelId == channel.id && it.startMs == show.startMs }
                                        fun remind() {
                                            vm.toggleReminder(channel, show, nowMs)
                                            if (!reminderSet && show.startMs > nowMs) askForNotifications()
                                        }
                                        var modifier = Modifier.focusMemory(showKey(show), memory).onFocusChanged { if (it.isFocused) vm.select(channel, show) }
                                        if (show.startMs == anchorStart) modifier = modifier.focusRequester(anchorFocus)
                                        ProgrammeRow(
                                            channel = channel,
                                            show = show,
                                            nowMs = nowMs,
                                            reminderSet = reminderSet,
                                            onClick = {
                                                if (show.startMs > nowMs) {
                                                    remind()
                                                } else {
                                                    when (val action = guideAction(channel, show, nowMs)) {
                                                        GuideAction.PlayLive -> onWatchLive(channel)
                                                        is GuideAction.PlayFrom -> onCatchup(channel, action.startMs)
                                                        is GuideAction.Refused -> vm.notify(resources.getString(action.messageRes, *action.formatArgs.toTypedArray()))
                                                    }
                                                }
                                            },
                                            onLongClick = { remind() },
                                            modifier = modifier,
                                        )
                                    }
                                }
                            }
                        }
                    }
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
private fun ProgrammeRow(
    channel: Channel,
    show: EpgEntry,
    nowMs: Long,
    reminderSet: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier,
) {
    val live = show.isLive(nowMs)
    val past = show.endMs <= nowMs
    val replayable = past && CatchUp.availability(channel, show, nowMs) == Availability.Available
    // Over and not replayable: faded, so what can be played stands out.
    val fade = Modifier.alpha(if (past && !replayable) 0.5f else 1f)
    AppListItem(
        selected = live,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
        leadingContent = { Text(clock(show.startMs), fade.width(84.dp), style = MaterialTheme.typography.labelLarge) },
        headlineContent = { Text(show.title, fade, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = if (live) {
            { ThinProgress(((nowMs - show.startMs).toFloat() / (show.endMs - show.startMs)), Modifier.width(200.dp), color = LocalContentColor.current) }
        } else null,
        trailingContent = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                when {
                    live -> Badge(stringResource(R.string.badge_live))
                    replayable -> {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(stringResource(R.string.badge_catchup), style = MaterialTheme.typography.labelSmall)
                    }
                    reminderSet -> {
                        Icon(Icons.Filled.Notifications, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(stringResource(R.string.guide_reminded), style = MaterialTheme.typography.labelSmall)
                    }
                    !past -> Text(stringResource(R.string.guide_remind), style = MaterialTheme.typography.labelSmall)
                }
            }
        },
    )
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
