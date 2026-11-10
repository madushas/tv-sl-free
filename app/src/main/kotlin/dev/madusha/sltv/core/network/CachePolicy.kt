package dev.madusha.sltv.core.network

import okhttp3.Interceptor
import okhttp3.Response


/** What the HTTP cache may do with a response. Pure data so the rules are unit-testable. */
sealed interface CacheRule {
    data object NoStore : CacheRule
    data class MaxAge(val seconds: Int, val immutable: Boolean = false) : CacheRule
}

/**
 * Aggressive, path-based cache rules. The API returns ETag, so once a
 * max-age lapses OkHttp revalidates with If-None-Match and gets a body-less 304.
 * Live/VOD links and POSTs must never be stored (short-lived, signed, account-bound).
 */
object CachePolicy {
    private const val H = CacheTtl.HOUR_S
    private const val D = CacheTtl.DAY_S

    /** PEO TV catalogue and programme detail are static for a day; the guide changes hourly. */
    private fun peoRule(method: String, p: String): CacheRule? = when {
        method != "GET" -> CacheRule.NoStore
        p.startsWith("/screen") || "/api/content-details/by-slug/" in p -> CacheRule.MaxAge(D)
        p.endsWith("/epg/window") -> CacheRule.MaxAge(CacheTtl.PEO_EPG_S)
        else -> null
    }

    fun forRequest(method: String, host: String, encodedPath: String): CacheRule? =
        if (host.endsWith("livestreaminfo.com")) peoRule(method, encodedPath) else forRequest(method, encodedPath)

    fun forRequest(method: String, encodedPath: String): CacheRule? {
        if (method != "GET") return CacheRule.NoStore
        val p = encodedPath
        return when {
            "/live/channels" in p || "/vod/channels/" in p || "/event/channels/" in p ||
                "content_device_concurrency" in p || p.endsWith("/global/login") || p.endsWith("/global/refresh") || p.endsWith("/devices") -> CacheRule.NoStore
            "/global/images/" in p -> CacheRule.MaxAge(CacheTtl.IMAGE_S, immutable = true)
            p.endsWith("/shows/grid") || p.endsWith("/channel_hash") -> CacheRule.MaxAge(CacheTtl.GRID_S)
            p.endsWith("/shows/info") || p.endsWith("/age_ratings") || p.endsWith("/genres") ||
                "/categories/" in p || p.contains("client_translation") -> CacheRule.MaxAge(D)
            p.endsWith("/channels") || p.endsWith("/packages") || p.endsWith("/profiles/") || p.endsWith("/profiles") ||
                p.endsWith("/client_configuration") -> CacheRule.MaxAge(D)
            else -> null
        }
    }
}

/**
 * NETWORK interceptor (sits below OkHttp's cache): rewrites response caching headers per [CachePolicy].
 * Errors are never cached. `Vary` is dropped because every cached URL is already per-user and the
 * bearer token rotates every 12 h — a `Vary: Authorization` would make each rotation a cache miss.
 */
class CacheControlInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        val req = response.request
        val rule = CachePolicy.forRequest(req.method, req.url.host, req.url.encodedPath) ?: return response
        val ok = response.code == 200 || response.code == 304
        val builder = response.newBuilder().removeHeader("Pragma").removeHeader("Expires").removeHeader("Vary")
        return when {
            rule is CacheRule.NoStore || !ok -> builder.header("Cache-Control", "no-store").build()
            rule is CacheRule.MaxAge -> builder
                .header("Cache-Control", "private, max-age=${rule.seconds}" + if (rule.immutable) ", immutable" else "")
                .build()
            else -> response
        }
    }
}

/** For Coil's client: logos/stills are content-addressed by image id, so cache them for 30 days. */
class ImmutableImageInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if ("/global/images/" !in response.request.url.encodedPath || !response.isSuccessful) return response
        return response.newBuilder()
            .removeHeader("Pragma").removeHeader("Expires").removeHeader("Vary")
            .header("Cache-Control", "public, max-age=${CacheTtl.IMAGE_S}, immutable")
            .build()
    }
}
