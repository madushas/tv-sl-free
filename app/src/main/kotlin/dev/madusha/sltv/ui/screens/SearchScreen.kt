package dev.madusha.sltv.ui.screens

import dev.madusha.sltv.ui.theme.AppShape
import coil3.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import dev.madusha.sltv.ui.components.AppListItem
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.madusha.sltv.AppContainer
import dev.madusha.sltv.R
import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.EpgEntry
import dev.madusha.sltv.ui.appViewModel
import dev.madusha.sltv.ui.components.Badge
import dev.madusha.sltv.ui.components.ScreenHeader
import dev.madusha.sltv.ui.components.ToastHost
import dev.madusha.sltv.ui.components.TvTextField
import dev.madusha.sltv.ui.theme.LocalAppPalette
import dev.madusha.sltv.ui.theme.Dimens
import dev.madusha.sltv.ui.util.dayTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One programme hit with the channel it belongs to: the row needs both to play or replay it. */
data class ProgrammeHit(val channel: Channel, val entry: EpgEntry)

data class SearchResults(
    val channels: List<Channel> = emptyList(),
    val programmes: List<ProgrammeHit> = emptyList(),
) {
    val isEmpty: Boolean get() = channels.isEmpty() && programmes.isEmpty()
}

/**
 * The matching rules, kept pure so they are tested: a channel matches by name (case-insensitive) or
 * its exact number, a programme by title. A blank query matches nothing (the screen shows a hint).
 * Programmes of channels outside the visible lineup are dropped, so hidden channels never surface.
 */
internal fun searchResults(query: String, channels: List<Channel>, guide: List<EpgEntry>): SearchResults {
    val q = query.trim()
    if (q.isEmpty()) return SearchResults()
    val byId = channels.associateBy { it.id }
    return SearchResults(
        channels = channels.filter { it.name.contains(q, ignoreCase = true) || it.number?.toString() == q },
        programmes = guide
            .filter { byId.containsKey(it.channelId) && it.title.contains(q, ignoreCase = true) }
            .sortedBy { it.startMs }
            .map { ProgrammeHit(byId.getValue(it.channelId), it) },
    )
}

/** What the screen draws: the last results, and whether a newer query is still being searched. */
data class SearchUi(
    val results: SearchResults = SearchResults(),
    val searching: Boolean = false,
)

/**
 * Client-side search over the visible lineup and the cached guide window. The window is mapped off
 * the main thread (the Guide does the same) and fetched once on open, so programme search also works
 * on a fresh install where the Guide was never browsed.
 */
class SearchViewModel(private val c: AppContainer) : ViewModel() {
    private val _query = MutableStateFlow("")

    /** The last typed query; the screen seeds its text field from it when it comes back. */
    val query: String get() = _query.value

    private val _ui = MutableStateFlow(SearchUi())
    val ui: StateFlow<SearchUi> = _ui.asStateFlow()
    private var job: Job? = null

    init {
        viewModelScope.launch {
            c.channels.channels.filterNotNull().first()
            val lineup = c.channels.lineupIds
            // Cache-first: chunks already fresh return at once. Failures stay quiet here; the Guide owns Retry.
            c.epg.ensure(lineup, lineup, false)
            if (_query.value.isNotBlank()) guardedSearch()
        }
    }

    /** Debounced: one window read per pause in typing, not one per letter. */
    fun onQueryChange(q: String) {
        _query.value = q
        job?.cancel()
        if (q.isBlank()) {
            _ui.value = SearchUi()
            return
        }
        // Keep the last results on screen while the next query is debounced.
        _ui.update { it.copy(searching = true) }
        job = viewModelScope.launch {
            delay(200)
            guardedSearch()
        }
    }

    private suspend fun guardedSearch() {
        try {
            search()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A failed read leaves the previous results in place; the Guide owns the retry path.
        } finally {
            _ui.update { it.copy(searching = false) }
        }
    }

    private suspend fun search() {
        val q = _query.value
        val list = c.channels.channels.filterNotNull().first()
        val (from, to) = c.epg.gridWindow()
        val guide = c.epg.window(c.channels.lineupIds, from, to)
        val results = withContext(Dispatchers.Default) { searchResults(q, list, guide) }
        _ui.update { it.copy(results = results) }
    }
}

/**
 * Global search: channels by name or number, programmes by title across the guide window.
 * A channel row plays live; a programme row plays live when airing and offers catch-up under
 * the same rules as the Guide (one shared decision, [guideAction]).
 */
@Composable
fun SearchScreen(onChannelSelected: (Channel) -> Unit, onCatchup: (Channel, Long) -> Unit) {
    val vm = appViewModel { SearchViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var text by remember { mutableStateOf(vm.query) }
    var toast by remember { mutableStateOf<String?>(null) }
    val nowMs by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(60_000)
            value = System.currentTimeMillis()
        }
    }

    Box(Modifier.fillMaxSize().padding(start = 16.dp, end = Dimens.SafeH, top = Dimens.SafeV, bottom = Dimens.SafeV)) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeader(stringResource(R.string.search_title), subtitle = stringResource(R.string.search_subtitle))
            TvTextField(
                value = text,
                onValueChange = { text = it; vm.onQueryChange(it) },
                label = stringResource(R.string.search_label),
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
            Spacer(Modifier.height(12.dp))
            when {
                text.isBlank() -> Hint(stringResource(R.string.search_hint))
                ui.searching && ui.results.isEmpty -> Hint(stringResource(R.string.search_searching))
                ui.results.isEmpty -> Hint(stringResource(R.string.search_no_matches, text))
                else -> ResultsList(ui.results, nowMs, onChannelSelected, onCatchup, context) { toast = it }
            }
        }
        ToastHost(
            message = toast,
            onTimeout = { toast = null },
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
        )
    }
}

@Composable
private fun ResultsList(
    results: SearchResults,
    nowMs: Long,
    onChannelSelected: (Channel) -> Unit,
    onCatchup: (Channel, Long) -> Unit,
    context: Context,
    onRefused: (String) -> Unit,
) {
    val palette = LocalAppPalette.current
    LazyColumn(Modifier.fillMaxSize().focusRestorer()) {
        if (results.channels.isNotEmpty()) {
            item(key = "channels", contentType = "heading") { SectionLabel(stringResource(R.string.search_section_channels)) }
            items(results.channels, key = { "c${it.id}" }, contentType = { "channel" }) { ch ->
                AppListItem(
                    selected = false,
                    onClick = { onChannelSelected(ch) },
                    leadingContent = { Logo(ch) },
                    headlineContent = { Text(listOfNotNull(ch.number?.toString(), ch.name).joinToString("  "), maxLines = 1) },
                    trailingContent = { Badge(stringResource(R.string.badge_live)) },
                )
            }
        }
        if (results.programmes.isNotEmpty()) {
            item(key = "programmes", contentType = "heading") { SectionLabel(stringResource(R.string.search_section_programmes)) }
            items(
                results.programmes,
                key = { "p${it.entry.channelId}-${it.entry.startMs}" },
                contentType = { "programme" },
            ) { hit ->
                val action = guideAction(hit.channel, hit.entry, nowMs)
                AppListItem(
                    selected = false,
                    onClick = {
                        when (action) {
                            GuideAction.PlayLive -> onChannelSelected(hit.channel)
                            is GuideAction.PlayFrom -> onCatchup(hit.channel, action.startMs)
                            is GuideAction.Refused -> onRefused(context.getString(action.messageRes, *action.formatArgs.toTypedArray()))
                        }
                    },
                    leadingContent = { Logo(hit.channel) },
                    headlineContent = { Text(hit.entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text("${hit.channel.name} · ${dayTime(hit.entry.startMs)}") },
                    trailingContent = {
                        Badge(action.label(), if (action is GuideAction.Refused) palette.warn else palette.live)
                    },
                )
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun Hint(text: String) {
    Text(text, modifier = Modifier.padding(start = 16.dp, top = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Logo(channel: Channel) {
    Box(Modifier.width(72.dp).height(44.dp).background(MaterialTheme.colorScheme.surfaceVariant, AppShape), contentAlignment = Alignment.Center) {
        if (channel.logoUrl != null) {
            AsyncImage(channel.logoUrl, null, Modifier.fillMaxSize().padding(4.dp), contentScale = ContentScale.Fit)
        } else {
            Text(channel.name.take(3), color = MaterialTheme.colorScheme.onSurface)
        }
    }
}
