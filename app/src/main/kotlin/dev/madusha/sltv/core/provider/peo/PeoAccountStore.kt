package dev.madusha.sltv.core.provider.peo

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.madusha.sltv.core.security.KeystoreCipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

private val Context.peoAuthStore by preferencesDataStore(name = "peo_auth")
private val K_ACCESS = stringPreferencesKey("a")
private val K_REFRESH = stringPreferencesKey("r")
private val K_EXP = longPreferencesKey("exp")
private val K_PHONE = stringPreferencesKey("phone")
private val K_PROFILE = stringPreferencesKey("profile")
private val K_DEVICE = stringPreferencesKey("device")

data class PeoTokens(val access: String, val accessExpMs: Long, val refresh: String?)

/**
 * The user's own PEO TV account session. Only tokens (+ the phone number, for display) are kept, AES-GCM encrypted
 * with a Keystore key; the password is never stored. The device id is a random UUID generated once per install and
 * reused for every sign-in (the web client does the same — its id is a plain v4 UUID).
 */
class PeoAccountStore(private val context: Context) {
    private val cipher = KeystoreCipher("free-tv.peo.v1")
    private val lock = Mutex()
    @Volatile private var loaded = false
    @Volatile private var cached: PeoTokens? = null
    @Volatile var phone: String? = null
        private set
    @Volatile var profileName: String? = null
        private set

    suspend fun tokens(): PeoTokens? {
        load()
        return cached
    }

    suspend fun isSignedIn(): Boolean = tokens() != null

    private suspend fun load() {
        if (loaded) return
        lock.withLock {
            if (loaded) return
            withContext(Dispatchers.IO) {
                val prefs = context.peoAuthStore.data.first()
                val result = runCatching {
                    val access = prefs[K_ACCESS]
                    if (access == null) {
                        null
                    } else {
                        PeoTokens(
                            access = cipher.decrypt(access),
                            accessExpMs = prefs[K_EXP] ?: 0L,
                            refresh = prefs[K_REFRESH]?.let(cipher::decrypt),
                        )
                    }
                }
                cached = result.getOrNull()
                phone = runCatching { prefs[K_PHONE]?.let(cipher::decrypt) }.getOrNull()
                profileName = prefs[K_PROFILE]
                // Stored but undecryptable (Keystore reset / OS restore): behave as signed out.
                if (result.isFailure) clearStored()
            }
            loaded = true
        }
    }

    /** [phone] null = keep the stored one (token refresh). */
    suspend fun save(tokens: PeoTokens, phone: String? = null) = withContext(Dispatchers.IO) {
        context.peoAuthStore.edit {
            it[K_ACCESS] = cipher.encrypt(tokens.access)
            it[K_EXP] = tokens.accessExpMs
            tokens.refresh?.let { r -> it[K_REFRESH] = cipher.encrypt(r) } ?: it.remove(K_REFRESH)
            phone?.let { p -> it[K_PHONE] = cipher.encrypt(p) }
        }
        cached = tokens
        if (phone != null) this@PeoAccountStore.phone = phone
        loaded = true
    }

    suspend fun saveProfile(name: String?) = withContext(Dispatchers.IO) {
        context.peoAuthStore.edit { if (name != null) it[K_PROFILE] = name else it.remove(K_PROFILE) }
        profileName = name
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        clearStored()
        cached = null
        phone = null
        profileName = null
        loaded = true
    }

    private suspend fun clearStored() {
        context.peoAuthStore.edit {
            it.remove(K_ACCESS)
            it.remove(K_REFRESH)
            it.remove(K_EXP)
            it.remove(K_PHONE)
            it.remove(K_PROFILE)
        }
    }

    suspend fun deviceId(): String = withContext(Dispatchers.IO) {
        context.peoAuthStore.data.first()[K_DEVICE]?.let { return@withContext it }
        val id = UUID.randomUUID().toString()
        context.peoAuthStore.edit { it[K_DEVICE] = id }
        id
    }
}
