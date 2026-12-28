package dev.madusha.sltv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.madusha.sltv.AppContainer
import dev.madusha.sltv.ui.nav.Tab


val LocalContainer = staticCompositionLocalOf<AppContainer> { error("AppContainer not provided") }

/** Activity-scoped ViewModel built from the manual DI container. */
@Composable
inline fun <reified VM : ViewModel> appViewModel(crossinline create: (AppContainer) -> VM): VM {
    val container = LocalContainer.current
    return viewModel { create(container) }
}

/**
 * Focus and scroll memory for every Home tab. Activity-scoped because pushing the player or a
 * sub-screen disposes the whole Home composition, taking every `remember`ed list state with it.
 */
class HomeMemoryViewModel : ViewModel() {
    private val tabs = Tab.entries.associateWith { TabMemory() }

    fun of(tab: Tab): TabMemory = tabs.getValue(tab)
}

/**
 * One tab's remembered position. [focusKey] is a stable item key such as "grid-42" or
 * "block-7-1699"; [index]/[offset]/[scrollX] follow the main list/grid as it scrolls.
 */
class TabMemory {
    /** The item that had focus, so a return can put it back. */
    var focusKey by mutableStateOf<String?>(null)

    /** Set when Home is entered with nothing remembered: Live then lands on the channel last watched. */
    var landing by mutableStateOf(false)

    /** Pending key to focus once; the matching item clears it. */
    var restoreKey by mutableStateOf<String?>(null)

    /**
     * Ends a restore window. Returns true when the content should take focus instead: a key was
     * still pending and nothing else has taken focus meanwhile (so a late item can't steal it).
     */
    fun endRestore(): Boolean {
        val pending = restoreKey
        restoreKey = null
        return pending != null && focusKey == pending
    }

    /** Main list/grid scroll position. */
    var index: Int = 0
    var offset: Int = 0

    /** The Guide's horizontal time offset; null until visited, so the first open still jumps to "now". */
    var scrollX: Int? = null
}
