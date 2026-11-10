package dev.madusha.sltv.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.ChannelRepository
import dev.madusha.sltv.core.data.EpgRepository
import dev.madusha.sltv.ui.appViewModel
import dev.madusha.sltv.ui.components.TvTextField
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class ProgramHit(val channel: Channel, val title: String, val startMs: Long)
data class SearchResults(val channels: List<Channel> = emptyList(), val programs: List<ProgramHit> = emptyList())

/** Client-side channel filter + a search over the cached guide ("find what's on"). No server search endpoint needed. */
@OptIn(FlowPreview::class)
class SearchViewModel(private val channels: ChannelRepository, private val epg: EpgRepository) : ViewModel() {
    val query = MutableStateFlow("")

    val results: StateFlow<SearchResults> = combine(query.debounce(200), channels.channels) { q, list -> q.trim() to list }
        .map { (q, list) ->
            if (q.isEmpty() || list == null) {
                SearchResults()
            } else {
                val byName = list.filter { it.name.contains(q, ignoreCase = true) || it.number?.toString() == q }
                val byId = list.associateBy { it.id }
                val programs = epg.search(q).mapNotNull { e -> byId[e.channelId]?.let { ProgramHit(it, e.title, e.startMs) } }
                SearchResults(byName, programs)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchResults())
}

@Composable
fun SearchScreen(onChannelSelected: (Channel) -> Unit) {
    val vm = appViewModel { SearchViewModel(it.channels, it.epg) }
    val results by vm.results.collectAsStateWithLifecycle()
    var text by remember { mutableStateOf(vm.query.value) }

    Column(Modifier.fillMaxSize().padding(32.dp)) {
        TvTextField(
            value = text,
            onValueChange = { text = it; vm.query.value = it },
            label = "Search channels and programmes",
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        )
        if (text.isNotBlank() && results.channels.isEmpty() && results.programs.isEmpty()) {
            Text(
                "Nothing matches \"$text\".",
                modifier = Modifier.padding(top = 16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn(Modifier.padding(top = 16.dp)) {
            items(results.channels, key = { "c${it.id}" }) { ch ->
                ListItem(
                    selected = false,
                    onClick = { onChannelSelected(ch) },
                    headlineContent = { Text(listOfNotNull(ch.number?.toString(), ch.name).joinToString("  ")) },
                )
            }
            items(results.programs, key = { "p${it.channel.id}-${it.startMs}" }) { hit ->
                ListItem(
                    selected = false,
                    onClick = { onChannelSelected(hit.channel) },
                    headlineContent = { Text(hit.title) },
                    supportingContent = { Text("${hit.channel.name} · ${clock(hit.startMs)}") },
                )
            }
        }
    }
}

private val clockFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE HH:mm")
private fun clock(ms: Long): String = clockFormat.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
