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
import dev.madusha.sltv.core.network.dto.OtpLoginRequest
import dev.madusha.sltv.core.network.parse.findKey
import dev.madusha.sltv.core.network.dto.RefreshRequest
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

sealed interface OtpSendResult {
    /** [maskedNumber] is where the SMS went (e.g. "*****2664"); it can differ from the number entered. */
    data class Sent(val maskedNumber: String?) : OtpSendResult
    data class Failed(val message: String) : OtpSendResult
}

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
        tokens.saveDeviceClass("TV") // a uid typed in by hand belongs to a TV paired through the official app
        return exchange(macRequest(normalized), rejectedHint = "This device ID isn't registered to an account. Use the ID of a TV already paired with your Dialog account.")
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

    /** Mac sign-in as the class this uid was registered with: "TV" (official-app pairing) or "STB" (our OTP link). */
    private suspend fun macRequest(deviceId: String): LoginRequest {
        val stb = tokens.deviceClass() == "STB"
        return LoginRequest(
            loginType = ApiConfig.LOGIN_TYPE,
            device = deviceId,
            deviceClass = if (stb) "STB" else "TV",
            deviceType = if (stb) "SMART_TV" else "Android TV",
            deviceMetadata = DeviceMetadata(os = "Android ${Build.VERSION.RELEASE}"),
        )
    }

    // ---- OTP sign-in (AUTH_FLOWS §1.7, verified live) ----------------------------------------------------------

    /** "0914299106" / "94914299106" / "914299106" → "914299106" (local form, 9 digits), else null. */
    fun normalizeNumber(raw: String): String? {
        var d = raw.filter(Char::isDigit)
        if (d.length == 11 && d.startsWith("94")) d = d.drop(2) else if (d.length == 10 && d.startsWith("0")) d = d.drop(1)
        return d.takeIf { it.length == 9 }
    }

    /** Step 1: the server texts a code to the number registered on the account. Called once per button press. */
    suspend fun sendOtp(number: String): OtpSendResult = try {
        val body = api.post(
            "send-otp", ApiPaths.SEND_OTP,
            buildJsonObject {
                put("subscriber_uid", number)
                put("purpose", "LOGIN")
                put("device_type", "SMART_TV")
                put("type", "NUMERIC")
            },
            query = mapOf("accessKey" to ApiConfig.ACCESS_KEY),
        )
        OtpSendResult.Sent((body.findKey("notifiedMobileNumber") as? JsonPrimitive)?.contentOrNull)
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException) {
        OtpSendResult.Failed(
            when (e.code) {
                429 -> "Too many code requests. Wait a few minutes, then try again."
                400, 404 -> "Dialog doesn't recognise that number. Check it and try again."
                else -> "The service returned an error (${e.code}). Try again shortly."
            },
        )
    } catch (e: IOException) {
        OtpSendResult.Failed("Can't reach the service. Check the TV's network connection.")
    } catch (e: Exception) {
        OtpSendResult.Failed("Unexpected response. See Settings → Diagnostics.")
    }

    /**
     * Steps 2+3: the code links this device to the account (short-lived token, discarded), then an ordinary Mac sign-in on the
     * now-linked uid gives the real 12 h session. The code is only ever sent in the request body.
     */
    suspend fun loginWithOtp(number: String, code: String): AuthResult {
        val device = tokens.deviceId()
        try {
            api.post("otp-login", ApiConfig.LOGIN_PATH, json.encodeToJsonElement(OtpLoginRequest.serializer(), OtpLoginRequest(username = number, otpCode = code, device = device)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            return AuthResult.Failure(
                when (e.code) {
                    404 -> "That code isn't right, or it has expired."
                    429 -> "Too many attempts. Wait a few minutes, then try again."
                    400, 401, 403 -> "Dialog rejected that code."
                    else -> "The service returned an error (${e.code}). Try again shortly."
                },
            )
        } catch (e: IOException) {
            return AuthResult.Failure("Can't reach the service. Check the TV's network connection.")
        } catch (e: Exception) {
            return AuthResult.Failure("Unexpected response. See Settings → Diagnostics.")
        }
        tokens.saveDeviceClass("STB")
        return exchange(macRequest(device), rejectedHint = "Dialog accepted the code but couldn't start a session. Try again.")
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
        return if (exchange(macRequest(tokens.deviceId()), rejectedHint = "") == AuthResult.Success) tokens.current else null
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
