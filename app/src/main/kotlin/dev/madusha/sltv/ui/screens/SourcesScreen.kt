package dev.madusha.sltv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.madusha.sltv.App
import dev.madusha.sltv.AppContainer
import dev.madusha.sltv.R
import dev.madusha.sltv.core.provider.TvProvider
import dev.madusha.sltv.ui.appViewModel
import dev.madusha.sltv.ui.components.ScreenHeader
import dev.madusha.sltv.ui.theme.Dimens
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class SourcesViewModel(private val c: AppContainer) : ViewModel() {
    val active: TvProvider = c.provider

    private val _dialogSignedIn = MutableStateFlow<Boolean?>(null)
    val dialogSignedIn: StateFlow<Boolean?> = _dialogSignedIn.asStateFlow()

    private val _peoSignedIn = MutableStateFlow<Boolean?>(null)
    val peoSignedIn: StateFlow<Boolean?> = _peoSignedIn.asStateFlow()

    private val _peoPhone = MutableStateFlow<String?>(null)
    val peoPhone: StateFlow<String?> = _peoPhone.asStateFlow()

    private val _deviceId = MutableStateFlow("")
    val deviceId: StateFlow<String> = _deviceId.asStateFlow()

    private val _deviceForgotten = MutableStateFlow(false)
    val deviceForgotten: StateFlow<Boolean> = _deviceForgotten.asStateFlow()

    init {
        viewModelScope.launch {
            _dialogSignedIn.value = c.tokenStore.load() != null
            _deviceId.value = c.tokenStore.deviceId()
            _peoSignedIn.value = c.peoAccount.isSignedIn()
            _peoPhone.value = c.peoAccount.phone?.let(::maskPhone)
        }
    }

    fun signOutPeo(onDone: () -> Unit) {
        viewModelScope.launch {
            c.peoAccount.clear()
            c.wipeAccountData() // entitlements and guide rows belong to the account, not the TV
            onDone()
        }
    }

    /** Replaces the device identity with a fresh random id; the TV must be paired again. */
    fun forgetDevice() {
        viewModelScope.launch {
            _deviceId.value = c.tokenStore.forgetDevice()
            _deviceForgotten.value = true
        }
    }

    /** Persists the choice and restarts the process (the object graph is built per source). */
    fun switchTo(next: TvProvider) {
        viewModelScope.launch {
            c.wipeAccountData()
            (c.app as App).switchProvider(next)
        }
    }

    fun signOut(onDone: () -> Unit) {
        viewModelScope.launch {
            c.authRepository.logout()
            onDone()
        }
    }
}

/**
 * Both TV sources side by side, as equals. The active one is marked and offers its account actions;
 * the other offers a switch (confirm + restart). Lives in the sidebar (bottom) so it is one press away from anywhere.
 */
@Composable
fun SourcesScreen(onOpenDevices: () -> Unit, onSignedOut: () -> Unit, onPeoSignedOut: () -> Unit) {
    val vm = appViewModel { SourcesViewModel(it) }
    val signedIn by vm.dialogSignedIn.collectAsStateWithLifecycle()
    val deviceId by vm.deviceId.collectAsStateWithLifecycle()
    val deviceForgotten by vm.deviceForgotten.collectAsStateWithLifecycle()
    val peoSignedIn by vm.peoSignedIn.collectAsStateWithLifecycle()
    val peoPhone by vm.peoPhone.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf<TvProvider?>(null) }

    Column(
        Modifier.fillMaxSize().padding(start = 16.dp, end = Dimens.SafeH, top = Dimens.SafeV, bottom = Dimens.SafeV),
    ) {
        ScreenHeader(
            stringResource(R.string.sources_title),
            subtitle = stringResource(R.string.sources_subtitle),
        )
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            val freeActive = vm.active == TvProvider.PEO_PUBLIC
            val peoActive = vm.active == TvProvider.PEO_ACCOUNT
            val dialogActive = vm.active == TvProvider.DIALOG

            SourceCard(
                modifier = Modifier.weight(1f),
                name = TvProvider.PEO_PUBLIC.displayName,
                tagline = stringResource(R.string.sources_free_tagline),
                facts = listOf(
                    stringResource(R.string.sources_free_fact_1),
                    stringResource(R.string.sources_free_fact_2),
                    stringResource(R.string.sources_free_fact_3),
                ),
                status = null,
                active = freeActive,
            ) {
                if (freeActive) {
                    Text(stringResource(R.string.sources_watching_engine), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Button(onClick = { confirm = TvProvider.PEO_PUBLIC }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.sources_switch_to, TvProvider.PEO_PUBLIC.displayName))
                    }
                }
            }

            SourceCard(
                modifier = Modifier.weight(1f),
                name = TvProvider.PEO_ACCOUNT.displayName,
                tagline = stringResource(R.string.sources_peo_tagline),
                facts = listOf(
                    stringResource(R.string.sources_peo_fact_1),
                    stringResource(R.string.sources_peo_fact_2),
                    stringResource(R.string.sources_peo_fact_3),
                ),
                status = when (peoSignedIn) {
                    true -> peoPhone?.let { stringResource(R.string.sources_signed_in_as, it) } ?: stringResource(R.string.sources_signed_in)
                    false -> stringResource(R.string.sources_not_signed_in)
                    null -> null
                },
                active = peoActive,
            ) {
                if (!peoActive) {
                    Button(onClick = { confirm = TvProvider.PEO_ACCOUNT }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.sources_switch_to, TvProvider.PEO_ACCOUNT.displayName))
                    }
                    if (peoSignedIn == false) {
                        Text(
                            stringResource(R.string.sources_peo_signin_after_restart),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    Button(onClick = { vm.signOutPeo(onPeoSignedOut) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.common_sign_out)) }
                }
            }

            SourceCard(
                modifier = Modifier.weight(1f),
                name = TvProvider.DIALOG.displayName,
                tagline = stringResource(R.string.sources_dialog_tagline),
                facts = listOf(
                    stringResource(R.string.sources_dialog_fact_1),
                    stringResource(R.string.sources_dialog_fact_2),
                ),
                status = when (signedIn) {
                    true -> stringResource(R.string.sources_signed_in)
                    false -> stringResource(R.string.sources_not_signed_in)
                    null -> null
                },
                active = dialogActive,
            ) {
                if (!dialogActive) {
                    Button(onClick = { confirm = TvProvider.DIALOG }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.sources_switch_to, TvProvider.DIALOG.displayName))
                    }
                    if (signedIn == false) {
                        Text(
                            stringResource(R.string.sources_signin_after_restart),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    Button(onClick = onOpenDevices, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.devices_title)) }
                    Button(onClick = { vm.signOut(onSignedOut) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.common_sign_out)) }
                    if (deviceId.isNotBlank()) {
                        var reveal by remember { mutableStateOf(false) }
                        var confirmForget by remember { mutableStateOf(false) }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                stringResource(R.string.sources_advanced_device_id, if (reveal) deviceId else maskDeviceId(deviceId)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(onClick = { reveal = !reveal }) { Text(stringResource(if (reveal) R.string.common_hide else R.string.common_show)) }
                        }
                        if (deviceForgotten) {
                            Text(
                                stringResource(R.string.sources_device_forgotten),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        } else {
                            Button(onClick = { confirmForget = true }, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.sources_forget_device))
                            }
                        }
                        if (confirmForget) {
                            Dialog(onDismissRequest = { confirmForget = false }) {
                                Surface(shape = RoundedCornerShape(16.dp)) {
                                    Column(Modifier.padding(32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        val cancelFocus = remember { FocusRequester() }
                                        LaunchedEffect(Unit) { runCatching { cancelFocus.requestFocus() } }
                                        Text(stringResource(R.string.sources_forget_title), style = MaterialTheme.typography.titleLarge)
                                        Text(
                                            stringResource(R.string.sources_forget_body),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Button(onClick = { confirmForget = false; vm.forgetDevice() }) { Text(stringResource(R.string.sources_forget)) }
                                        Button(onClick = { confirmForget = false }, modifier = Modifier.focusRequester(cancelFocus)) {
                                            Text(stringResource(R.string.common_cancel))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    confirm?.let { next ->
        Dialog(onDismissRequest = { confirm = null }) {
            Surface(shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val cancelFocus = remember { FocusRequester() }
                    LaunchedEffect(Unit) { runCatching { cancelFocus.requestFocus() } }
                    Text(stringResource(R.string.sources_switch_title, next.displayName), style = MaterialTheme.typography.titleLarge)
                    Text(
                        stringResource(R.string.sources_switch_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = { vm.switchTo(next) }) { Text(stringResource(R.string.sources_switch_restart)) }
                    Button(onClick = { confirm = null }, modifier = Modifier.focusRequester(cancelFocus)) { Text(stringResource(R.string.common_cancel)) }
                }
            }
        }
    }
}

@Composable
private fun SourceCard(
    modifier: Modifier,
    name: String,
    tagline: String,
    facts: List<String>,
    status: String?,
    active: Boolean,
    actions: @Composable ColumnScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(Dimens.CardRadius + 4.dp)
    Column(
        modifier
            .background(scheme.surfaceVariant.copy(alpha = 0.35f), shape)
            .border(if (active) 2.dp else 1.dp, if (active) scheme.primary else scheme.onSurface.copy(alpha = 0.12f), shape)
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(name, style = MaterialTheme.typography.headlineSmall)
            if (active) {
                Box(Modifier.background(scheme.primary.copy(alpha = 0.22f), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 3.dp)) {
                    Text(stringResource(R.string.sources_active_badge), style = MaterialTheme.typography.labelSmall, color = scheme.primary)
                }
            }
        }
        Text(tagline, style = MaterialTheme.typography.titleSmall, color = scheme.onSurfaceVariant)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            facts.forEach { Text(stringResource(R.string.sources_fact_bullet, it), style = MaterialTheme.typography.bodyMedium) }
        }
        status?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = scheme.primary) }
        Spacer(Modifier.weight(1f))
        actions()
    }
}

/** "94771234567" → "+94 77 ••• 4567": enough to recognise the number, not enough to read it off a TV across the room. */
private fun maskPhone(p: String): String =
    if (p.length >= 11) "+${p.take(2)} ${p.substring(2, 4)} ••• ${p.takeLast(4)}" else "••• ${p.takeLast(3)}"

/** Keeps the last 4 characters; the id is a credential, not something to read off a TV. */
private fun maskDeviceId(id: String): String =
    if (id.length > 4) "•".repeat(id.length - 4) + id.takeLast(4) else "••••"
