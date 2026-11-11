package dev.madusha.sltv.core.provider.peo

import dev.madusha.sltv.core.network.ApiClient
import dev.madusha.sltv.core.network.ApiException
import dev.madusha.sltv.core.network.CacheControlInterceptor
import dev.madusha.sltv.core.network.DiagnosticsStore
import dev.madusha.sltv.core.network.parse.TimeParser
import dev.madusha.sltv.core.network.parse.findKey
import dev.madusha.sltv.core.network.parse.string
import dev.madusha.sltv.core.util.await
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Cache
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.util.concurrent.TimeUnit

/**
 * Anonymous guest session. No account or login UI is involved. Access tokens last ~15 min: refresh a minute early,
 * via the refresh token, else a new guest. NEVER touches /auth/v2/login (password) — repeated calls lock accounts (423).
 */
class PeoSession(
    private val http: OkHttpClient,
    private val json: Json,
    private val deviceId: String,
    private val userAgent: String,
) {
    private val lock = Mutex()
    @Volatile private var access: String? = null
    @Volatile private var accessExpMs = 0L
    private var refreshToken: String? = null

    suspend fun accessToken(): String = lock.withLock {
        val now = System.currentTimeMillis()
        access?.takeIf { now < accessExpMs - SKEW_MS }?.let { return it }
        val rt = refreshToken
        if (rt != null && runCatching { request("auth/v2/token", buildJsonObject { put("refreshToken", rt) }) }.isSuccess) {
            return access ?: error("PEO token missing")
        }
        request("auth/v2/guest", buildJsonObject {
            put("deviceId", deviceId)
            put("deviceName", "PEO MOBILE on Android")
            put("platform", "ANDROID")
            put("appVersion", PeoApiConfig.APP_VERSION)
            put("platformVersion", "14")
        })
        access ?: error("PEO guest token missing")
    }

    /** A 403 from the catalogue = expired/invalid token (not a network block): next call re-authenticates. */
    fun invalidate() {
        accessExpMs = 0
    }

    private suspend fun request(path: String, body: JsonObject) {
        val req = Request.Builder()
            .url(PeoApiConfig.AUTH.newBuilder().addPathSegments(path).build())
            .header("X-Tenant-Id", PeoApiConfig.TENANT_ID)
            .header("User-Agent", userAgent)
            .post(json.encodeToString(JsonObject.serializer(), body).toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(req).await().use { r ->
            if (!r.isSuccessful) throw ApiException(r.code, "PEO auth HTTP ${r.code}")
            val root = json.parseToJsonElement(r.body.string())
            val tokens = (root.findKey("tokens") as? JsonObject) ?: error("PEO auth: no tokens object in the response")
            access = tokens.string("accessToken") ?: error("PEO auth: no accessToken")
            accessExpMs = tokens.string("accessTokenExpiresAt")?.let(TimeParser::parse) ?: (System.currentTimeMillis() + 10 * 60_000L)
            refreshToken = tokens.string("refreshToken") ?: refreshToken
        }
    }

    private companion object {
        const val SKEW_MS = 60_000L
    }
}

/** Adds tenant + bearer to every catalogue/EPG call (blocking is fine: runs on OkHttp's own thread). */
class PeoHeadersInterceptor(private val session: PeoSession, private val userAgent: String) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val token = runBlocking { session.accessToken() }
        return chain.proceed(
            chain.request().newBuilder()
                .header("X-Tenant-Id", PeoApiConfig.TENANT_ID)
                .header("User-Agent", userAgent)
                .header("Authorization", "Bearer $token")
                .build(),
        )
    }
}

/** PEO's two API hosts on one OkHttp client (shared pool/cache/DNS with the rest of the app). */
class PeoClients(
    private val baseHttp: OkHttpClient,
    cache: Cache,
    json: Json,
    diagnostics: DiagnosticsStore,
    deviceId: String,
    private val userAgent: String,
) {
    val session = PeoSession(baseHttp, json, deviceId, userAgent)

    private val client: OkHttpClient = baseHttp.newBuilder()
        .cache(cache)
        .addInterceptor(PeoHeadersInterceptor(session, userAgent))
        .addNetworkInterceptor(CacheControlInterceptor())
        .callTimeout(25, TimeUnit.SECONDS)
        .build()

    val screen = ApiClient(client, json, PeoApiConfig.SCREEN, diagnostics)
    val details = ApiClient(client, json, PeoApiConfig.DETAILS, diagnostics)

    /**
     * Diagnostics only: one GET of a stream manifest, reporting just the status ("HTTP 200") or the exception name.
     * Used once per run to learn whether past-programme (replay) streams are open to this guest session. Never throws.
     */
    suspend fun probe(url: String, withGuestToken: Boolean): String = try {
        val b = Request.Builder().url(url).header("User-Agent", userAgent)
        if (withGuestToken) {
            b.header("Authorization", "Bearer ${session.accessToken()}").header("X-Tenant-Id", PeoApiConfig.TENANT_ID)
        }
        baseHttp.newCall(b.build()).await().use { "HTTP ${it.code}" }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        e.javaClass.simpleName
    }

    /** Refresh once on 403 and retry once — never loop. */
    suspend fun <T> retryOn403(block: suspend () -> T): T = try {
        block()
    } catch (e: ApiException) {
        if (e.code == 403) {
            session.invalidate()
            block()
        } else {
            throw e
        }
    }
}
