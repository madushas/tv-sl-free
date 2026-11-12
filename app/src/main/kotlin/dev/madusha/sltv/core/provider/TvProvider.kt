package dev.madusha.sltv.core.provider

import android.content.Context
import java.util.UUID

/** The TV backends this build can talk to. */
enum class TvProvider(
    val id: String,
    val displayName: String,
    val requiresLogin: Boolean,
    val supportsCatchUp: Boolean,
    val hasAccount: Boolean,
    val hasCategories: Boolean,
    val hasAgeRatings: Boolean,
    val usesWidevine: Boolean,
    val networkFenced: Boolean,
    /** One honest line about what this source needs from the network. */
    val networkNote: String,
    /** The PEO backend with the user's own account (not the anonymous guest). */
    val usesPeoAccount: Boolean = false,
) {
    DIALOG(
        "dialog", "Dialog Play", requiresLogin = true, supportsCatchUp = true, hasAccount = true, hasCategories = true,
        hasAgeRatings = true, usesWidevine = true, networkFenced = true,
        networkNote = "Sign-in required · video plays only on a Dialog connection",
    ),
    PEO_PUBLIC(
        "peo_public", "Free", requiresLogin = false, supportsCatchUp = false, hasAccount = false, hasCategories = false,
        hasAgeRatings = false, usesWidevine = false, networkFenced = false,
        networkNote = "No sign-in · about 17 free channels · any connection",
    ),
    PEO_ACCOUNT(
        "peo_account", "PEO TV", requiresLogin = true, supportsCatchUp = false, hasAccount = false, hasCategories = false,
        hasAgeRatings = false, usesWidevine = false, networkFenced = false,
        networkNote = "Your PEO TV account · any connection",
        usesPeoAccount = true,
    );

    companion object {
        fun fromId(id: String?): TvProvider = entries.firstOrNull { it.id == id } ?: DIALOG
    }
}

/**
 * The provider is read ONCE at process start (the whole object graph is built for it), so it lives in plain
 * SharedPreferences: synchronous, and written with commit() because the process is restarted right after a switch.
 */
object ProviderStore {
    private const val FILE = "engine"

    /**
     * No stored choice yet: a fresh install starts on the guest source (no sign-in needed); an install that already
     * has Dialog sign-in data (the "auth" DataStore file) keeps Dialog so nobody is moved off their account. Decided once, then persisted.
     */
    fun get(context: Context): TvProvider {
        val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        prefs.getString("provider", null)?.let { return TvProvider.fromId(it) }
        val authFile = java.io.File(context.filesDir, "datastore/auth.preferences_pb")
        val chosen = if (authFile.exists() && authFile.length() > 0) TvProvider.DIALOG else TvProvider.PEO_PUBLIC
        prefs.edit().putString("provider", chosen.id).commit()
        return chosen
    }

    fun set(context: Context, provider: TvProvider) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString("provider", provider.id).commit()
    }

    /** `ANDROID-<epochMs>-<8 chars>` like the official client; generated once and reused (not one guest "device" per launch). */
    fun peoDeviceId(context: Context): String {
        val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        prefs.getString("peo_device_id", null)?.let { return it }
        val id = "ANDROID-${System.currentTimeMillis()}-${UUID.randomUUID().toString().replace("-", "").take(8)}"
        prefs.edit().putString("peo_device_id", id).apply()
        return id
    }
}
