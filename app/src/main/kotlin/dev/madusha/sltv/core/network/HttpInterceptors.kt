package dev.madusha.sltv.core.network

import dev.madusha.sltv.core.auth.SessionManager
import dev.madusha.sltv.core.auth.TokenStore
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.UnknownHostException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Authenticator
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

/** Reads the in-memory token snapshot — never blocks on disk. */
class AuthInterceptor(private val tokens: TokenStore) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val token = tokens.current?.accessToken ?: return chain.proceed(chain.request())
        return chain.proceed(chain.request().newBuilder().header("Authorization", "Bearer $token").build())
    }
}

/** On 401: single-flight refresh (or session expiry) via SessionManager, then one retry. */
class TokenAuthenticator(private val sessions: SessionManager) : Authenticator {
    override fun authenticate(route: Route?, response: Response): Request? {
        val failed = response.request.header("Authorization")?.removePrefix("Bearer ") ?: return null
        if (generateSequence(response) { it.priorResponse }.count() > 2) return null
        // Bounded: a stuck refresh must not park this OkHttp thread forever. On timeout the 401 is returned as-is.
        val fresh = runBlocking { withTimeoutOrNull(REFRESH_TIMEOUT_MS) { sessions.onUnauthorized(failed) } } ?: return null
        return response.request.newBuilder().header("Authorization", "Bearer $fresh").build()
    }

    private companion object {
        /** One refresh is already bounded by the 20 s call timeout; this caps the whole refresh → sign-in chain. */
        const val REFRESH_TIMEOUT_MS = 30_000L
    }
}

/**
 * Sends one consistent, real-Android-TV-shaped User-Agent on every request — API,
 * CDN, licence server and logos all share [AppContainer.baseHttp], so this covers
 * everything. VERIFIED not required today (curl UA passed every endpoint replay);
 * kept as hardening in case the middleware starts gating on it.
 */
class UserAgentInterceptor(private val userAgent: String) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response =
        chain.proceed(chain.request().newBuilder().header("User-Agent", userAgent).build())
}

/**
 * Three-stage resolver that keeps the app working on hostile networks:
 *  1. pinned hosts (api1/2/3.viu.lk — VERIFIED serving the full API from 123.231.2.134/135/136),
 *  2. the system resolver,
 *  3. DNS-over-HTTPS against 1.1.1.1 (IP-literal — needs no DNS itself) with a short timeout,
 *     so CDN hosts like bpcdncs3.dialog.lk still resolve when the router's upstreams are dead
 *     (observed live 2026-11-02: NextDNS unreachable through the VPN while IP routing was fine).
 * Successful answers are cached for 5 minutes to keep zapping fast.
 */
class ResilientDns(private val pinned: Map<String, List<InetAddress>>) : Dns {

    private companion object {
        val regexA = Regex("\"data\"\\s*:\\s*\"(\\d{1,3}(?:\\.\\d{1,3}){3})\"")
        const val CACHE_TTL_MS = 5 * 60_000L

        /** Daemon pool for bounded system-DNS lookups. Was a SINGLE thread: parallel lookups (API + CDN + logos)
         *  queued behind each other and a dead resolver stacked 2 s timeouts per request. */
        val systemExecutor: java.util.concurrent.ExecutorService = java.util.concurrent.Executors.newCachedThreadPool { r ->
            Thread(r, "dns-system-lookup").apply { isDaemon = true }
        }
    }

    private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<InetAddress>>>()
    private val doh = OkHttpClient.Builder()
        .connectTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    override fun lookup(hostname: String): List<InetAddress> {
        pinned[hostname]?.let { return it }
        cache[hostname]?.let { (at, addrs) ->
            if (System.currentTimeMillis() - at < CACHE_TTL_MS && addrs.isNotEmpty()) return addrs
        }
        // System resolver, bounded: a dead upstream can block for many seconds.
        val system = try {
            val f = systemExecutor.submit<List<InetAddress>> { Dns.SYSTEM.lookup(hostname) }
            try { f.get(2, java.util.concurrent.TimeUnit.SECONDS) } finally { f.cancel(true) }
        } catch (e: Exception) { null }
        if (!system.isNullOrEmpty()) { cache[hostname] = System.currentTimeMillis() to system; return system }
        // DoH via Cloudflare JSON API (https://developers.cloudflare.com/1.1.1.1/ip-endpoints/)
        for (resolver in listOf("1.1.1.1", "8.8.8.8")) {
            runCatching {
                doh.newCall(
                    okhttp3.Request.Builder()
                        .url("https://$resolver/dns-query?name=$hostname&type=A")
                        .header("accept", "application/dns-json")
                        .build()
                ).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val body = resp.body.string()
                    val addrs = regexA.findAll(body).mapNotNull { m ->
                        runCatching { InetAddress.getByName(m.groupValues[1]) }.getOrNull()
                    }.toList()
                    if (addrs.isNotEmpty()) { cache[hostname] = System.currentTimeMillis() to addrs; return addrs }
                }
            }
        }
        throw UnknownHostException("Unable to resolve $hostname (system DNS and DoH both failed)")
    }
}

/**
 * Retries a request against the other documented API host when the first is unreachable.
 * Only transport failures trigger it — HTTP error responses are returned as-is.
 * POSTs only fail over on errors where the request provably never left the device.
 */
class HostFailoverInterceptor(private val hosts: List<String>) : Interceptor {
    @Volatile private var preferred: String = hosts.first()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host !in hosts) return chain.proceed(request)
        val order = listOf(preferred) + hosts.filter { it != preferred }
        var last: IOException? = null
        for (host in order) {
            try {
                val response = chain.proceed(request.newBuilder().url(request.url.newBuilder().host(host).build()).build())
                preferred = host
                return response
            } catch (e: IOException) {
                if (chain.call().isCanceled()) throw e
                last = e
                val safeToRetry = request.method == "GET" || e is ConnectException || e is UnknownHostException
                if (!safeToRetry) throw e
            }
        }
        throw last ?: IOException("No API host reachable")
    }
}
