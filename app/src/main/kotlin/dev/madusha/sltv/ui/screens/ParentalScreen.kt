package dev.madusha.sltv.ui.screens

import dev.madusha.sltv.ui.components.AppButton
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.madusha.sltv.AppContainer
import dev.madusha.sltv.R
import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.parental.ParentalState
import dev.madusha.sltv.core.parental.VerifyResult
import dev.madusha.sltv.core.util.stateInUi
import dev.madusha.sltv.ui.appViewModel
import dev.madusha.sltv.ui.components.PinOverlay
import dev.madusha.sltv.ui.components.ScreenHeader
import dev.madusha.sltv.ui.components.SettingsRow
import dev.madusha.sltv.ui.theme.Dimens
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch


enum class ParentalStep { Enter, Menu, SetNew, SetConfirm, ChangeCurrent, ChangeNew, ChangeConfirm, Channels, ConfirmForgot }

data class ParentalUi(
    val step: ParentalStep = ParentalStep.Menu,
    val error: String? = null,
    val busy: Boolean = false,
)

/**
 * Settings → Parental controls. Entering the screen requires the PIN once one exists, otherwise a child
 * could simply switch the controls off. Everything here is local: no server endpoint is called.
 */
class ParentalViewModel(private val c: AppContainer) : ViewModel() {
    private val _ui = MutableStateFlow(ParentalUi(step = ParentalStep.Enter, busy = true)) // never expose the menu before enter() decides
    val ui: StateFlow<ParentalUi> = _ui.asStateFlow()

    val state: StateFlow<ParentalState> =
        c.parental.state.stateInUi(viewModelScope, ParentalState())
    val channels: StateFlow<List<Channel>> =
        c.channels.channels.map { it.orEmpty() }.stateInUi(viewModelScope, emptyList())
    /** Distinct min_age values from age_ratings (fallback list until the first fetch lands). */
    val ratingChoices: StateFlow<List<Int>> = c.parental.ageRatings
        .map { l -> l.map { it.minAge }.distinct().sorted().ifEmpty { listOf(0, 7, 12, 16, 18) } }
        .stateInUi(viewModelScope, listOf(0, 7, 12, 16, 18))

    private var pending: String? = null
    private var currentPin: String? = null

    /** Every entry re-asks for the PIN (this ViewModel outlives the screen). */
    fun enter() {
        viewModelScope.launch {
            _ui.value = ParentalUi(step = ParentalStep.Enter, busy = true) // hide the menu until we know
            val has = c.parental.state.first().hasPin
            _ui.value = ParentalUi(step = if (has) ParentalStep.Enter else ParentalStep.Menu)
            if (c.provider.hasAgeRatings) c.parental.refreshAgeRatings()
        }
    }

    /** Leaving the screen: forget any half-finished PIN flow. */
    fun leave() {
        pending = null
        currentPin = null
        _ui.value = ParentalUi(step = ParentalStep.Enter, busy = true)
    }

    fun goTo(step: ParentalStep) = _ui.update { it.copy(step = step, error = null) }

    fun onPin(pin: String) {
        when (_ui.value.step) {
            ParentalStep.Enter -> verify(pin) { goTo(ParentalStep.Menu) }
            ParentalStep.SetNew -> { pending = pin; goTo(ParentalStep.SetConfirm) }
            ParentalStep.SetConfirm -> confirmNew(pin, current = null)
            ParentalStep.ChangeCurrent -> verify(pin) { currentPin = pin; goTo(ParentalStep.ChangeNew) }
            ParentalStep.ChangeNew -> { pending = pin; goTo(ParentalStep.ChangeConfirm) }
            ParentalStep.ChangeConfirm -> confirmNew(pin, current = currentPin)
            else -> Unit
        }
    }

    private fun confirmNew(pin: String, current: String?) {
        if (pin != pending) {
            pending = null
            _ui.value = ParentalUi(step = if (current == null) ParentalStep.SetNew else ParentalStep.ChangeNew, error = c.app.getString(R.string.parental_pins_mismatch))
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(busy = true) }
            c.parental.setPin(pin, current).fold(
                onSuccess = { _ui.value = ParentalUi(step = ParentalStep.Menu) },
                onFailure = { e -> _ui.value = ParentalUi(step = ParentalStep.Menu, error = e.message) },
            )
            pending = null
            currentPin = null
        }
    }

    private fun verify(pin: String, onOk: () -> Unit) {
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null) }
            when (val r = c.parental.verify(pin)) {
                VerifyResult.Ok -> { _ui.update { it.copy(busy = false) }; onOk() }
                is VerifyResult.Wrong -> _ui.update { it.copy(busy = false, error = c.app.getString(R.string.parental_wrong_pin, r.attemptsLeft)) }
                is VerifyResult.LockedOut -> _ui.update {
                    it.copy(busy = false, error = c.app.getString(R.string.parental_locked_out, (r.untilMs - System.currentTimeMillis()) / 60_000 + 1))
                }
            }
        }
    }

    fun setEnabled(on: Boolean) = viewModelScope.launch { c.parental.setEnabled(on) }

    fun cycleMaxRating() {
        val choices = ratingChoices.value
        val cur = state.value.maxRating
        val next = choices.firstOrNull { it > cur } ?: choices.first()
        viewModelScope.launch { c.parental.setMaxRating(next) }
    }

    fun toggleLock(channel: Channel) {
        val locked = channel.id in state.value.lockedChannelIds
        viewModelScope.launch { c.parental.setChannelLocked(channel.id, !locked) }
    }

    /** "Forgot PIN": sign the device out first, then wipe the parental settings (§6). */
    val hasAccount: Boolean get() = c.provider.hasAccount

    fun forgotPin(onSignedOut: () -> Unit) {
        viewModelScope.launch {
            if (c.provider.hasAccount) c.authRepository.logout()
            c.parental.resetAll()
            onSignedOut()
        }
    }
}

@Composable
fun ParentalScreen(onSignedOut: () -> Unit) {
    val vm = appViewModel { ParentalViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val st by vm.state.collectAsStateWithLifecycle()
    val channels by vm.channels.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { vm.enter() }
    DisposableEffect(Unit) { onDispose { vm.leave() } }

    BackHandler(enabled = ui.step in setOf(ParentalStep.Channels, ParentalStep.ConfirmForgot, ParentalStep.SetNew, ParentalStep.SetConfirm, ParentalStep.ChangeCurrent, ParentalStep.ChangeNew, ParentalStep.ChangeConfirm)) {
        vm.goTo(ParentalStep.Menu)
    }

    Box(Modifier.fillMaxSize()) {
        when (ui.step) {
            ParentalStep.Enter -> PinOverlay(stringResource(R.string.pin_enter), vm::onPin, subtitle = stringResource(R.string.parental_protected), error = ui.error, busy = ui.busy)
            ParentalStep.SetNew -> PinOverlay(stringResource(R.string.pin_choose), vm::onPin, error = ui.error, onCancel = { vm.goTo(ParentalStep.Menu) })
            ParentalStep.SetConfirm -> PinOverlay(stringResource(R.string.pin_confirm), vm::onPin, busy = ui.busy, error = ui.error, onCancel = { vm.goTo(ParentalStep.Menu) })
            ParentalStep.ChangeCurrent -> PinOverlay(stringResource(R.string.pin_current), vm::onPin, error = ui.error, busy = ui.busy, onCancel = { vm.goTo(ParentalStep.Menu) })
            ParentalStep.ChangeNew -> PinOverlay(stringResource(R.string.pin_new), vm::onPin, error = ui.error, onCancel = { vm.goTo(ParentalStep.Menu) })
            ParentalStep.ChangeConfirm -> PinOverlay(stringResource(R.string.pin_confirm_new), vm::onPin, busy = ui.busy, error = ui.error, onCancel = { vm.goTo(ParentalStep.Menu) })
            ParentalStep.Channels -> ChannelLocks(channels, st, vm)
            ParentalStep.ConfirmForgot -> ForgotConfirm(onCancel = { vm.goTo(ParentalStep.Menu) }, onConfirm = { vm.forgotPin(onSignedOut) }, hasAccount = vm.hasAccount)
            ParentalStep.Menu -> MenuList(vm, st, ui.error)
        }
    }
}

@Composable
private fun MenuList(vm: ParentalViewModel, st: ParentalState, error: String?) {
    LazyColumn(
        Modifier.fillMaxSize().focusRestorer(),
        contentPadding = PaddingValues(horizontal = Dimens.SafeH, vertical = Dimens.SafeV),
    ) {
        item {
            ScreenHeader(
                stringResource(R.string.parental_title),
                subtitle = stringResource(R.string.parental_subtitle),
            )
        }
        error?.let { item { Text(it, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp)) } }
        if (!st.hasPin) {
            item { SettingsRow(stringResource(R.string.parental_set_pin), { vm.goTo(ParentalStep.SetNew) }, supporting = stringResource(R.string.parental_set_pin_supporting)) }
        } else {
            item { SettingsRow(stringResource(R.string.parental_title), { vm.setEnabled(!st.enabled) }, value = stringResource(if (st.enabled) R.string.common_on else R.string.common_off)) }
            item {
                SettingsRow(
                    stringResource(R.string.parental_require_above), vm::cycleMaxRating,
                    value = stringResource(R.string.parental_rating_value, st.maxRating), supporting = stringResource(R.string.parental_require_above_supporting),
                )
            }
            item { SettingsRow(stringResource(R.string.parental_locked_channels), { vm.goTo(ParentalStep.Channels) }, value = st.lockedChannelIds.size.toString()) }
            item { SettingsRow(stringResource(R.string.parental_change_pin), { vm.goTo(ParentalStep.ChangeCurrent) }) }
            item {
                SettingsRow(
                    stringResource(R.string.parental_forgot_pin), { vm.goTo(ParentalStep.ConfirmForgot) },
                    supporting = stringResource(R.string.parental_forgot_pin_supporting),
                )
            }
        }
    }
}

@Composable
private fun ChannelLocks(channels: List<Channel>, st: ParentalState, vm: ParentalViewModel) {
    Column(Modifier.fillMaxSize().padding(horizontal = Dimens.SafeH, vertical = Dimens.SafeV)) {
        ScreenHeader(stringResource(R.string.parental_locked_channels), subtitle = stringResource(R.string.parental_locked_channels_subtitle))
        LazyColumn(Modifier.focusRestorer()) {
            items(channels, key = { it.id }) { ch ->
                SettingsRow(
                    listOfNotNull(ch.number?.toString(), ch.name).joinToString("  "),
                    { vm.toggleLock(ch) },
                    value = if (ch.id in st.lockedChannelIds) stringResource(R.string.parental_locked_badge) else "",
                )
            }
        }
    }
}

@Composable
private fun ForgotConfirm(onCancel: () -> Unit, onConfirm: () -> Unit, hasAccount: Boolean) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(48.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.parental_reset_title), style = MaterialTheme.typography.headlineSmall)
            Text(
                if (hasAccount) stringResource(R.string.parental_reset_body_account)
                else stringResource(R.string.parental_reset_body),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AppButton(onClick = onCancel) { Text(stringResource(R.string.common_cancel)) }
            AppButton(onClick = onConfirm) { Text(stringResource(if (hasAccount) R.string.parental_sign_out_and_reset else R.string.common_reset)) }
        }
    }
}
