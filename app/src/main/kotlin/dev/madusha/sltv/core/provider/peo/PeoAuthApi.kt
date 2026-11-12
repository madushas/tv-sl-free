package dev.madusha.sltv.core.provider.peo

import android.os.SystemClock
import dev.madusha.sltv.core.network.DiagnosticsStore
import dev.madusha.sltv.core.network.parse.string
import dev.madusha.sltv.core.util.await
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

sealed interface PeoOutcome<out T> {
    data class Ok<T>(val value: T) : PeoOutcome<T>
    /** [message] is safe to show; [code] is the HTTP status when there was one. */
    data class Fail(val message: String, val code: Int? = null) : PeoOutcome<Nothing>
}

/** Does the number already have a PEO TV account? */
enum class PeoNumberState { EXISTS, NEW }

/**
 * PEO TV account flows: number check, password sign-in, sign-up (OTP → account → profile) and password reset.
 *
 * Safety rules: every call here is made once, on an explicit user action — there are no retries and no loops (the
 * backend counts failed logins and locks accounts). Passwords and codes are only ever sent in request bodies: they are
 * not stored, not logged and not put in Diagnostics (which records status and timing only).
 */
class PeoAuthApi(
    private val http: OkHttpClient,
    private val json: Json,
    private val store: PeoAccountStore,
    private val session: PeoSession,
    private val diagnostics: DiagnosticsStore,
) {
    /** "0771234567" / "+94 77 123 4567" / "94771234567" → "94771234567", or null if it isn't a Sri Lankan mobile number. */
    fun normalizePhone(raw: String): String? {
        val d = raw.filter { it.isDigit() }
        return when {
            d.length == 11 && d.startsWith("94") -> d
            d.length == 10 && d.startsWith("0") -> "94" + d.drop(1)
            d.length == 9 -> "94$d"
            else -> null
        }
    }

    // ---- number check -------------------------------------------------------------------------------------------

    suspend fun validate(phone: String): PeoOutcome<PeoNumberState> {
        val r = call("validate", "GET", "auth/validate/$phone", null) ?: return networkFail()
        return when (r.code) {
            200 -> {
                val status = (r.json as? JsonObject)?.string("accountStatus")
                if (status != null && !status.equals("ACTIVE", ignoreCase = true)) {
                    PeoOutcome.Fail("This PEO TV account is ${status.lowercase()}.", r.code)
                } else {
                    PeoOutcome.Ok(PeoNumberState.EXISTS)
                }
            }
            404 -> PeoOutcome.Ok(PeoNumberState.NEW)
            else -> fail(r.code)
        }
    }

    // ---- sign-in ------------------------------------------------------------------------------------------------

    /** ONE attempt. Ok(true) = signed in but the account has no profile yet. */
    suspend fun login(phone: String, password: String): PeoOutcome<Boolean> {
        val r = call(
            "login", "POST", "auth/v2/login",
            buildJsonObject {
                put("username", phone)
                put("password", password)
                put("deviceId", store.deviceId())
                put("deviceName", PeoApiConfig.WEB_UA)
                put("platform", PeoApiConfig.WEB_PLATFORM)
            },
        ) ?: return networkFail()
        if (r.code != 200) return fail(r.code, signIn = true)
        return adopt(r.json, phone)
    }

    // ---- sign-up ------------------------------------------------------------------------------------------------

    suspend fun sendSignupCode(phone: String): PeoOutcome<Unit> = unit(call("new-otp", "POST", "auth/new-otp", buildJsonObject { put("username", phone) }))

    suspend fun verifySignupCode(phone: String, code: String): PeoOutcome<Unit> =
        unit(call("verify-otp", "POST", "auth/verify-otp", buildJsonObject { put("username", phone); put("code", code) }), badCodeOn = true)

    /** Creates the account. If the response carries tokens they are used; otherwise ONE sign-in with the same credentials. */
    suspend fun signup(phone: String, password: String, fullName: String): PeoOutcome<Boolean> {
        val r = call(
            "signup", "POST", "auth/signup",
            buildJsonObject { put("username", phone); put("password", password); put("fullName", fullName) },
        ) ?: return networkFail()
        if (r.code !in 200..299) return fail(r.code)
        if (PeoMappers.tokens(r.json ?: JsonNull) != null) return adopt(r.json, phone)
        return login(phone, password)
    }

    suspend fun createProfile(name: String): PeoOutcome<Unit> {
        val token = runCatching { session.accessToken() }.getOrElse { return PeoOutcome.Fail("Your session ended. Please sign in again.", 401) }
        val r = call(
            "create-profile", "POST", "me/profiles",
            buildJsonObject {
                put("name", name)
                put("maturityLevel", "ADULT")
                put("imageUrl", PeoApiConfig.DEFAULT_AVATAR)
                put("language", "EN")
                put("pin", JsonNull)
            },
            bearer = token,
        ) ?: return networkFail()
        if (r.code !in 200..299) return fail(r.code)
        store.saveProfile(name)
        return PeoOutcome.Ok(Unit)
    }

    // ---- password reset -----------------------------------------------------------------------------------------

    suspend fun sendResetCode(phone: String): PeoOutcome<Unit> = unit(call("forgot-password", "POST", "auth/forgot-password", buildJsonObject { put("username", phone) }))

    suspend fun verifyResetCode(phone: String, code: String): PeoOutcome<Unit> =
        unit(call("verify-reset-otp", "POST", "auth/verify-reset-password-otp", buildJsonObject { put("username", phone); put("code", code) }), badCodeOn = true)

    suspend fun resetPassword(phone: String, newPassword: String): PeoOutcome<Unit> =
        unit(call("reset-password", "POST", "auth/reset-password", buildJsonObject { put("username", phone); put("newPassword", newPassword) }))

    // ---- internals ----------------------------------------------------------------------------------------------

    /** Stores the tokens, then reads the profile list: Ok(true) when the account has no profile yet. */
    private suspend fun adopt(body: JsonElement?, phone: String): PeoOutcome<Boolean> {
        val tokens = PeoMappers.tokens(body ?: JsonNull)
            ?: return PeoOutcome.Fail("PEO TV answered, but the sign-in response had no tokens (see Diagnostics).")
        store.save(tokens, phone)
        val r = call("profiles", "GET", "me/profiles", null, bearer = tokens.access)
        // A profile-list problem must not undo a successful sign-in: treat "can't tell" as "has a profile".
        val list = if (r?.code == 200) r.json as? JsonArray else null
        if (list == null) return PeoOutcome.Ok(false)
        val chosen = list.mapNotNull { it as? JsonObject }
            .let { objs -> objs.firstOrNull { (it["primary"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "true" } ?: objs.firstOrNull() }
        store.saveProfile(chosen?.string("name"))
        return PeoOutcome.Ok(chosen == null)
    }

    private data class Raw(val code: Int, val json: JsonElement?)

    /** null = no response (network/timeout). Only status and timing go to Diagnostics. */
    private suspend fun call(label: String, method: String, path: String, body: JsonObject?, bearer: String? = null): Raw? {
        val b = Request.Builder()
            .url(PeoApiConfig.AUTH.newBuilder().addPathSegments(path).build())
            .header("X-Tenant-Id", PeoApiConfig.TENANT_ID)
            .header("Accept", "application/json")
        bearer?.let { b.header("Authorization", "Bearer $it") }
        if (method == "GET") b.get() else b.method(method, json.encodeToString(JsonObject.serializer(), body ?: buildJsonObject { }).toRequestBody(JSON))
        val start = SystemClock.elapsedRealtime()
        return try {
            http.newCall(b.build()).await().use { resp ->
                val text = resp.body.string()
                diagnostics.note("peo-auth $label", "HTTP ${resp.code} · ${SystemClock.elapsedRealtime() - start} ms")
                Raw(resp.code, runCatching { if (text.isBlank()) null else json.parseToJsonElement(text) }.getOrNull())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            diagnostics.note("peo-auth $label", "network error (${e.javaClass.simpleName})")
            null
        }
    }

    private fun unit(r: Raw?, badCodeOn: Boolean = false): PeoOutcome<Unit> {
        if (r == null) return networkFail()
        if (r.code in 200..299) return PeoOutcome.Ok(Unit)
        if (badCodeOn && r.code in 400..404) return PeoOutcome.Fail("That code isn't right, or it has expired.", r.code)
        return fail(r.code)
    }

    private fun networkFail() = PeoOutcome.Fail("Can't reach PEO TV. Check the connection and try again.")

    private fun fail(code: Int, signIn: Boolean = false): PeoOutcome.Fail = PeoOutcome.Fail(
        when {
            code == 423 -> "This account is locked. Wait a while, or reset the password."
            code == 429 -> "Too many attempts. Wait a few minutes, then try again."
            signIn && (code == 400 || code == 401 || code == 403 || code == 404) -> "Wrong number or password."
            code in 500..599 -> "PEO TV had a problem (HTTP $code). Try again shortly."
            else -> "PEO TV refused the request (HTTP $code)."
        },
        code,
    )
}

private val JSON = "application/json".toMediaType()
