package dev.madusha.sltv.core.network

import android.os.SystemClock
import dev.madusha.sltv.BuildConfig
import dev.madusha.sltv.core.util.await
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.decodeFromStream
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class ApiException(val code: Int, message: String) : IOException(message)

/** Thin suspend wrapper over OkHttp that returns raw JSON; typed/tolerant mapping happens in parse/. */
class ApiClient(
    private val client: OkHttpClient,
    private val json: Json,
    private val base: HttpUrl,
    private val diagnostics: DiagnosticsStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlight = HashMap<String, kotlinx.coroutines.Deferred<JsonElement>>()
    private val lock = Mutex()

    /** Identical concurrent GETs (guide + player + search asking for the same thing) share ONE request. */
    suspend fun get(
        label: String,
        path: String,
        query: Map<String, String> = emptyMap(),
        /** true = `Cache-Control: no-cache`: still sends If-None-Match, so an unchanged resource costs a 304, not a body. */
        forceRefresh: Boolean = false,
        /** For a provider with its own session (PEO): the caller acquires the token before enqueuing the call. */
        bearer: String? = null,
    ): JsonElement {
        val url = base.newBuilder().addPathSegments(path).apply {
            query.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        val key = url.toString() + if (forceRefresh) "#r" else ""
        val request = Request.Builder().url(url).get().apply {
            if (forceRefresh) cacheControl(CacheControl.FORCE_NETWORK)
            bearer?.let { header("Authorization", "Bearer $it") }
        }.build()
        val call = lock.withLock {
            inFlight.getOrPut(key) {
                scope.async { execute(label, request) }
                    .also { d -> d.invokeOnCompletion { scope.launch { lock.withLock { inFlight.remove(key) } } } }
            }
        }
        return call.await()
    }

    suspend fun post(label: String, path: String, body: JsonElement, bearer: String? = null, query: Map<String, String> = emptyMap()): JsonElement {
        val url = base.newBuilder().addPathSegments(path).apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        val payload = json.encodeToString(JsonElement.serializer(), body).toRequestBody(JSON)
        return execute(label, Request.Builder().url(url).post(payload).apply { bearer?.let { header("Authorization", "Bearer $it") } }.build())
    }

    private suspend fun execute(label: String, request: Request): JsonElement = withContext(Dispatchers.IO) {
        val start = SystemClock.elapsedRealtime()
        try {
            client.newCall(request).await().use { response ->
                val ms = SystemClock.elapsedRealtime() - start
                val body = response.body // non-null in OkHttp 5
                if (!response.isSuccessful) {
                    if (BuildConfig.DEBUG) android.util.Log.w("StreamHttp", "API ${request.method} ${request.url.encodedPath} -> ${response.code} (${ms}ms)")
                    diagnostics.recordFailure(label, request.method, request.url, response.code, ms, "HTTP ${response.code}")
                    throw ApiException(response.code, "HTTP ${response.code}")
                }
                // Decode straight from the byte stream: a 600 KB EPG page no longer exists as byte[] + String + tree at once.
                val source = body.source()
                @OptIn(ExperimentalSerializationApi::class)
                val element: JsonElement = if (source.exhausted()) {
                    JsonNull // 204 / empty 2xx: "no data"
                } else {
                    try {
                        json.decodeFromStream(JsonElement.serializer(), source.inputStream())
                    } catch (e: SerializationException) {
                        diagnostics.recordFailure(label, request.method, request.url, response.code, ms, "Malformed JSON")
                        throw IOException("Malformed JSON in the response from ${request.url.host}", e)
                    }
                }
                val via = when { response.networkResponse == null -> "cache"; response.cacheResponse != null -> "304"; else -> "net" }
                diagnostics.record(label, request.method, request.url, response.code, ms, element, via)
                element
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: IOException) {
            if (BuildConfig.DEBUG) android.util.Log.w("StreamHttp", "API ${request.method} ${request.url.encodedPath} FAILED: ${e.javaClass.simpleName}")
            diagnostics.recordFailure(label, request.method, request.url, null, SystemClock.elapsedRealtime() - start, e.javaClass.simpleName)
            throw e
        }
    }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
