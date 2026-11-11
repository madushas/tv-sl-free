package dev.madusha.sltv.core.network

import dev.madusha.sltv.core.network.parse.ShapeRedactor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl


data class ApiCallRecord(
    val label: String,
    val method: String,
    val urlShape: String,
    val status: Int?,
    val ms: Long,
    val error: String?,
    /** Keys + value types only — never values. */
    val shape: String?,
    val atMs: Long,
    /** "net" | "cache" (served from the HTTP cache, no network) | "304" (revalidated, no body). */
    val via: String = "net",
)

/** Rolling performance counters shown in Settings diagnostics (no values or identifiers). */
data class PerfSnapshot(
    val requests: Int = 0,
    val fromCache: Int = 0,
    val notModified: Int = 0,
    /** Zap start → player READY. */
    val zapMs: List<Long> = emptyList(),
    /** Zap start → play() called (debounce + link). */
    val linkMs: List<Long> = emptyList(),
    /** play() called → READY (manifest, first segment, decoder). */
    val loadMs: List<Long> = emptyList(),
    /** READY → first rendered video frame. */
    val frameMs: List<Long> = emptyList(),
) {
    val cacheHitPercent: Int get() = if (requests == 0) 0 else (100 * (fromCache + notModified)) / requests
    val medianZapMs: Long? get() = median(zapMs)
    val p90ZapMs: Long? get() = zapMs.sorted().let { if (it.isEmpty()) null else it[(it.size * 9 / 10).coerceAtMost(it.size - 1)] }
    val medianLinkMs: Long? get() = median(linkMs)
    val medianLoadMs: Long? get() = median(loadMs)
    val medianFrameMs: Long? get() = median(frameMs)

    private fun median(l: List<Long>): Long? = l.sorted().let { if (it.isEmpty()) null else it[it.size / 2] }
}

/** In-memory only (never persisted). Holds the latest call per label for Settings -> Diagnostics. */
class DiagnosticsStore {
    private val _records = MutableStateFlow<Map<String, ApiCallRecord>>(emptyMap())
    val records: StateFlow<Map<String, ApiCallRecord>> = _records.asStateFlow()

    private val _perf = MutableStateFlow(PerfSnapshot())
    val perf: StateFlow<PerfSnapshot> = _perf.asStateFlow()

    fun recordZap(ms: Long) = _perf.update { it.copy(zapMs = (it.zapMs + ms).takeLast(20)) }

    /** Where a zap spends its time: [linkMs] before play(), [loadMs] from play() to READY. */
    fun recordZapPhases(linkMs: Long, loadMs: Long) =
        _perf.update { it.copy(linkMs = (it.linkMs + linkMs).takeLast(20), loadMs = (it.loadMs + loadMs).takeLast(20)) }

    fun recordFirstFrame(ms: Long) = _perf.update { it.copy(frameMs = (it.frameMs + ms).takeLast(20)) }

    // Rolling focus log (newest last) so "focus goes somewhere and bounces back" can be read off the Diagnostics screen.
    private val _focusTrace = MutableStateFlow<List<String>>(emptyList())
    val focusTrace: StateFlow<List<String>> = _focusTrace.asStateFlow()

    fun focus(tag: String) = _focusTrace.update { (it + "${System.currentTimeMillis() % 100_000} $tag").takeLast(40) }

    fun record(label: String, method: String, url: HttpUrl, status: Int, ms: Long, body: JsonElement?, via: String = "net") =
        put(ApiCallRecord(label, method, shape(url), status, ms, null, body?.let { ShapeRedactor.skeleton(it) }, now(), via))

    fun recordFailure(label: String, method: String, url: HttpUrl, status: Int?, ms: Long, error: String) =
        put(ApiCallRecord(label, method, shape(url), status, ms, error, null, now()))

    /** A non-HTTP diagnostic line (e.g. how many programmes the guide parser recognised). */
    fun note(label: String, text: String) =
        put(ApiCallRecord(label, "NOTE", "-", 200, 0, text, null, now(), "note"))

    private fun put(r: ApiCallRecord) {
        _records.update { it + (r.label to r) }
        if (r.via != "note" && r.method != "NOTE") {
            _perf.update {
                it.copy(
                    requests = it.requests + 1,
                    fromCache = it.fromCache + if (r.via == "cache") 1 else 0,
                    notModified = it.notModified + if (r.via == "304") 1 else 0,
                )
            }
        }
    }
    private fun now() = System.currentTimeMillis()

    /** Host + path with id-like segments masked, query parameter names only. */
    private fun shape(url: HttpUrl): String {
        val path = url.pathSegments.filter { it.isNotEmpty() }.joinToString("/") {
            if (it.all(Char::isDigit) || (it.length > 3 && it.any(Char::isDigit))) "{id}" else it
        }
        val q = url.queryParameterNames.joinToString(",")
        return "${url.host}/$path" + if (q.isNotEmpty()) "?[$q]" else ""
    }
}
