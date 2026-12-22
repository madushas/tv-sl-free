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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.madusha.sltv.AppContainer
import dev.madusha.sltv.BuildConfig
import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.Reminder
import dev.madusha.sltv.core.data.StorageUsage
import dev.madusha.sltv.core.parental.ParentalState
import dev.madusha.sltv.core.prefs.StreamQuality
import dev.madusha.sltv.core.prefs.UserSettings
import dev.madusha.sltv.core.util.stateInUi
import dev.madusha.sltv.platform.PlatformProfile
import dev.madusha.sltv.ui.appViewModel
import dev.madusha.sltv.ui.components.ScreenHeader
import dev.madusha.sltv.ui.components.SettingsRow
import dev.madusha.sltv.ui.components.ToastHost
import dev.madusha.sltv.ui.theme.Dimens
import dev.madusha.sltv.ui.util.dayTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch


class SettingsViewModel(private val c: AppContainer) : ViewModel() {
    val provider: TvProvider = c.provider

    fun switchProvider(next: TvProvider) {
        viewModelScope.launch {
            c.wipeAccountData()
            (c.app as App).switchProvider(next)
        }
    }

    val settings: StateFlow<UserSettings> =
        c.settings.settings.stateInUi(viewModelScope, UserSettings())

    val hidden: StateFlow<List<Channel>> =
        c.channels.hiddenChannels.stateInUi(viewModelScope, emptyList())

    val parental: StateFlow<ParentalState> =
        c.parental.state.stateInUi(viewModelScope, ParentalState())

    val reminders: StateFlow<List<Reminder>> = c.reminders.all.stateInUi(viewModelScope, emptyList())

    private val _status = MutableStateFlow<Status?>(null)
    val status: StateFlow<Status?> = _status.asStateFlow()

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
    fun setAudioPassthrough(on: Boolean) = viewModelScope.launch { c.settings.setAudioPassthrough(on) }

    /** Opting out also removes the row already on the launcher, once. */
    fun setWatchNext(on: Boolean) = viewModelScope.launch {
        c.settings.setWatchNextEnabled(on)
        if (!on) c.watchNext.clear()
    }
    fun unhide(channel: Channel) = viewModelScope.launch { c.hidden.unhide(channel.id) }
    fun cancelReminder(r: Reminder) = viewModelScope.launch { c.reminders.cancel(r.channelId, r.startMs) }
    fun resetChannelOrder() = viewModelScope.launch { c.channelOrder.reset() }
    fun clearStreamHealth() = viewModelScope.launch { c.health.clear() }

    /** forceRefresh = If-None-Match revalidation: an unchanged lineup costs four 304s, not four bodies. */
    fun refreshLineup() {
        viewModelScope.launch {
            _status.value = Status("Refreshing lineup…")
            _status.value = c.channels.refresh(force = true).fold(
                onSuccess = { Status("Lineup updated ($it channels).") },
                onFailure = { Status("Couldn't refresh: ${it.message}", sticky = true) },
            )
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            c.storage.clearCaches()
            _status.value = Status("Cache cleared. Favourites, PIN and sign-in were kept.")
            refreshUsage()
        }
    }

    /** The status has had its 3 s, or the user moved on (see ToastHost). */
    fun dismissStatus() {
        _status.value = null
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

/** Result of the last Settings action: transient unless [sticky] (errors stay until the next action). */
data class Status(val text: String, val sticky: Boolean = false)

@Composable
fun SettingsScreen(onOpenDiagnostics: () -> Unit, onOpenHidden: () -> Unit, onOpenParental: () -> Unit, onOpenSources: () -> Unit) {
    val vm = appViewModel { SettingsViewModel(it) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val hidden by vm.hidden.collectAsStateWithLifecycle()
    val parental by vm.parental.collectAsStateWithLifecycle()
    val reminders by vm.reminders.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val usage by vm.usage.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().focusRestorer(),
            contentPadding = PaddingValues(start = 16.dp, end = Dimens.SafeH, top = Dimens.SafeV, bottom = Dimens.SafeV),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item { ScreenHeader("Settings") }

            item { Header("TV source") }
            item {
                SettingsRow(
                    "Sources & accounts", onOpenSources, value = vm.provider.displayName,
                    supporting = "Free, PEO TV or Dialog Play: switch engine, sign in or out",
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
            item {
                SettingsRow(
                    "Watch Next", { vm.setWatchNext(!settings.watchNextEnabled) },
                    value = if (settings.watchNextEnabled) "On" else "Off",
                    supporting = "Continue watching and the Free TV row on the TV home screen · turning it off clears Free TV's entries",
                )
            }
            item {
                SettingsRow(
                    "Audio passthrough (HDMI)", { vm.setAudioPassthrough(!settings.audioPassthrough) },
                    value = if (settings.audioPassthrough) "On" else "Off",
                    supporting = "Bitstream AC3, E-AC3 and DTS to an AV receiver · PCM when the receiver doesn't support it",
                )
            }

            item { Header("Channels") }
            item { SettingsRow("Hidden channels", onOpenHidden, value = hidden.size.toString()) }
            item { SettingsRow("Reset channel order", vm::resetChannelOrder) }
            item { SettingsRow("Clear stream health", vm::clearStreamHealth, supporting = "Forgets failure counts, so the warning icons go") }
            item {
                SettingsRow(
                    "Parental controls", onOpenParental,
                    value = if (!parental.hasPin) "Not set up" else if (parental.enabled) "On" else "Off",
                    supporting = "PIN-lock channels and block programmes above an age rating",
                )
            }
            item { SettingsRow("Refresh channel lineup", vm::refreshLineup, supporting = "The lineup is cached for 24 hours") }

            item { Header("Reminders") }
            if (reminders.isEmpty()) {
                item {
                    Text(
                        "No reminders. Hold OK on a programme in the Guide to set one.",
                        Modifier.padding(start = 16.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(reminders, key = { "reminder-${it.channelId}-${it.startMs}" }) { r ->
                    SettingsRow(
                        r.title, { vm.cancelReminder(r) },
                        value = "Cancel",
                        supporting = "${r.channelName} · ${dayTime(r.startMs)}",
                    )
                }
            }

            item { Header("Storage") }
            item {
                SettingsRow(
                    "Cached data", vm::refreshUsage,
                    value = usage?.let { mb(it.totalBytes) } ?: "…",
                    supporting = usage?.let { "Responses ${mb(it.httpBytes)} · images ${mb(it.imageBytes)} — makes launch and the guide instant" },
                )
            }
            item { SettingsRow("Clear cache", vm::clearCache, supporting = "Keeps favourites, parental settings and your sign-in") }

            item { Header("Support") }
            item { SettingsRow("Diagnostics", onOpenDiagnostics) }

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
        ToastHost(
            message = status?.text,
            onTimeout = vm::dismissStatus,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = Dimens.SafeV + 8.dp),
            persistent = status?.sticky == true,
        )
    }
}

@Composable
private fun Header(text: String) {
    Text(
        text,
        modifier = Modifier
            .padding(top = 18.dp, bottom = 2.dp, start = 16.dp)
            .semantics { heading() },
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
