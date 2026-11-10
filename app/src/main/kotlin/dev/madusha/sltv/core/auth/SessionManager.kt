package dev.madusha.sltv.core.auth

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex

import kotlinx.coroutines.sync.withLock


fun interface TokenRefresher {
    /** Returns a new session, or null when refresh isn't possible. */
    suspend fun refresh(refreshToken: String): Session?
}

fun interface SilentLogin {
    /** Device ("Mac") sign-in with the stored device uid. Returns the new session or null. */
    suspend fun signIn(): Session?
}

/** Coordinates what happens after a 401: refresh → silent device sign-in → end the session. One at a time. */
class SessionManager(
    private val tokens: TokenStore,
    private val refresher: TokenRefresher,
    private val silentLogin: SilentLogin,
) {
    private val mutex = Mutex()
    private val _expired = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val expired: SharedFlow<Unit> = _expired.asSharedFlow()

    /** Returns a token the failed request can be retried with, or null (session ended). */
    suspend fun onUnauthorized(failedToken: String): String? = mutex.withLock {
        val current = tokens.current ?: return null
        if (current.accessToken != failedToken) return current.accessToken // someone already refreshed
        // §1.2: refresh once → else silent device sign-in → else back to the login screen.
        val refreshed = current.refreshToken?.let { rt -> runCatching { refresher.refresh(rt) }.getOrNull() }
            ?: runCatching { silentLogin.signIn() }.getOrNull()?.also { return it.accessToken } // signIn() already saved it
        if (refreshed == null) {
            tokens.clear()
            _expired.tryEmit(Unit)
            return null
        }
        tokens.save(refreshed)
        refreshed.accessToken
    }
}
