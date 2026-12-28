package dev.madusha.sltv.ui.screens

import dev.madusha.sltv.R
import dev.madusha.sltv.ui.util.clock
import dev.madusha.sltv.ui.theme.PillShape
import dev.madusha.sltv.ui.theme.LocalAppPalette
import androidx.compose.ui.focus.focusProperties
import androidx.compose.runtime.produceState
import androidx.compose.foundation.layout.Row
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.ui.HomeMemoryViewModel
import dev.madusha.sltv.ui.LocalContainer
import dev.madusha.sltv.ui.appViewModel
import dev.madusha.sltv.ui.nav.Tab
import dev.madusha.sltv.ui.theme.Dimens
import dev.madusha.sltv.ui.util.androidKeyCode
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch


private fun Tab.icon(): ImageVector = when (this) {
    Tab.Live -> Icons.Filled.PlayArrow
    Tab.Guide -> Icons.Filled.DateRange
    Tab.Search -> Icons.Filled.Search
    Tab.Settings -> Icons.Filled.Settings
    Tab.Sources -> Icons.Filled.AccountCircle
}

/**
 * Top tabs, Google TV style, over whichever screen is open.
 * Focusing a rail entry switches
 * tab (debounced); Back from content returns to the rail.
 */
@Composable
fun HomeScreen(
    tab: Tab,
    onTabChange: (Tab) -> Unit,
    onChannelSelected: (Channel) -> Unit,
    onCatchup: (Channel, Long) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenHidden: () -> Unit,
    onOpenParental: () -> Unit,
    onOpenDevices: () -> Unit,
    onSignedOut: () -> Unit,
    onPeoSignedOut: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val railFocuses = remember { Tab.entries.associateWith { FocusRequester() } }
    val contentFocus = remember { FocusRequester() }
    val guideEntry = remember { FocusRequester() }
    val diagnostics = LocalContainer.current.diagnostics
    var railHasFocus by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var switchJob by remember { mutableStateOf<Job?>(null) }
    val memory = appViewModel { HomeMemoryViewModel() }

    // The Guide is a very wide scroller; relying on the geometric focus search to enter it lost focus straight back to the
    // rail (Right/OK did nothing). Enter it explicitly, on the first row's "now" block. False = not ready, use normal search.
    fun enterGuide(): Boolean = tab == Tab.Guide && runCatching { guideEntry.requestFocus() }.getOrDefault(false)

    // Land in the content first (leanback): the rail is one Left-press away. Entering Home again from the
    // player or a sub-screen re-focuses the item the tab was left on (the screen's items consume this);
    // with nothing remembered the content takes focus as before.
    LaunchedEffect(Unit) {
        val target = memory.of(tab)
        target.restoreKey = target.focusKey
        target.landing = target.focusKey == null
        if (target.focusKey == null) {
            runCatching { contentFocus.requestFocus() }
        } else {
            // If no composed item carries the remembered key (filtered out, removed channel, a nested row
            // scrolled away) the retry loop gives up: hand focus back to the content and drop the key so
            // an item composing later can't steal focus from under the user.
            delay(500)
            if (target.endRestore()) runCatching { contentFocus.requestFocus() }
        }
    }
    // A pending restore belongs to the tab it was set for: switching tabs inside Home drops it.
    DisposableEffect(tab) { onDispose { memory.of(tab).restoreKey = null } }

    // Sources is reached through Settings, so it has no rail item of its own.
    val railTab = if (tab == Tab.Sources) Tab.Settings else tab
    BackHandler(enabled = !railHasFocus) { runCatching { railFocuses.getValue(railTab).requestFocus() } }
    BackHandler(enabled = tab == Tab.Sources && !railHasFocus) { onTabChange(Tab.Settings) }

    // Opening or leaving Sources replaces the focused item: put focus back into the content.
    var previousTab by remember { mutableStateOf(tab) }
    LaunchedEffect(tab) {
        val from = previousTab
        previousTab = tab
        if (from != tab && (tab == Tab.Sources || (from == Tab.Sources && !railHasFocus))) {
            delay(100)
            runCatching { contentFocus.requestFocus() }
        }
    }

    val nowMs by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(60_000)
            value = System.currentTimeMillis()
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = Dimens.SafeH, end = Dimens.SafeH, top = 16.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .onPreviewKeyEvent { e ->
                        // Down leaves the tabs: a switch still waiting out its debounce must not fire.
                        if (e.type == KeyEventType.KeyDown && e.androidKeyCode == AndroidKeyEvent.KEYCODE_DPAD_DOWN) switchJob?.cancel()
                        false
                    }
                    .onFocusChanged {
                        railHasFocus = it.hasFocus
                        if (it.hasFocus) {
                            // The tabs win over a focus restore still waiting to run in the content.
                            memory.of(tab).restoreKey = null
                            memory.of(tab).landing = false
                        } else {
                            switchJob?.cancel()
                        }
                    },
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Tab.entries.filter { it != Tab.Sources }.forEach { t ->
                    TabPill(
                        tab = t,
                        selected = t == railTab,
                        // From the content, UP may only land on the open tab; otherwise the nearest tab would switch screens.
                        focusable = railHasFocus || t == railTab,
                        focus = railFocuses.getValue(t),
                        onFocused = {
                            switchJob?.cancel()
                            switchJob = scope.launch {
                                delay(200) // skimming past tabs must not instantiate each one
                                // Resting on Settings while Sources is open must not throw Sources away.
                                if (railHasFocus && t != railTab) onTabChange(t)
                            }
                        },
                        onEnterDown = if (t == Tab.Guide) ({ enterGuide() }) else null,
                        trace = diagnostics::focus,
                        onClick = {
                            switchJob?.cancel()
                            onTabChange(t)
                            if (!(t == Tab.Guide && enterGuide())) focusManager.moveFocus(FocusDirection.Down)
                        },
                    )
                }
            }
            Text(clock(nowMs), style = MaterialTheme.typography.titleMedium)
        }
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .focusRequester(contentFocus)
                .onFocusChanged { diagnostics.focus("content ${if (it.hasFocus) "+" else "−"} (${tab.name})") }
                .focusRestorer(),
        ) {
            when (tab) {
                Tab.Live -> LiveScreen(onChannelSelected = onChannelSelected, onOpenParental = onOpenParental, memory = memory.of(Tab.Live))
                Tab.Guide -> GuideScreen(onWatchLive = onChannelSelected, onCatchup = onCatchup, entryFocus = guideEntry, memory = memory.of(Tab.Guide))
                Tab.Search -> SearchScreen(onChannelSelected = onChannelSelected, onCatchup = onCatchup)
                Tab.Settings -> SettingsScreen(onOpenDiagnostics, onOpenHidden, onOpenParental, onOpenSources = { onTabChange(Tab.Sources) }, memory = memory.of(Tab.Settings))
                Tab.Sources -> SourcesScreen(onOpenDevices = onOpenDevices, onSignedOut = onSignedOut, onPeoSignedOut = onPeoSignedOut)
            }
        }
    }
}

@Composable
private fun TabPill(
    tab: Tab,
    selected: Boolean,
    focusable: Boolean,
    focus: FocusRequester,
    onFocused: () -> Unit,
    onEnterDown: (() -> Boolean)?,
    trace: (String) -> Unit,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val palette = LocalAppPalette.current
    Surface(
        onClick = onClick,
        modifier = Modifier
            .focusProperties { canFocus = focusable }
            .focusRequester(focus)
            .onPreviewKeyEvent { e ->
                onEnterDown != null && e.type == KeyEventType.KeyDown && e.androidKeyCode == AndroidKeyEvent.KEYCODE_DPAD_DOWN && onEnterDown()
            }
            .onFocusChanged {
                trace("tab ${tab.name} ${if (it.isFocused) "+" else "−"}")
                if (it.isFocused) onFocused()
            }
            // Announced as a tab; selectable() would add a second focusable click target around the Surface's own.
            .semantics {
                this.selected = selected
                role = Role.Tab
            },
        shape = ClickableSurfaceDefaults.shape(PillShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) scheme.surfaceVariant else Color.Transparent,
            contentColor = if (selected) scheme.onSurface else scheme.onSurfaceVariant,
            focusedContainerColor = palette.focus,
            focusedContentColor = palette.ink,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Row(
            Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(tab.icon(), contentDescription = null, modifier = Modifier.size(18.dp))
            Text(stringResource(tab.labelRes), style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}
