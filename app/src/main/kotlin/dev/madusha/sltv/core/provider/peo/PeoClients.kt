package dev.madusha.sltv.core.provider.peo

import dev.madusha.sltv.core.network.ApiClient
import dev.madusha.sltv.core.network.ApiException
import dev.madusha.sltv.core.network.CacheControlInterceptor
import dev.madusha.sltv.core.network.DiagnosticsStore
import dev.madusha.sltv.core.network.UserAgentInterceptor
import dev.madusha.sltv.core.network.parse.TimeParser
import dev.madusha.sltv.core.network.parse.findKey
import dev.madusha.sltv.core.network.parse.string
import dev.madusha.sltv.core.util.await
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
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
 * One PEO session, two modes.
 *  - **Guest** ([account] == null): anonymous guest token, ~15 min, refreshed via the refresh token, else a new guest.
 *    NEVER touches /auth/v2/login.
 *  - **Account** ([account] != null): the user's own tokens from [PeoAccountStore], refreshed via /auth/v2/token.
 *    A refused refresh (4xx) ends the session ([expired] fires, the app returns to the PEO sign-in); a network or
 *    5xx failure keeps it. There is no silent fall-back to a guest — that would hide that the account isn't in use.
 */
class PeoSession(
    private val http: OkHttpClient,
    private val json: Json,
    private val deviceId: String,
    private val userAgent: String,
    private val account: PeoAccountStore? = null,
) {
    private val lock = Mutex()
    @Volatile private var access: String? = null
    @Volatile private var accessExpMs = 0L
    @Volatile private var forceRefresh = false
    private var refreshToken: String? = null

    private val _expired = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Account mode only: the stored session was refused and cleared. */
    val expired: SharedFlow<Unit> = _expired.asSharedFlow()

    suspend fun accessToken(): String = lock.withLock {
        if (account != null) return@withLock accountToken(account)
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
        forceRefresh = true
    }

    private suspend fun accountToken(store: PeoAccountStore): String {
        val t = store.tokens() ?: throw ApiException(401, "Not signed in to PEO TV")
        if (!forceRefresh && System.currentTimeMillis() < t.accessExpMs - SKEW_MS) return t.access
        val rt = t.refresh
        if (rt == null) {
            endSession(store)
            throw ApiException(401, "PEO session ended")
        }
        val req = Request.Builder()
            .url(PeoApiConfig.AUTH.newBuilder().addPathSegments("auth/v2/token").build())
            .header("X-Tenant-Id", PeoApiConfig.TENANT_ID)
            .header("User-Agent", userAgent)
            .post(json.encodeToString(JsonObject.serializer(), buildJsonObject { put("refreshToken", rt) }).toRequestBody(JSON))
            .build()
        return http.newCall(req).await().use { r ->
            // 429 = rate limited, not a verdict on the session.
            if (r.code in 400..499 && r.code != 429) {
                endSession(store)
                throw ApiException(r.code, "PEO session refused (HTTP ${r.code})")
            }
            if (!r.isSuccessful) throw ApiException(r.code, "PEO auth HTTP ${r.code}")
            val fresh = PeoMappers.tokens(json.parseToJsonElement(r.body.string()), prevRefresh = rt)
                ?: throw ApiException(502, "PEO refresh: no tokens in the response")
            store.save(fresh)
            forceRefresh = false
            fresh.access
        }
    }

    private suspend fun endSession(store: PeoAccountStore) {
        store.clear()
        _expired.tryEmit(Unit)
    }

    private suspend fun request(path: String, body: JsonObject) {
        val req = Request.Builder()
            .url(PeoApiConfig.AUTH.newBuilder().addPathSegments(path).build())
            .header("X-Tenant-Id", PeoApiConfig.TENANT_ID)
            .header("User-Agent", userAgent)
            .post(json.encodeToString(JsonObject.serializer(), body).toRequestBody(JSON))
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
        val JSON = "application/json".toMediaType()
    }
}

/**
 * Adds the tenant and user agent to every catalogue/EPG call. The bearer is NOT set here: [PeoApiClient] acquires it
 * on the caller's coroutine before the call is enqueued, so this interceptor never blocks an OkHttp thread on a token.
 */
class PeoHeadersInterceptor(private val userAgent: String) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response =
        chain.proceed(
            chain.request().newBuilder()
                .header("X-Tenant-Id", PeoApiConfig.TENANT_ID)
                .header("User-Agent", userAgent)
                .build(),
        )
}

/** [ApiClient] over the PEO session: the bearer is acquired (and refreshed if needed) in the suspend path, as a header. */
class PeoApiClient(private val api: ApiClient, private val session: PeoSession) {
    suspend fun get(label: String, path: String, forceRefresh: Boolean = false): JsonElement =
        api.get(label, path, forceRefresh = forceRefresh, bearer = session.accessToken())
}

/**
 * PEO's API hosts on one OkHttp client (shared pool/cache/DNS with the rest of the app).
 * With an [account] the client presents the web user agent on every call (the shared client's own UA interceptor would
 * overwrite it, so it is swapped); guest mode keeps the shared client exactly as before.
 */
class PeoClients(
    private val baseHttp: OkHttpClient,
    cache: Cache,
    json: Json,
    diagnostics: DiagnosticsStore,
    deviceId: String,
    private val userAgent: String,
    account: PeoAccountStore? = null,
) {
    private val http: OkHttpClient = if (account == null) {
        baseHttp
    } else {
        baseHttp.newBuilder()
            .apply { interceptors().removeAll { it is UserAgentInterceptor } }
            .addInterceptor(UserAgentInterceptor(userAgent))
            .build()
    }

    val session = PeoSession(http, json, deviceId, userAgent, account)

    private val client: OkHttpClient = http.newBuilder()
        .cache(cache)
        .addInterceptor(PeoHeadersInterceptor(userAgent))
        .addNetworkInterceptor(CacheControlInterceptor())
        .callTimeout(25, TimeUnit.SECONDS)
        .build()

    val screen = PeoApiClient(ApiClient(client, json, PeoApiConfig.SCREEN, diagnostics), session)
    val details = PeoApiClient(ApiClient(client, json, PeoApiConfig.DETAILS, diagnostics), session)

    /** Sign-in / sign-up / password-reset calls (account mode only). */
    val auth: PeoAuthApi? = account?.let { PeoAuthApi(http, json, it, session, diagnostics) }

    /**
     * Diagnostics only: one GET of a stream manifest, reporting just the status ("HTTP 200") or the exception name.
     * Used once per run to learn whether past-programme (replay) streams are open to this session. Never throws.
     */
    suspend fun probe(url: String, withGuestToken: Boolean): String = try {
        val b = Request.Builder().url(url).header("User-Agent", userAgent)
        if (withGuestToken) {
            b.header("Authorization", "Bearer ${session.accessToken()}").header("X-Tenant-Id", PeoApiConfig.TENANT_ID)
        }
        http.newCall(b.build()).await().use { "HTTP ${it.code}" }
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
