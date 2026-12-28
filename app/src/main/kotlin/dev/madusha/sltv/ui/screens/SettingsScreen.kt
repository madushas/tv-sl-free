package dev.madusha.sltv.ui.screens

import dev.madusha.sltv.ui.util.androidKeyCode
import dev.madusha.sltv.ui.components.focusMemory
import dev.madusha.sltv.ui.components.AppListItem
import dev.madusha.sltv.ui.TabMemory
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import dev.madusha.sltv.App
import dev.madusha.sltv.core.provider.TvProvider
import androidx.tv.material3.Surface
import androidx.compose.ui.window.Dialog
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.stringResource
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
import dev.madusha.sltv.R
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

    /** Open category, kept while a sub-screen (hidden channels, parental controls…) is on top. */
    var section by mutableStateOf(0)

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

    fun cycleTheme() = viewModelScope.launch { c.settings.setTheme(settings.value.theme.next) }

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
            _status.value = Status(c.app.getString(R.string.settings_refreshing))
            _status.value = c.channels.refresh(force = true).fold(
                onSuccess = { Status(c.app.getString(R.string.settings_lineup_updated, it)) },
                onFailure = { Status(c.app.getString(R.string.settings_refresh_failed, it.message), sticky = true) },
            )
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            c.storage.clearCaches()
            _status.value = Status(c.app.getString(R.string.settings_cache_cleared))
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

@Composable
private fun mb(bytes: Long) = if (bytes < 1_000_000) stringResource(R.string.settings_size_kb, bytes / 1000) else stringResource(R.string.settings_size_mb, bytes / 1_000_000.0)

/** Result of the last Settings action: transient unless [sticky] (errors stay until the next action). */
data class Status(val text: String, val sticky: Boolean = false)

@Composable
fun SettingsScreen(
    onOpenDiagnostics: () -> Unit,
    onOpenHidden: () -> Unit,
    onOpenParental: () -> Unit,
    onOpenSources: () -> Unit,
    memory: TabMemory,
) {
    val vm = appViewModel { SettingsViewModel(it) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val hidden by vm.hidden.collectAsStateWithLifecycle()
    val parental by vm.parental.collectAsStateWithLifecycle()
    val reminders by vm.reminders.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val usage by vm.usage.collectAsStateWithLifecycle()

    val focusManager = LocalFocusManager.current
    val categoryFocus = remember { FocusRequester() }
    val categories = listOf(
        R.string.settings_section_tv_source,
        R.string.settings_section_appearance,
        R.string.settings_section_playback,
        R.string.settings_section_channels,
        R.string.settings_section_reminders,
        R.string.settings_section_storage,
        R.string.settings_section_about,
    )

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(start = Dimens.SafeH, end = Dimens.SafeH, top = 8.dp, bottom = Dimens.SafeV)) {
            ScreenHeader(stringResource(R.string.settings_title))
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                // Short list of subjects on the left, only that subject's rows on the right.
                Column(Modifier.width(220.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    categories.forEachIndexed { i, label ->
                        var modifier = Modifier.focusMemory("settings-cat-$i", memory).onFocusChanged { if (it.isFocused) vm.section = i }
                        if (i == vm.section) modifier = modifier.focusRequester(categoryFocus)
                        AppListItem(
                            selected = i == vm.section,
                            onClick = {
                                vm.section = i
                                focusManager.moveFocus(FocusDirection.Right)
                            },
                            modifier = modifier,
                            headlineContent = { Text(stringResource(label), maxLines = 1) },
                        )
                    }
                }
                androidx.compose.runtime.key(vm.section) {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxHeight().focusRestorer().onPreviewKeyEvent { e ->
                            // LEFT goes back to the open category, not to whichever one is level with this row.
                            e.type == KeyEventType.KeyDown && e.androidKeyCode == AndroidKeyEvent.KEYCODE_DPAD_LEFT &&
                                runCatching { categoryFocus.requestFocus() }.getOrDefault(false)
                        },
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        when (vm.section) {
                            0 -> {
                                item {
                                    SettingsRow(
                                        stringResource(R.string.settings_sources_accounts), onOpenSources, value = vm.provider.displayName,
                                        supporting = stringResource(R.string.settings_sources_supporting),
                                    )
                                }
                            }
                            1 -> {
                                item {
                                    SettingsRow(
                                        stringResource(R.string.settings_theme), vm::cycleTheme,
                                        value = stringResource(settings.theme.labelRes),
                                        supporting = stringResource(R.string.settings_theme_supporting),
                                    )
                                }
                            }
                            2 -> {
                                item {
                                    SettingsRow(
                                        stringResource(R.string.settings_video_quality), vm::cycleQuality, value = stringResource(settings.quality.labelRes),
                                        supporting = stringResource(R.string.settings_video_quality_supporting, PlatformProfile.MAX_VIDEO_HEIGHT),
                                    )
                                }
                                item {
                                    SettingsRow(
                                        stringResource(R.string.settings_resume), { vm.setResume(!settings.resumeLastChannel) },
                                        value = stringResource(if (settings.resumeLastChannel) R.string.common_on else R.string.common_off),
                                    )
                                }
                                item {
                                    SettingsRow(
                                        stringResource(R.string.settings_watch_next), { vm.setWatchNext(!settings.watchNextEnabled) },
                                        value = stringResource(if (settings.watchNextEnabled) R.string.common_on else R.string.common_off),
                                        supporting = stringResource(R.string.settings_watch_next_supporting),
                                    )
                                }
                                item {
                                    SettingsRow(
                                        stringResource(R.string.settings_audio_passthrough), { vm.setAudioPassthrough(!settings.audioPassthrough) },
                                        value = stringResource(if (settings.audioPassthrough) R.string.common_on else R.string.common_off),
                                        supporting = stringResource(R.string.settings_audio_passthrough_supporting),
                                    )
                                }
                            }
                            3 -> {
                                item { SettingsRow(stringResource(R.string.settings_hidden_channels), onOpenHidden, value = hidden.size.toString()) }
                                item { SettingsRow(stringResource(R.string.settings_reset_order), vm::resetChannelOrder) }
                                item { SettingsRow(stringResource(R.string.settings_clear_health), vm::clearStreamHealth, supporting = stringResource(R.string.settings_clear_health_supporting)) }
                                item {
                                    SettingsRow(
                                        stringResource(R.string.parental_title), onOpenParental,
                                        value = if (!parental.hasPin) stringResource(R.string.settings_parental_not_setup) else stringResource(if (parental.enabled) R.string.common_on else R.string.common_off),
                                        supporting = stringResource(R.string.settings_parental_supporting),
                                    )
                                }
                                item { SettingsRow(stringResource(R.string.settings_refresh_lineup), vm::refreshLineup, supporting = stringResource(R.string.settings_refresh_lineup_supporting)) }
                            }
                            4 -> {
                                if (reminders.isEmpty()) {
                                    item {
                                        Text(
                                            stringResource(R.string.settings_no_reminders),
                                            Modifier.padding(start = 16.dp),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                } else {
                                    items(reminders, key = { "reminder-${it.channelId}-${it.startMs}" }) { r ->
                                        SettingsRow(
                                            r.title,
                                            {
                                                vm.cancelReminder(r)
                                                // The row is about to leave the list: keep focus on the open category instead of
                                                // letting focus restoration fall to the first category (TV source).
                                                runCatching { categoryFocus.requestFocus() }
                                            },
                                            value = stringResource(R.string.settings_cancel),
                                            supporting = "${r.channelName} · ${dayTime(r.startMs)}",
                                        )
                                    }
                                }
                            }
                            5 -> {
                                item {
                                    SettingsRow(
                                        stringResource(R.string.settings_cached_data), vm::refreshUsage,
                                        value = usage?.let { mb(it.totalBytes) } ?: "…",
                                        supporting = usage?.let { stringResource(R.string.settings_cached_data_supporting, mb(it.httpBytes), mb(it.imageBytes)) },
                                    )
                                }
                                item { SettingsRow(stringResource(R.string.settings_clear_cache), vm::clearCache, supporting = stringResource(R.string.settings_clear_cache_supporting)) }
                            }
                            else -> {
                                item { Header(stringResource(R.string.settings_section_support)) }
                                item { SettingsRow(stringResource(R.string.settings_diagnostics), onOpenDiagnostics) }

                                item { Header(stringResource(R.string.settings_section_about)) }
                                item {
                                    Column(Modifier.padding(start = 16.dp, top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(stringResource(R.string.settings_about_version, BuildConfig.VERSION_NAME, PlatformProfile.NAME))
                                        Text(
                                            stringResource(R.string.settings_about_license),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            stringResource(R.string.settings_about_stack),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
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
    Column(Modifier.fillMaxSize().padding(start = Dimens.SafeH, end = Dimens.SafeH, top = 8.dp, bottom = Dimens.SafeV)) {
        ScreenHeader(stringResource(R.string.settings_hidden_channels), subtitle = stringResource(R.string.settings_hidden_subtitle))
        if (hidden.isEmpty()) {
            Text(stringResource(R.string.settings_nothing_hidden), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyColumn(Modifier.focusRestorer()) {
                items(hidden, key = { it.id }) { ch ->
                    SettingsRow(listOfNotNull(ch.number?.toString(), ch.name).joinToString("  "), { vm.unhide(ch) }, value = stringResource(R.string.common_show))
                }
            }
        }
    }
}
