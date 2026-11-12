package dev.madusha.sltv.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.madusha.sltv.core.auth.AuthRepository
import dev.madusha.sltv.core.auth.AuthResult
import dev.madusha.sltv.core.auth.OtpSendResult
import dev.madusha.sltv.core.auth.TokenStore
import dev.madusha.sltv.ui.appViewModel
import dev.madusha.sltv.ui.components.TvTextField
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class DialogStep { Number, Code, Device }

data class DialogLoginUi(
    val step: DialogStep = DialogStep.Number,
    val busy: Boolean = false,
    val error: String? = null,
    val info: String? = null,
    val shownNumber: String = "",
    /** Where the SMS went, as the server reports it (masked); may differ from the number entered. */
    val maskedTarget: String? = null,
    val deviceId: String = "",
)

/**
 * Dialog Play sign-in (AUTH_FLOWS §1.7): number → SMS code → signed in. The device-ID path stays as an advanced option for
 * a TV already paired through the official app. Every call is made once per button press (no retries); wrong codes add a
 * client-side cooldown (3 s, 60 s after three failures, 5 min after a rate-limit answer). Codes are never stored or logged.
 */
class LoginViewModel(
    private val auth: AuthRepository,
    private val tokens: TokenStore,
) : ViewModel() {
    private val _ui = MutableStateFlow(DialogLoginUi())
    val ui: StateFlow<DialogLoginUi> = _ui.asStateFlow()

    private var number = ""
    private var failures = 0
    private var blockedUntil = 0L
    private var codeSentAt = 0L

    private fun now() = System.currentTimeMillis()

    fun sendCode(raw: String) {
        val n = auth.normalizeNumber(raw)
        if (n == null) {
            _ui.update { it.copy(error = "Enter the Dialog number on your account, like 077 123 4567 or 091 429 9106.") }
            return
        }
        send(n, first = true)
    }

    fun resend() {
        if (now() - codeSentAt < 30_000L) {
            _ui.update { it.copy(error = "A code was just sent. Give it a moment, then try again.") }
            return
        }
        send(number, first = false)
    }

    private fun send(n: String, first: Boolean) {
        if (_ui.value.busy) return
        _ui.update { it.copy(busy = true, error = null, info = null) }
        viewModelScope.launch {
            when (val r = auth.sendOtp(n)) {
                is OtpSendResult.Failed -> _ui.update { it.copy(busy = false, error = r.message) }
                is OtpSendResult.Sent -> {
                    number = n
                    codeSentAt = now()
                    _ui.update {
                        it.copy(
                            busy = false, step = DialogStep.Code, shownNumber = pretty(n), maskedTarget = r.maskedNumber,
                            info = if (first) null else "A new code is on its way.",
                        )
                    }
                }
            }
        }
    }

    fun verify(code: String, onSuccess: () -> Unit) {
        val wait = blockedUntil - now()
        if (wait > 0) {
            _ui.update { it.copy(error = "Please wait ${wait / 1000 + 1} s before trying again.") }
            return
        }
        if (code.length < 4) {
            _ui.update { it.copy(error = "Enter the code from the text message.") }
            return
        }
        if (_ui.value.busy) return
        _ui.update { it.copy(busy = true, error = null, info = null) }
        viewModelScope.launch {
            when (val r = auth.loginWithOtp(number, code.trim())) {
                AuthResult.Success -> {
                    failures = 0
                    _ui.update { it.copy(busy = false) }
                    onSuccess()
                }
                is AuthResult.Failure -> {
                    failures++
                    blockedUntil = now() + when {
                        r.message.startsWith("Too many") -> 5 * 60_000L
                        failures >= 3 -> 60_000L
                        else -> 3_000L
                    }
                    _ui.update { it.copy(busy = false, error = r.message) }
                }
            }
        }
    }

    fun showDevice() {
        _ui.update { it.copy(step = DialogStep.Device, error = null, info = null) }
        viewModelScope.launch { _ui.update { it.copy(deviceId = tokens.deviceId()) } }
    }

    /** The long-standing flow: Mac sign-in with a uid already paired to the account. */
    fun submitDevice(deviceId: String, onSuccess: () -> Unit) {
        if (_ui.value.busy) return
        _ui.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            when (val r = auth.loginWithDevice(deviceId)) {
                AuthResult.Success -> {
                    _ui.update { it.copy(busy = false) }
                    onSuccess()
                }
                is AuthResult.Failure -> _ui.update { it.copy(busy = false, error = r.message) }
            }
        }
    }

    fun back() = _ui.update { it.copy(step = DialogStep.Number, error = null, info = null) }

    /** "914299106" → "0 91 429 9106"-style grouping is guesswork; keep it plain and recognisable. */
    private fun pretty(n: String) = "0$n"
}

@Composable
fun LoginScreen(onLoggedIn: () -> Unit, onUsePublicEngine: () -> Unit = {}, onUsePeoAccount: () -> Unit = {}) {
    val vm = appViewModel { LoginViewModel(it.authRepository, it.tokenStore) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    val first = remember { FocusRequester() }
    var number by remember { mutableStateOf("") }
    var code by remember(ui.step) { mutableStateOf("") }
    var deviceId by remember(ui.step, ui.deviceId) { mutableStateOf(ui.deviceId) }

    LaunchedEffect(ui.step) { runCatching { first.requestFocus() } }
    BackHandler(enabled = ui.step != DialogStep.Number) { vm.back() }

    // Same root-level vertical D-pad handling as before: a focused text editor would otherwise trap Up/Down
    // (observed on the onn stick), so the directional move is done here, before the field sees the event.
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 64.dp)
            .onPreviewKeyEvent { event ->
                val vertical = event.key == Key.DirectionDown || event.key == Key.DirectionUp
                if (event.type == KeyEventType.KeyDown && vertical) {
                    focusManager.moveFocus(if (event.key == Key.DirectionDown) FocusDirection.Down else FocusDirection.Up)
                    true
                } else {
                    false
                }
            },
        horizontalArrangement = Arrangement.spacedBy(64.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Dialog Play", style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.primary)
            Text("Your channels, on the big screen.", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Sign in with the Dialog number on your account. Only what your account is entitled to is shown, and video plays on a Dialog connection.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Column(Modifier.width(520.dp).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
            val (title, subtitle) = when (ui.step) {
                DialogStep.Number -> "Sign in to Dialog Play" to "Enter the Dialog mobile or broadband number on your account. We'll text a code to the number registered on it."
                DialogStep.Code -> "Enter the code" to "We texted a code for ${ui.shownNumber}" + (ui.maskedTarget?.let { " to $it" } ?: "") + "."
                DialogStep.Device -> "Sign in with a device ID" to "For a TV already paired with your Dialog account: enter its 16-character device ID (Dialog Play TV → Settings → About)."
            }
            Text(title, style = MaterialTheme.typography.headlineMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp, bottom = 20.dp),
            )

            when (ui.step) {
                DialogStep.Number -> {
                    TvTextField(
                        value = number, onValueChange = { number = it }, label = "Dialog number",
                        modifier = Modifier.focusRequester(first),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { vm.sendCode(number) }),
                    )
                    Primary(if (ui.busy) "Sending…" else "Send code", ui.busy) { vm.sendCode(number) }
                    Secondary("Sign in with a device ID instead", vm::showDevice)
                    Secondary("Use the Free engine instead", onUsePublicEngine)
                    Secondary("Use PEO TV instead", onUsePeoAccount)
                }
                DialogStep.Code -> {
                    TvTextField(
                        value = code, onValueChange = { code = it.filter(Char::isDigit).take(6) }, label = "Code from the text message",
                        modifier = Modifier.focusRequester(first),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { vm.verify(code, onLoggedIn) }),
                    )
                    Primary(if (ui.busy) "Signing in…" else "Sign in", ui.busy) { vm.verify(code, onLoggedIn) }
                    Secondary("Send a new code", vm::resend)
                    Secondary("Use a different number", vm::back)
                }
                DialogStep.Device -> {
                    TvTextField(
                        value = deviceId, onValueChange = { deviceId = it.lowercase().take(16) }, label = "Device ID (16 hex characters)",
                        modifier = Modifier.focusRequester(first),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { vm.submitDevice(deviceId, onLoggedIn) }),
                    )
                    Primary(if (ui.busy) "Signing in…" else "Sign in", ui.busy) { vm.submitDevice(deviceId, onLoggedIn) }
                    Secondary("Back", vm::back)
                }
            }

            ui.info?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp)) }
            ui.error?.let { Text(it, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 16.dp)) }
        }
    }
}
