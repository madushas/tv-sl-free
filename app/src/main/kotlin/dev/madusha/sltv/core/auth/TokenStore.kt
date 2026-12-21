package dev.madusha.sltv.core.auth

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.madusha.sltv.BuildConfig
import dev.madusha.sltv.core.security.KeystoreCipher
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private val Context.authStore by preferencesDataStore(name = "auth")
private val K_ACCESS = stringPreferencesKey("a")
private val K_REFRESH = stringPreferencesKey("r")
private val K_USER = longPreferencesKey("u")
private val K_DEVICE = stringPreferencesKey("device_id")
private val K_DEVICE_CLASS = stringPreferencesKey("device_class")

data class Session(val accessToken: String, val refreshToken: String?, val userId: Long)

/**
 * Tokens are AES-GCM encrypted with a Keystore key before they touch DataStore.
 * [current] is an in-memory snapshot so OkHttp interceptors never block on disk.
 */
class TokenStore(private val context: Context) {
    private val cipher = KeystoreCipher("free-tv.auth.v1")
    private val _session = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = _session.asStateFlow()
    val current: Session? get() = _session.value

    suspend fun load(): Session? = withContext(Dispatchers.IO) {
        val prefs = context.authStore.data.first()
        val loaded = runCatching {
            val access = prefs[K_ACCESS]
            val user = prefs[K_USER]
            if (access == null || user == null) null
            else Session(cipher.decrypt(access), prefs[K_REFRESH]?.let(cipher::decrypt), user)
        }.getOrNull()
        // Stored but undecryptable (Keystore reset / OS restore): behave as signed out.
        if (loaded == null && prefs[K_ACCESS] != null) clear()
        _session.value = loaded
        loaded
    }

    suspend fun save(session: Session) = withContext(Dispatchers.IO) {
        context.authStore.edit {
            it[K_ACCESS] = cipher.encrypt(session.accessToken)
            session.refreshToken?.let { r -> it[K_REFRESH] = cipher.encrypt(r) } ?: it.remove(K_REFRESH)
            it[K_USER] = session.userId
        }
        _session.value = session
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        _session.value = null
        context.authStore.edit {
            it.remove(K_ACCESS)
            it.remove(K_REFRESH)
            it.remove(K_USER)
        }
    }

    /** Stable per-install id (survives logout; the old scaffold regenerated it every launch).
     *
     * Resolution order:
     *  1. an explicit override saved from Settings / device-ID sign-in (setDeviceId)
     *  2. BuildConfig.DEFAULT_DEVICE_ID — per-machine seed from gradle.properties
     *     (DIALOGTV_DEVICE_ID; debug builds only), e.g. the uid of a TV already
     *     registered to the account
     *  3. a fresh random 16-hex id, persisted
     *
     * VERIFIED: only a REGISTERED uid passes Mac login; a random one gets 401/3010.
     */
    suspend fun deviceId(): String {
        context.authStore.data.first()[K_DEVICE]?.let { return it }
        if (BuildConfig.DEFAULT_DEVICE_ID.isNotBlank() && !BuildConfig.DEFAULT_DEVICE_ID.startsWith("REPLACE")) {
            context.authStore.edit { it[K_DEVICE] = BuildConfig.DEFAULT_DEVICE_ID }
            return BuildConfig.DEFAULT_DEVICE_ID
        }
        val id = newDeviceId()
        context.authStore.edit { it[K_DEVICE] = id }
        return id
    }

    /**
     * Replaces the device identity with a fresh random id (the "Forget this device" action).
     * K_DEVICE is overwritten, never removed, so a debug seed cannot reappear afterwards.
     */
    suspend fun forgetDevice(): String = withContext(Dispatchers.IO) {
        val id = newDeviceId()
        context.authStore.edit { it[K_DEVICE] = id }
        id
    }

    private fun newDeviceId(): String = UUID.randomUUID().toString().replace("-", "").take(16)

    /** "TV" for a TV paired through the official app (default); "STB" for a device linked by our own OTP sign-in. */
    suspend fun deviceClass(): String = context.authStore.data.first()[K_DEVICE_CLASS] ?: "TV"

    suspend fun saveDeviceClass(value: String) {
        context.authStore.edit { it[K_DEVICE_CLASS] = value }
    }

    /** Explicit device uid (16 hex) — used by the device-ID sign-in flow and Settings. */
    suspend fun saveDeviceId(id: String) {
        val normalized = id.trim().lowercase()
        context.authStore.edit { it[K_DEVICE] = normalized }
    }
}
