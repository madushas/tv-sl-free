package dev.madusha.sltv.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.madusha.sltv.AppContainer
import dev.madusha.sltv.R
import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.EpgEntry
import dev.madusha.sltv.core.data.replayable
import dev.madusha.sltv.core.provider.TvProvider
import dev.madusha.sltv.core.util.catching
import dev.madusha.sltv.ui.appViewModel
import dev.madusha.sltv.ui.components.ErrorRetry
import dev.madusha.sltv.ui.components.ScreenHeader
import dev.madusha.sltv.ui.theme.Dimens
import dev.madusha.sltv.ui.util.clock
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class RewindUi(
    val channel: Channel? = null,
    val loading: Boolean = false,
    val shows: List<EpgEntry> = emptyList(),
    val error: String? = null,
)

class RewindViewModel(private val c: AppContainer) : ViewModel() {
    val provider: TvProvider = c.provider
    val channels: StateFlow<List<Channel>?> = c.channels.channels

    private val _ui = MutableStateFlow(RewindUi())
    val ui: StateFlow<RewindUi> = _ui.asStateFlow()
    private var job: Job? = null

    /** Focus-driven and debounced: skimming down the channel list must not fetch a guide per row. */
    fun select(channel: Channel, retry: Boolean = false) {
        if (!retry && _ui.value.channel?.id == channel.id) return
        job?.cancel()
        _ui.value = RewindUi(channel = channel, loading = true)
        job = viewModelScope.launch {
            delay(200)
            _ui.value = catching { c.epg.replayable(channel, c.channels.lineupIds) }.fold(
                onSuccess = { RewindUi(channel = channel, shows = it) },
                onFailure = { RewindUi(channel = channel, error = it.message ?: c.app.getString(R.string.rewind_load_failed, channel.name)) },
            )
        }
    }

    /** Retry after a failed fetch: bypasses the debounce and the same-channel guard. */
    fun retry() {
        _ui.value.channel?.let { select(it, retry = true) }
    }
}

private sealed interface RewindRow {
    data class Day(val label: String) : RewindRow
    data class Show(val entry: EpgEntry) : RewindRow
}

/**
 * "Rewind TV": everything that already aired and can be played from the start — channels on the left, the selected
 * channel's programmes on the right, newest first, grouped by day. Replaces the old Search tab.
 */
@Composable
fun RewindScreen(onCatchup: (Channel, Long) -> Unit) {
    val vm = appViewModel { RewindViewModel(it) }
    val channels by vm.channels.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current

    LaunchedEffect(channels) {
        if (vm.ui.value.channel == null) channels?.firstOrNull()?.let(vm::select)
    }

    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = Dimens.SafeH, top = Dimens.SafeV, bottom = Dimens.SafeV)) {
        ScreenHeader(stringResource(R.string.rewind_title), subtitle = stringResource(R.string.rewind_subtitle))
        if (vm.provider == TvProvider.PEO_PUBLIC) {
            Note(stringResource(R.string.rewind_needs_account))
        } else {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                LazyColumn(Modifier.width(300.dp).fillMaxHeight().focusRestorer()) {
                    items(channels.orEmpty(), key = { it.id }) { ch ->
                        ListItem(
                            selected = ui.channel?.id == ch.id,
                            onClick = { vm.select(ch); focusManager.moveFocus(FocusDirection.Right) },
                            modifier = Modifier.onFocusChanged { if (it.isFocused) vm.select(ch) },
                            headlineContent = { Text(listOfNotNull(ch.number?.toString(), ch.name).joinToString("  "), maxLines = 1) },
                        )
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    val channel = ui.channel
                    val error = ui.error
                    when {
                        channels == null -> Note(stringResource(R.string.common_loading_channels))
                        channel == null -> Note(stringResource(R.string.rewind_choose_channel))
                        ui.loading -> Note(stringResource(R.string.rewind_loading_channel, channel.name))
                        error != null -> ErrorRetry(error, onRetry = vm::retry, autoFocus = false)
                        ui.shows.isEmpty() -> Note(stringResource(R.string.rewind_nothing, channel.name))
                        else -> ProgrammeList(channel, ui.shows, onCatchup)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProgrammeList(channel: Channel, shows: List<EpgEntry>, onCatchup: (Channel, Long) -> Unit) {
    val context = LocalContext.current
    val rows = remember(shows) {
        buildList<RewindRow> {
            var last: String? = null
            shows.forEach { e ->
                val label = dayLabel(context, e.startMs)
                if (label != last) { add(RewindRow.Day(label)); last = label }
                add(RewindRow.Show(e))
            }
        }
    }
    LazyColumn(Modifier.fillMaxSize().focusRestorer()) {
        items(rows, key = { r -> when (r) { is RewindRow.Day -> "d${r.label}"; is RewindRow.Show -> "s${r.entry.startMs}" } }) { row ->
            when (row) {
                is RewindRow.Day -> Text(
                    row.label,
                    modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                is RewindRow.Show -> ListItem(
                    selected = false,
                    onClick = { onCatchup(channel, row.entry.startMs) },
                    headlineContent = { Text(row.entry.title, maxLines = 1) },
                    supportingContent = { Text(stringResource(R.string.rewind_time_range, clock(row.entry.startMs), clock(row.entry.endMs), (row.entry.endMs - row.entry.startMs) / 60_000)) },
                )
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, modifier = Modifier.padding(start = 16.dp, top = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun dayLabel(context: android.content.Context, ms: Long): String {
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    val today = LocalDate.now(zone)
    return when (day) {
        today -> context.getString(R.string.guide_today)
        today.minusDays(1) -> context.getString(R.string.guide_yesterday)
        else -> DateTimeFormatter.ofPattern("EEEE d MMM", Locale.getDefault()).format(day)
    }
}
