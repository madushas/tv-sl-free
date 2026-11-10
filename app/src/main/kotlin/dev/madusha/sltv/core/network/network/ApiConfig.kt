package dev.madusha.sltv.core.network

import okhttp3.HttpUrl

import okhttp3.HttpUrl.Companion.toHttpUrl


object ApiConfig {
    /** Documented as interchangeable; HostFailoverInterceptor tries the next one on connect failure. */
    val HOSTS = listOf("api1.viu.lk", "api3.viu.lk")
    val BASE: HttpUrl = "https://${HOSTS.first()}/".toHttpUrl()
    const val OPERATOR = "default"

    /** Public client key required by the global image endpoints (images, concurrency). */
    const val ACCESS_KEY = "WkVjNWNscFhORDBLCg=="

    const val LOGIN_PATH = "api/client/v2/global/login"

    /**
     * VERIFIED (curl replay, 2026-10-31/11-01): login_type "Mac" with a 16-hex device
     * uid already registered to the account signs in silently; unknown uid gets 401
     * code 3010. This is the flow the official TV app uses. A username/password path
     * may exist for app accounts but is not usable for this account, so the login
     * screen shows it as the visible default with device-ID sign-in as the working
     * flow (see LoginScreen).
     */
    const val LOGIN_TYPE = "Mac"

    /**
     * VERIFIED (curl replay, 2026-11-01): POST this with {"refresh_token": "<jwt>"}
     * returns a fresh token pair (the v1 path answers "invalid refresh token" - use v2).
     * 401 recovery is fully automatic via SessionManager.
     */
    const val REFRESH_PATH = "api/client/v2/global/refresh"
}
