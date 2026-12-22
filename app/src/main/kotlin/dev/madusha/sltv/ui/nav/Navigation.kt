package dev.madusha.sltv.ui.nav

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.madusha.sltv.AppContainer
import dev.madusha.sltv.R
import dev.madusha.sltv.core.prefs.StartupHint
import dev.madusha.sltv.core.prefs.UserSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch


enum class Tab(@StringRes val labelRes: Int) {
    Live(R.string.tab_live),
    Guide(R.string.tab_guide),
    Search(R.string.tab_search),
    Rewind(R.string.tab_rewind),
    Settings(R.string.tab_settings),
    Sources(R.string.tab_sources),
}

sealed interface Screen {
    data object Login : Screen
    data object PeoLogin : Screen
    data class Home(val tab: Tab = Tab.Live) : Screen
    /** [catchupStartMs] != null opens that archived programme (catch-up) instead of the live stream. */
    data class Player(val channelId: Long, val catchupStartMs: Long? = null) : Screen
    data object Diagnostics : Screen
    data object HiddenChannels : Screen
    data object Parental : Screen
    data object Devices : Screen
}

/** Maps the stored tab name back to a Tab; an unknown or absent value opens Live. */
fun StartupHint.toTab(): Tab = Tab.entries.firstOrNull { it.name == lastTab } ?: Tab.Live

/** The first frame drawn from the hint, before the session is decrypted. */
fun StartupHint.screens(login: Screen): List<Screen> =
    if (signedIn) listOf(Screen.Home(toTab())) else listOf(login)

/**
 * Whether the validated route should replace what is on screen: always without a hint (today's
 * behaviour) or while the user is still on the hinted screen, and a dead session wins over
 * anything the user opened meanwhile.
 */
fun shouldApplyValidated(current: List<Screen>, hinted: List<Screen>?, validated: List<Screen>): Boolean =
    hinted == null || current == hinted ||
        validated.firstOrNull() is Screen.Login || validated.firstOrNull() is Screen.PeoLogin

/** Tiny back stack held in a ViewModel so it survives config changes. Empty = still deciding (splash). */
class AppViewModel(private val c: AppContainer) : ViewModel() {
    private val _stack = MutableStateFlow<List<Screen>>(emptyList())
    val stack: StateFlow<List<Screen>> = _stack.asStateFlow()
    val ready: Boolean get() = _stack.value.isNotEmpty()
    private var pendingPlay: Screen.Player? = null

    /** True until the stored session is validated; deep links wait so playback never starts before it. */
    private var validating = false

    init {
        if (c.provider.usesPeoAccount) {
            startPeoAccount()
        } else if (!c.provider.hasAccount) {
            // Account-free source: no login, no tokens, no batch links, no session expiry.
            viewModelScope.launch { applyInitial(resumedRoute(c.settings.current())) }
        } else {
            startDialog()
        }
    }

    /** Applies the normal startup route unless a Watch Next deep link is waiting to play. */
    private fun applyInitial(default: List<Screen>) {
        val base = default.firstOrNull()
        val pending = pendingPlay
        _stack.value = when {
            base is Screen.Login || base is Screen.PeoLogin -> default // keep the pending link until sign-in
            pending != null -> {
                pendingPlay = null
                listOf(Screen.Home(), pending)
            }
            else -> default
        }
    }

    /** Handler for `dev.madusha.sltv://play?channelId=...&catchupStartMs=...` (cold start and onNewIntent). */
    fun openPlayLink(channelId: Long, catchupStartMs: Long? = null) {
        val route = Screen.Player(channelId, catchupStartMs)
        val top = _stack.value.lastOrNull()
        if (validating || !ready || top is Screen.Login || top is Screen.PeoLogin) {
            pendingPlay = route
            return
        }
        pendingPlay = null
        _stack.value = listOf(Screen.Home(), route)
    }

    /**
     * Cold start for an account-backed source: draw the persisted hint at once (the splash must not
     * wait on the Keystore decrypt), then validate the session and correct the route when it disagrees.
     */
    private fun startAccount(login: Screen, signedIn: suspend () -> Boolean) {
        validating = true
        viewModelScope.launch {
            val s = c.settings.current()
            val hint = s.startupHint
            val hinted = hint?.screens(login)
            if (hinted != null) _stack.value = hinted
            val session = signedIn()
            c.settings.setSignedInHint(session)
            validating = false
            val validated = if (session) resumedRoute(s, hint?.toTab() ?: Tab.Live) else listOf(login)
            if (shouldApplyValidated(_stack.value, hinted, validated)) {
                applyInitial(validated)
            } else {
                // The user navigated while validating: only a queued deep link still needs a home.
                pendingPlay?.let { pending ->
                    pendingPlay = null
                    openPlayLink(pending.channelId, pending.catchupStartMs)
                }
            }
        }
    }

    /** Home on [tab], plus the last channel when resume is on. Only used once the session is known. */
    private fun resumedRoute(s: UserSettings, tab: Tab = Tab.Live): List<Screen> {
        val last = s.lastChannelId
        return if (s.resumeLastChannel && last != null) listOf(Screen.Home(tab), Screen.Player(last))
        else listOf(Screen.Home(tab))
    }

    private fun startPeoAccount() {
        startAccount(Screen.PeoLogin) { c.peoAccount.isSignedIn() }
        // The server refused the stored session: back to the PEO sign-in.
        viewModelScope.launch {
            c.peo.session.expired.collect {
                c.wipeAccountData()
                c.settings.setSignedInHint(false)
                _stack.value = listOf(Screen.PeoLogin)
            }
        }
    }

    private fun startDialog() {
        startAccount(Screen.Login) { c.tokenStore.load() != null }
        // §2: ONE batch live-link call per app start, as soon as there is a lineup to play.
        viewModelScope.launch {
            c.tokenStore.session.filterNotNull().first()
            c.channels.channels.filterNotNull().first { it.isNotEmpty() }
            c.channels.warmBatch()
        }
        viewModelScope.launch {
            c.sessionManager.expired.collect {
                c.authRepository.wipeAccountCaches()
                c.settings.setSignedInHint(false)
                _stack.value = listOf(Screen.Login)
            }
        }
    }

    fun push(screen: Screen) = _stack.update { it + screen }
    fun pop() = _stack.update { if (it.size > 1) it.dropLast(1) else it }
    fun reset(screen: Screen) {
        val pending = pendingPlay
        _stack.value = if (screen is Screen.Home && pending != null) {
            pendingPlay = null
            listOf(Screen.Home(), pending)
        } else {
            listOf(screen)
        }
        // Keep the hint honest after a sign-in / sign-out, so the next cold start guesses right.
        val signedIn = when (screen) {
            is Screen.Home -> true
            Screen.Login, Screen.PeoLogin -> false
            else -> return
        }
        viewModelScope.launch { c.settings.setSignedInHint(signedIn) }
    }

    fun setTab(tab: Tab) {
        _stack.update { s -> if (s.lastOrNull() is Screen.Home) s.dropLast(1) + Screen.Home(tab) else s }
        viewModelScope.launch { c.settings.setLastTab(tab.name) }
    }
}
