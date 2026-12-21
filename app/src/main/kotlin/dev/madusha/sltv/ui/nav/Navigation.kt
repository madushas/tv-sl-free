package dev.madusha.sltv.ui.nav

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.madusha.sltv.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch


enum class Tab(val label: String) { Live("Live TV"), Guide("Guide"), Rewind("Rewind TV"), Settings("Settings"), Sources("Sources") }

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

/** Tiny back stack held in a ViewModel so it survives config changes. Empty = still deciding (splash). */
class AppViewModel(private val c: AppContainer) : ViewModel() {
    private val _stack = MutableStateFlow<List<Screen>>(emptyList())
    val stack: StateFlow<List<Screen>> = _stack.asStateFlow()
    val ready: Boolean get() = _stack.value.isNotEmpty()
    private var pendingPlay: Screen.Player? = null

    init {
        if (c.provider.usesPeoAccount) {
            startPeoAccount()
        } else if (!c.provider.hasAccount) {
            // Account-free source: no login, no tokens, no batch links, no session expiry.
            viewModelScope.launch {
                val s = c.settings.current()
                val last = s.lastChannelId
                applyInitial(if (s.resumeLastChannel && last != null) listOf(Screen.Home(), Screen.Player(last)) else listOf(Screen.Home()))
            }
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
        if (!ready || top is Screen.Login || top is Screen.PeoLogin) {
            pendingPlay = route
            return
        }
        pendingPlay = null
        _stack.value = listOf(Screen.Home(), route)
    }

    private fun startPeoAccount() {
        viewModelScope.launch {
            applyInitial(if (!c.peoAccount.isSignedIn()) {
                listOf(Screen.PeoLogin)
            } else {
                val s = c.settings.current()
                val last = s.lastChannelId
                if (s.resumeLastChannel && last != null) listOf(Screen.Home(), Screen.Player(last)) else listOf(Screen.Home())
            })
        }
        // The server refused the stored session: back to the PEO sign-in.
        viewModelScope.launch {
            c.peo.session.expired.collect {
                c.wipeAccountData()
                _stack.value = listOf(Screen.PeoLogin)
            }
        }
    }

    private fun startDialog() {
        viewModelScope.launch {
            val session = c.tokenStore.load()
            applyInitial(if (session == null) {
                listOf(Screen.Login)
            } else {
                val s = c.settings.current()
                val last = s.lastChannelId
                if (s.resumeLastChannel && last != null) listOf(Screen.Home(), Screen.Player(last)) else listOf(Screen.Home())
            })
        }
        // §2: ONE batch live-link call per app start, as soon as there is a lineup to play.
        viewModelScope.launch {
            c.tokenStore.session.filterNotNull().first()
            c.channels.channels.filterNotNull().first { it.isNotEmpty() }
            c.channels.warmBatch()
        }
        viewModelScope.launch {
            c.sessionManager.expired.collect {
                c.authRepository.wipeAccountCaches()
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
    }
    fun setTab(tab: Tab) = _stack.update { s -> if (s.lastOrNull() is Screen.Home) s.dropLast(1) + Screen.Home(tab) else s }
}
