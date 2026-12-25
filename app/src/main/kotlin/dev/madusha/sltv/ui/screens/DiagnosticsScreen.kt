package dev.madusha.sltv.ui.screens

import dev.madusha.sltv.ui.components.AppListItem
import dev.madusha.sltv.ui.components.AppButton
import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.madusha.sltv.AppContainer
import dev.madusha.sltv.BuildConfig
import dev.madusha.sltv.core.network.ApiCallRecord
import dev.madusha.sltv.core.network.ApiConfig
import dev.madusha.sltv.core.network.PerfSnapshot
import dev.madusha.sltv.core.provider.peo.PeoApiConfig
import dev.madusha.sltv.core.util.await
import dev.madusha.sltv.core.util.stateInUi
import dev.madusha.sltv.platform.PlatformProfile
import dev.madusha.sltv.ui.appViewModel
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.Request

// Developer-facing screen: its labels stay in English on purpose (only user-facing UI copy is localised).

data class HostProbe(val host: String, val reachable: Boolean, val ms: Long, val detail: String)

class DiagnosticsViewModel(private val c: AppContainer) : ViewModel() {
    val calls: StateFlow<List<ApiCallRecord>> = c.diagnostics.records
        .map { it.values.sortedBy(ApiCallRecord::label) }
        .stateInUi(viewModelScope, emptyList())
    val perf: StateFlow<PerfSnapshot> = c.diagnostics.perf
    val focusTrace: StateFlow<List<String>> = c.diagnostics.focusTrace

    private val _storage = MutableStateFlow("Storage: calculating…")
    val storage: StateFlow<String> = _storage.asStateFlow()

    init {
        viewModelScope.launch {
            val usage = c.storage.usage()
            val database = c.app.getDatabasePath("freetv.db").length()
            fun mb(bytes: Long) = "%.1f MB".format(bytes / 1_000_000.0)
            _storage.value = "HTTP cache ${mb(usage.httpBytes)} · images ${mb(usage.imageBytes)} · database ${mb(database)}"
        }
    }

    private val _probes = MutableStateFlow<List<HostProbe>>(emptyList())
    val probes: StateFlow<List<HostProbe>> = _probes.asStateFlow()

    private val _selected = MutableStateFlow<String?>(null)
    val selected: StateFlow<String?> = _selected.asStateFlow()

    fun select(label: String) { _selected.value = label }

    /** Any HTTP response (even 404 on "/") proves the host is reachable and TLS works. */
    fun probeHosts() {
        viewModelScope.launch {
            _probes.value = (if (c.provider.usesWidevine) ApiConfig.HOSTS else PeoApiConfig.HOST_NAMES).map { host ->
                val start = SystemClock.elapsedRealtime()
                try {
                    c.baseHttp.newCall(Request.Builder().url("https://$host/").head().build()).await().use {
                        HostProbe(host, true, SystemClock.elapsedRealtime() - start, "HTTP ${it.code}")
                    }
                } catch (e: IOException) {
                    HostProbe(host, false, SystemClock.elapsedRealtime() - start, e.javaClass.simpleName)
                }
            }
        }
    }
}

@Composable
fun DiagnosticsScreen() {
    val vm = appViewModel { DiagnosticsViewModel(it) }
    val calls by vm.calls.collectAsStateWithLifecycle()
    val probes by vm.probes.collectAsStateWithLifecycle()
    val perf by vm.perf.collectAsStateWithLifecycle()
    val focusTrace by vm.focusTrace.collectAsStateWithLifecycle()
    val storage by vm.storage.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val record = calls.firstOrNull { it.label == selected }

    Row(Modifier.fillMaxSize().padding(32.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        LazyColumn(Modifier.width(460.dp).fillMaxHeight().focusRestorer(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item {
                Text("Diagnostics", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "${PlatformProfile.NAME} · v${BuildConfig.VERSION_NAME} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                AppButton(onClick = vm::probeHosts) { Text("Check API hosts") }
                Text("Performance", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
                Text(
                    "Requests ${perf.requests} · cache/304 ${perf.cacheHitPercent}% (${perf.fromCache}/${perf.notModified})",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    perf.medianZapMs?.let {
                        "Zap to ready: median ${it} ms · p90 ${perf.p90ZapMs} ms · last ${perf.zapMs.last()} ms"
                    } ?: "Zap to ready: no zaps yet",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "Zap phases (median): link+debounce ${perf.medianLinkMs ?: "—"} ms · load→ready ${perf.medianLoadMs ?: "—"} ms · ready→frame ${perf.medianFrameMs ?: "—"} ms",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(storage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(probes, key = { "h-${it.host}" }) { p ->
                Text("${if (p.reachable) "✓" else "✗"} ${p.host} — ${p.detail} (${p.ms} ms)", modifier = Modifier.padding(top = 4.dp))
            }
            item { Text("Last API calls", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp)) }
            if (calls.isEmpty()) item { Text("No calls yet. Use the app, then come back.") }
            items(calls, key = { "c-${it.label}" }) { r ->
                AppListItem(
                    selected = r.label == selected,
                    onClick = { vm.select(r.label) },
                    headlineContent = { Text("${r.label}  ${r.status ?: "—"}  ${r.ms} ms · ${r.via}") },
                    supportingContent = { Text(r.error ?: r.urlShape) },
                )
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxHeight()) {
            item {
                Text(
                    if (record == null) "Select a call to see its response SHAPE." else "${record.label} — response shape (keys and types only, no values)",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            // One Text per line: a single huge Text would be slow to lay out on a weak TV box.
            items((record?.shape ?: "").lines()) { line ->
                Text(line, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            }
            if (record == null) {
                item {
                    Text("Focus trace (newest first; + gained, − lost)", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
                }
                items(focusTrace.asReversed().take(24)) { line ->
                    Text(line, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                }
            }
        }
    }
}
