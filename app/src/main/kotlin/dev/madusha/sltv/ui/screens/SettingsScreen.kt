package dev.madusha.sltv.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import dev.madusha.sltv.App
import dev.madusha.sltv.core.provider.TvProvider
import androidx.tv.material3.Surface
import androidx.tv.material3.Button
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.window.Dialog
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.madusha.sltv.AppContainer
import dev.madusha.sltv.BuildConfig
import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.StorageUsage
import dev.madusha.sltv.core.parental.ParentalState
import dev.madusha.sltv.core.prefs.StreamQuality
import dev.madusha.sltv.core.prefs.UserSettings
import dev.madusha.sltv.core.util.stateInUi
import dev.madusha.sltv.platform.PlatformProfile
import dev.madusha.sltv.ui.appViewModel
import dev.madusha.sltv.ui.components.ScreenHeader
import dev.madusha.sltv.ui.components.SettingsRow
import dev.madusha.sltv.ui.components.ToastBubble
import dev.madusha.sltv.ui.theme.Dimens
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch


class SettingsViewModel(private val c: AppContainer) : ViewModel() {
    val provider: TvProvider = c.provider

    fun switchProvider(next: TvProvider) = (c.app as App).switchProvider(next)

    val settings: StateFlow<UserSettings> =
        c.settings.settings.stateInUi(viewModelScope, UserSettings())

    val hidden: StateFlow<List<Channel>> =
        c.channels.hiddenChannels.stateInUi(viewModelScope, emptyList())

    val parental: StateFlow<ParentalState> =
        c.parental.state.stateInUi(viewModelScope, ParentalState())

    private val _status = MutableStateFlow<String?>(null)
    val status: StateFlow<String?> = _status.asStateFlow()

    private val _usage = MutableStateFlow<StorageUsage?>(null)
    val usage: StateFlow<StorageUsage?> = _usage.asStateFlow()

    private val _deviceId = MutableStateFlow("")
    val deviceId: StateFlow<String> = _deviceId.asStateFlow()

    init {
        viewModelScope.launch { _deviceId.value = c.tokenStore.deviceId() }
        refreshUsage()
    }

    fun cycleQuality() {
        val all = StreamQuality.entries
        val next = all[(all.indexOf(settings.value.quality) + 1) % all.size]
        viewModelScope.launch { c.settings.setQuality(next) }
    }

    fun setResume(on: Boolean) = viewModelScope.launch { c.settings.setResumeLast(on) }
    fun unhide(channel: Channel) = viewModelScope.launch { c.hidden.unhide(channel.id) }

    /** forceRefresh = If-None-Match revalidation: an unchanged lineup costs four 304s, not four bodies. */
    fun refreshLineup() {
        viewModelScope.launch {
            _status.value = "Refreshing lineup…"
            _status.value = c.channels.refresh(force = true).fold(
                onSuccess = { "Lineup updated ($it channels)." },
                onFailure = { "Couldn't refresh: ${it.message}" },
            )
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            c.storage.clearCaches()
            _status.value = "Cache cleared. Favourites, PIN and sign-in were kept."
            refreshUsage()
        }
    }

    fun refreshUsage() {
        viewModelScope.launch { _usage.value = c.storage.usage() }
    }

    fun signOut(onDone: () -> Unit) {
        viewModelScope.launch {
            c.authRepository.logout()
            onDone()
        }
    }
}

private fun mb(bytes: Long) = if (bytes < 1_000_000) "${bytes / 1000} KB" else "%.1f MB".format(bytes / 1_000_000.0)

@Composable
fun SettingsScreen(onOpenDiagnostics: () -> Unit, onOpenHidden: () -> Unit, onOpenParental: () -> Unit, onOpenDevices: () -> Unit, onSignedOut: () -> Unit) {
    val vm = appViewModel { SettingsViewModel(it) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val hidden by vm.hidden.collectAsStateWithLifecycle()
    val parental by vm.parental.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val usage by vm.usage.collectAsStateWithLifecycle()
    val deviceId by vm.deviceId.collectAsStateWithLifecycle()
    var confirmSwitch by remember { mutableStateOf<TvProvider?>(null) }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().focusRestorer(),
            contentPadding = PaddingValues(start = 16.dp, end = Dimens.SafeH, top = Dimens.SafeV, bottom = Dimens.SafeV),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item { ScreenHeader("Settings") }

            item { Header("TV source") }
            item {
                val other = TvProvider.entries.first { it != vm.provider }
                SettingsRow(
                    "Source", { confirmSwitch = other }, value = vm.provider.displayName,
                    supporting = "${vm.provider.networkNote}. Press OK to switch to ${other.displayName}.",
                )
            }

            item { Header("Playback") }
            item {
                SettingsRow(
                    "Video quality", vm::cycleQuality, value = settings.quality.label,
                    supporting = "Press OK to change · this build caps video at ${PlatformProfile.MAX_VIDEO_HEIGHT}p",
                )
            }
            item {
                SettingsRow(
                    "Resume last channel on launch", { vm.setResume(!settings.resumeLastChannel) },
                    value = if (settings.resumeLastChannel) "On" else "Off",
                )
            }

            item { Header("Channels") }
            item { SettingsRow("Hidden channels", onOpenHidden, value = hidden.size.toString()) }
            item {
                SettingsRow(
                    "Parental controls", onOpenParental,
                    value = if (!parental.hasPin) "Not set up" else if (parental.enabled) "On" else "Off",
                    supporting = "PIN-lock channels and block programmes above an age rating",
                )
            }
            item { SettingsRow("Refresh channel lineup", vm::refreshLineup, supporting = "The lineup is cached for 24 hours") }

            item { Header("Storage") }
            item {
                SettingsRow(
                    "Cached data", vm::refreshUsage,
                    value = usage?.let { mb(it.totalBytes) } ?: "…",
                    supporting = usage?.let { "Responses ${mb(it.httpBytes)} · images ${mb(it.imageBytes)} — makes launch and the guide instant" },
                )
            }
            item { SettingsRow("Clear cache", vm::clearCache, supporting = "Keeps favourites, parental settings and your sign-in") }

            item { Header("Account & support") }
            if (vm.provider == TvProvider.DIALOG) {
                item {
                    SettingsRow(
                        "Device ID", {}, value = deviceId,
                        supporting = "This app's sign-in identity (login_type “Mac”). Sign-in only succeeds when this ID is already paired with the Dialog account.",
                    )
                }
                item { SettingsRow("Registered devices", onOpenDevices, supporting = "Boxes signed in to this account (read-only)") }
            }
            item { SettingsRow("Diagnostics", onOpenDiagnostics) }
            if (vm.provider == TvProvider.DIALOG) {
                item { SettingsRow("Sign out", { vm.signOut(onSignedOut) }) }
            }

            item { Header("About") }
            item {
                Column(Modifier.padding(start = 16.dp, top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Free TV ${BuildConfig.VERSION_NAME} · ${PlatformProfile.NAME}")
                    Text(
                        "Licensed under Apache License 2.0. Independent, community-built client — not affiliated with or endorsed by Dialog Axiata.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Built with Compose for TV, Media3, OkHttp, Room, DataStore, Coil and kotlinx.serialization — each under its own open-source licence (see NOTICE).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        confirmSwitch?.let { next ->
            Dialog(onDismissRequest = { confirmSwitch = null }) {
                Surface(shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Switch to ${next.displayName}?", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "The app restarts. Favourites, hidden channels and parental settings are kept.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(onClick = { vm.switchProvider(next) }) { Text("Switch and restart") }
                        Button(onClick = { confirmSwitch = null }) { Text("Cancel") }
                    }
                }
            }
        }
        status?.let { ToastBubble(it, Modifier.align(Alignment.BottomCenter).padding(bottom = Dimens.SafeV + 8.dp)) }
    }
}

@Composable
private fun Header(text: String) {
    Text(
        text,
        modifier = Modifier.padding(top = 18.dp, bottom = 2.dp, start = 16.dp),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
fun HiddenChannelsScreen() {
    val vm = appViewModel { SettingsViewModel(it) }
    val hidden by vm.hidden.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().padding(horizontal = Dimens.SafeH, vertical = Dimens.SafeV)) {
        ScreenHeader("Hidden channels", subtitle = "Select a channel to show it again. This is a local filter; it never changes your entitlements.")
        if (hidden.isEmpty()) {
            Text("Nothing is hidden.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyColumn(Modifier.focusRestorer()) {
                items(hidden, key = { it.id }) { ch ->
                    SettingsRow(listOfNotNull(ch.number?.toString(), ch.name).joinToString("  "), { vm.unhide(ch) }, value = "Show")
                }
            }
        }
    }
}
