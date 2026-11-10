package dev.madusha.sltv.core.auth

import android.os.Build
import dev.madusha.sltv.core.db.AppDatabase
import dev.madusha.sltv.core.network.ApiClient
import dev.madusha.sltv.core.network.ApiConfig
import dev.madusha.sltv.core.network.ApiException
import dev.madusha.sltv.core.network.ApiPaths
import dev.madusha.sltv.core.util.catching
import kotlinx.coroutines.withTimeoutOrNull
import dev.madusha.sltv.core.network.dto.DeviceMetadata
import dev.madusha.sltv.core.network.dto.LoginEnvelope
import dev.madusha.sltv.core.network.dto.LoginRequest
import dev.madusha.sltv.core.network.dto.RefreshRequest
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject

sealed interface AuthResult {
    data object Success : AuthResult
    data class Failure(val message: String) : AuthResult
}

/**
 * Sign-in paths, in order of how real they are:
 *
 *  1. **Device ID** — `login_type: "Mac"` with a 16-hex uid registered to the account.
 *     VERIFIED live: silent sign-in for a registered uid; 401 code 3010 otherwise.
 *     This is the flow that works for this account and the one the login screen
 *     offers prominently.
 *  2. **Username/password** — kept in the UI for account-shaped logins, but no
 *     working password path has been observed for this platform. Failure copy
 *     points users at the device-ID flow.
 */
class AuthRepository(
    private val api: ApiClient,
    private val tokens: TokenStore,
    private val db: AppDatabase,
    private val json: Json,
    private val onAccountCleared: suspend () -> Unit = {},
) {
    /** VERIFIED flow: Mac login with the (registered) device uid, empty credentials. */
    suspend fun loginWithDevice(deviceId: String): AuthResult {
        val normalized = deviceId.trim().lowercase()
        if (!normalized.matches(Regex("^[0-9a-f]{16}$"))) {
            return AuthResult.Failure("Device ID must be exactly 16 hex characters (0–9, a–f).")
        }
        tokens.saveDeviceId(normalized)
        val request = LoginRequest(
            loginType = ApiConfig.LOGIN_TYPE,
            device = normalized,
            deviceMetadata = DeviceMetadata(os = "Android ${Build.VERSION.RELEASE}"),
        )
        return exchange(request, rejectedHint = "This device ID isn't registered to an account. Use the ID of a TV already paired with your Dialog account.")
    }

    /** Kept for account-shaped logins. No working password path observed — honest failure copy. */
    suspend fun login(username: String, password: String): AuthResult {
        val request = LoginRequest(
            loginType = ApiConfig.LOGIN_TYPE,
            username = username.trim(),
            password = password,
            device = tokens.deviceId(),
            deviceMetadata = DeviceMetadata(os = "Android ${Build.VERSION.RELEASE}"),
        )
        return exchange(request, rejectedHint = "Sign-in was rejected. If your account has no password, use “Sign in with a device ID instead”.")
    }

    private suspend fun exchange(request: LoginRequest, rejectedHint: String): AuthResult {
        return try {
            val body = api.post("login", ApiConfig.LOGIN_PATH, json.encodeToJsonElement(LoginRequest.serializer(), request))
            val data = json.decodeFromJsonElement(LoginEnvelope.serializer(), body).data
            if (data.isBlocked) return AuthResult.Failure("This account is blocked from signing in.")
            tokens.save(Session(data.accessToken, data.refreshToken, data.userId))
            AuthResult.Success
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            AuthResult.Failure(
                if (e.code == 400 || e.code == 401 || e.code == 403) rejectedHint
                else "The service returned an error (${e.code}). Try again shortly.",
            )
        } catch (e: IOException) {
            AuthResult.Failure("Can't reach the service. Check the TV's network connection.")
        } catch (e: Exception) {
            AuthResult.Failure("Unexpected sign-in response. See Settings → Diagnostics.")
        }
    }

    /** VERIFIED: POST v2/global/refresh {"refresh_token": ...} → fresh pair. */
    suspend fun refresh(refreshToken: String): Session? {
        val body = api.post(
            "refresh",
            ApiConfig.REFRESH_PATH,
            json.encodeToJsonElement(RefreshRequest.serializer(), RefreshRequest(refreshToken)),
        )
        val data = json.decodeFromJsonElement(LoginEnvelope.serializer(), body).data
        return Session(data.accessToken, data.refreshToken ?: refreshToken, data.userId)
    }

    /** §1.2 fallback: re-sign in with the stored device uid. Null if the backend refuses it. */
    suspend fun silentLogin(): Session? {
        val request = LoginRequest(
            loginType = ApiConfig.LOGIN_TYPE,
            device = tokens.deviceId(),
            deviceMetadata = DeviceMetadata(os = "Android ${Build.VERSION.RELEASE}"),
        )
        return if (exchange(request, rejectedHint = "") == AuthResult.Success) tokens.current else null
    }

    suspend fun logout() {
        // Best effort: also revoke the session server-side (the official app does). Never blocks sign-out for long.
        tokens.current?.accessToken?.let { token ->
            withTimeoutOrNull(3_000) { catching { api.post("logout", ApiPaths.LOGOUT, buildJsonObject { }, bearer = token) } }
        }
        tokens.clear()
        wipeAccountCaches()
    }

    /** Entitlements and guide data belong to the account — never leak them to the next sign-in. */
    suspend fun wipeAccountCaches() {
        db.channelDao().clear()
        db.epgDao().clear()
        onAccountCleared() // §7.4: cached API responses are per-account too
    }
}
