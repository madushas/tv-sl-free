package dev.madusha.sltv.ui.screens

import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource
import dev.madusha.sltv.AppContainer

/**
 * Turns a playback failure into a one-line explanation and records it in Diagnostics (status only).
 * E.g. "licence server HTTP 403" means the DRM token was rejected.
 */
internal fun describePlaybackError(c: AppContainer, e: PlaybackException): String {
    val http = generateSequence<Throwable>(e) { it.cause }.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()
    val dns = generateSequence<Throwable>(e) { it.cause }.filterIsInstance<java.net.UnknownHostException>().firstOrNull()
    if (dns != null) {
        c.diagnostics.recordFailure("playback", "GET", c.baseUrlForDiagnostics, 0, 0, "DNS resolution failed: " + (dns.message ?: "unknown host"))
        return "Can't resolve the stream host (your network's DNS is down — the app's DoH fallback also failed)."
    }
    val where = when {
        e.errorCode in 6000..6999 -> "licence/DRM"
        http != null -> "server"
        else -> "playback"
    }
    val detail = http?.let { " HTTP ${it.responseCode}" } ?: ""
    c.diagnostics.recordFailure("playback", "GET", c.baseUrlForDiagnostics, http?.responseCode, 0, "${e.errorCodeName}$detail")
    return "Playback failed ($where$detail · ${e.errorCodeName})."
}
