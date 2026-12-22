package dev.madusha.sltv.ui.screens

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.ui.graphics.Brush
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
import dev.madusha.sltv.ui.util.rememberReducedMotion
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch


private fun Tab.icon(): ImageVector = when (this) {
    Tab.Live -> Icons.Filled.PlayArrow
    Tab.Guide -> Icons.Filled.DateRange
    Tab.Search -> Icons.Filled.Search
    Tab.Rewind -> Icons.Filled.Refresh
    Tab.Settings -> Icons.Filled.Settings
    Tab.Sources -> Icons.Filled.AccountCircle
}

/**
 * Collapsing icon rail (leanback pattern). The rail OVERLAYS the content instead of resizing it, so
 * the grid never reflows when focus moves between rail and content. Focusing a rail entry switches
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

    BackHandler(enabled = !railHasFocus) { runCatching { railFocuses.getValue(tab).requestFocus() } }

    val reduceMotion = rememberReducedMotion()
    val railWidth by animateDpAsState(
        if (railHasFocus) Dimens.RailExpanded else Dimens.RailCollapsed,
        animationSpec = tween(if (reduceMotion) 0 else 160),
        label = "rail",
    )

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(start = Dimens.RailCollapsed + 8.dp)
                .focusRequester(contentFocus)
                .onFocusChanged { diagnostics.focus("content ${if (it.hasFocus) "+" else "−"} (${tab.name})") }
                .focusRestorer(),
        ) {
            when (tab) {
                Tab.Live -> LiveScreen(onChannelSelected = onChannelSelected, onOpenParental = onOpenParental, memory = memory.of(Tab.Live))
                Tab.Guide -> GuideScreen(onWatchLive = onChannelSelected, onCatchup = onCatchup, entryFocus = guideEntry, memory = memory.of(Tab.Guide))
                Tab.Search -> SearchScreen(onChannelSelected = onChannelSelected, onCatchup = onCatchup)
                Tab.Rewind -> RewindScreen(onCatchup = onCatchup)
                Tab.Settings -> SettingsScreen(onOpenDiagnostics, onOpenHidden, onOpenParental, onOpenSources = { onTabChange(Tab.Sources) })
                Tab.Sources -> SourcesScreen(onOpenDevices = onOpenDevices, onSignedOut = onSignedOut, onPeoSignedOut = onPeoSignedOut)
            }
        }

        // Rail (drawn over the content; widens on focus with a scrim so text stays readable).
        Column(
            modifier = Modifier
                .width(railWidth)
                .fillMaxHeight()
                .background(
                    Brush.horizontalGradient(
                        listOf(Color(0xF2090E18), if (railHasFocus) Color(0xE6090E18) else Color(0xF2090E18), Color.Transparent),
                    ),
                )
                .padding(vertical = Dimens.SafeV, horizontal = 10.dp)
                .onPreviewKeyEvent { e ->
                    // Right leaves the rail: a tab switch still waiting out its debounce must not fire.
                    if (e.type == KeyEventType.KeyDown && e.androidKeyCode == AndroidKeyEvent.KEYCODE_DPAD_RIGHT) switchJob?.cancel()
                    false
                }
                .onFocusChanged {
                    railHasFocus = it.hasFocus
                    if (it.hasFocus) {
                        // The rail wins over a focus restore still waiting to run in the content.
                        memory.of(tab).restoreKey = null
                    } else {
                        switchJob?.cancel()
                    }
                }
                .focusRestorer(),
        ) {
            @Composable
            fun item(t: Tab) = RailItem(
                tab = t,
                selected = t == tab,
                expanded = railHasFocus,
                focus = railFocuses.getValue(t),
                onFocused = {
                    switchJob?.cancel()
                    switchJob = scope.launch {
                        delay(200) // skimming past tabs must not instantiate each one
                        if (railHasFocus) onTabChange(t)
                    }
                },
                onEnterRight = if (t == Tab.Guide) ({ enterGuide() }) else null,
                trace = diagnostics::focus,
                onClick = {
                    switchJob?.cancel()
                    onTabChange(t)
                    if (!(t == Tab.Guide && enterGuide())) focusManager.moveFocus(FocusDirection.Right)
                },
            )
            // Main tabs centred; Sources (engine / account switching) pinned to the bottom.
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
                Tab.entries.filter { it != Tab.Sources }.forEach { item(it) }
            }
            item(Tab.Sources)
        }
    }
}

@Composable
private fun RailItem(
    tab: Tab,
    selected: Boolean,
    expanded: Boolean,
    focus: FocusRequester,
    onFocused: () -> Unit,
    onEnterRight: (() -> Boolean)?,
    trace: (String) -> Unit,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .focusRequester(focus)
            .onPreviewKeyEvent { e ->
                onEnterRight != null && e.type == KeyEventType.KeyDown && e.androidKeyCode == AndroidKeyEvent.KEYCODE_DPAD_RIGHT && onEnterRight()
            }
            .onFocusChanged {
                trace("rail ${tab.name} ${if (it.isFocused) "+" else "−"}")
                if (it.isFocused) onFocused()
            }
            // Announced as a tab; selectable() would add a second focusable click target around the Surface's own.
            .semantics {
                this.selected = selected
                role = Role.Tab
            },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(26.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) scheme.primary.copy(alpha = 0.20f) else Color.Transparent,
            contentColor = if (selected) scheme.primary else scheme.onSurfaceVariant,
            focusedContainerColor = scheme.onSurface,
            focusedContentColor = scheme.surface,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(tab.icon(), contentDescription = if (expanded) null else stringResource(tab.labelRes), modifier = Modifier.size(24.dp))
            if (expanded) {
                Spacer(Modifier.width(14.dp))
                Text(stringResource(tab.labelRes), style = MaterialTheme.typography.titleSmall, maxLines = 1)
            }
        }
    }
}
