package dev.madusha.sltv.ui.screens

import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource
import dev.madusha.sltv.AppContainer
import dev.madusha.sltv.R

/**
 * Turns a playback failure into a one-line explanation and records it in Diagnostics (status only).
 * E.g. "licence server HTTP 403" means the DRM token was rejected.
 */
internal fun describePlaybackError(c: AppContainer, e: PlaybackException): String {
    val http = generateSequence<Throwable>(e) { it.cause }.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()
    val dns = generateSequence<Throwable>(e) { it.cause }.filterIsInstance<java.net.UnknownHostException>().firstOrNull()
    if (dns != null) {
        c.diagnostics.recordFailure("playback", "GET", c.baseUrlForDiagnostics, 0, 0, "DNS resolution failed: " + (dns.message ?: "unknown host"))
        return c.app.getString(R.string.playback_dns_failed)
    }
    val where = when {
        e.errorCode in 6000..6999 -> c.app.getString(R.string.playback_where_licence)
        http != null -> c.app.getString(R.string.playback_where_server)
        else -> c.app.getString(R.string.playback_where_playback)
    }
    val detail = http?.let { c.app.getString(R.string.playback_http_detail, it.responseCode) } ?: ""
    c.diagnostics.recordFailure("playback", "GET", c.baseUrlForDiagnostics, http?.responseCode, 0, "${e.errorCodeName}$detail")
    return c.app.getString(R.string.playback_failed, where, detail, e.errorCodeName)
}
