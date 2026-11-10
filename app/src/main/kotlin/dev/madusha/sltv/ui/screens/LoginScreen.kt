package dev.madusha.sltv.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import dev.madusha.sltv.core.auth.AuthRepository
import dev.madusha.sltv.core.auth.AuthResult
import dev.madusha.sltv.core.auth.TokenStore
import dev.madusha.sltv.ui.appViewModel
import dev.madusha.sltv.ui.components.TvTextField
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch


class LoginViewModel(
    private val auth: AuthRepository,
    private val tokens: TokenStore,
) : ViewModel() {
    data class State(val busy: Boolean = false, val error: String? = null)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    fun submit(username: String, password: String, onSuccess: () -> Unit) {
        if (_state.value.busy) return
        if (username.isBlank() || password.isEmpty()) {
            _state.value = State(error = "Enter your username and password.")
            return
        }
        viewModelScope.launch {
            _state.value = State(busy = true)
            when (val result = auth.login(username, password)) {
                AuthResult.Success -> {
                    _state.value = State()
                    onSuccess()
                }
                is AuthResult.Failure -> _state.value = State(error = result.message)
            }
        }
    }

    /** The flow that actually works: Mac login with a device uid registered to the account. */
    fun submitDevice(deviceId: String, onSuccess: () -> Unit) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.value = State(busy = true)
            when (val result = auth.loginWithDevice(deviceId)) {
                AuthResult.Success -> {
                    _state.value = State()
                    onSuccess()
                }
                is AuthResult.Failure -> _state.value = State(error = result.message)
            }
        }
    }

    /** Pre-fills the device field with the store's resolved id (seed → saved → random). */
    suspend fun currentDeviceId(): String = tokens.deviceId()

    fun clearError() {
        if (_state.value.error != null) _state.value = _state.value.copy(error = null)
    }
}

/**
 * Two sign-in flows, one screen:
 *  - Username/password (default view) for account-shaped logins.
 *  - "Sign in with a device ID instead" — the VERIFIED working flow: `login_type:"Mac"`
 *    with a 16-hex device uid already paired to the Dialog account (empty credentials).
 *
 * The device field pre-fills with the store's resolved device id — on builds seeded via
 * gradle.properties (DIALOGTV_DEVICE_ID) that's the registered uid, so sign-in is one
 * D-pad press. On unseeded installs it shows the random per-install id that the backend
 * will reject until a real uid is entered.
 */
@Composable
fun LoginScreen(onLoggedIn: () -> Unit, onUsePublicEngine: () -> Unit = {}) {
    val vm = appViewModel { LoginViewModel(it.authRepository, it.tokenStore) }
    val state by vm.state.collectAsStateWithLifecycle()
    var mode by rememberSaveable { mutableStateOf("credentials") } // "credentials" | "device"
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var deviceId by rememberSaveable { mutableStateOf("") }
    var deviceLoaded by rememberSaveable { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val firstField = remember { FocusRequester() }
    LaunchedEffect(mode) {
        if (mode == "device" && !deviceLoaded) {
            deviceId = vm.currentDeviceId()
            deviceLoaded = true
        }
        runCatching { firstField.requestFocus() }
    }

    // ROOT-level vertical D-pad handling: once a text field's inner editor node takes
    // focus, BasicTextField consumes Up/Down for cursor movement and focus is trapped
    // (observed on the Onn stick — nothing outside the field could ever be reached).
    // The preview (capture) phase passes through this root modifier BEFORE the field
    // sees the event, so we do the directional move ourselves and consume it. Buttons
    // aren't affected: pressing Up/Down on a focused button runs the same moveFocus
    // normal traversal would have done.
    Column(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                val vertical = event.key == Key.DirectionDown || event.key == Key.DirectionUp
                if (event.type == KeyEventType.KeyDown && vertical) {
                    focusManager.moveFocus(
                        if (event.key == Key.DirectionDown) FocusDirection.Down else FocusDirection.Up,
                    )
                    true
                } else {
                    false
                }
            },
    ) {
        Column(Modifier.width(520.dp).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
            Text("Free TV", style = MaterialTheme.typography.displaySmall)
            Text(
                if (mode == "credentials") {
                    "Sign in with the account that owns your channels. Only what your account is entitled to is shown."
                } else {
                    "Enter the 16-character device ID of a TV already paired with your Dialog account " +
                        "(Dialog Play TV → Settings → About shows it). Sign-in is then silent on every launch."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp, bottom = 24.dp),
            )

            if (mode == "credentials") {
                TvTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = "Username",
                    modifier = Modifier.focusRequester(firstField),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                )
                TvTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = "Password",
                    modifier = Modifier.padding(top = 16.dp),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { vm.submit(username, password, onLoggedIn) }),
                )
            } else {
                TvTextField(
                    value = deviceId,
                    onValueChange = { deviceId = it.lowercase().take(16) },
                    label = "Device ID (16 hex characters)",
                    modifier = Modifier.focusRequester(firstField),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { vm.submitDevice(deviceId, onLoggedIn) }),
                )
            }

            state.error?.let {
                Text(it, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 16.dp))
            }
            Button(
                onClick = {
                    if (mode == "credentials") vm.submit(username, password, onLoggedIn)
                    else vm.submitDevice(deviceId, onLoggedIn)
                },
                enabled = !state.busy,
                modifier = Modifier.padding(top = 24.dp).align(Alignment.Start),
            ) {
                Text(if (state.busy) "Signing in…" else "Sign in")
            }
            OutlinedButton(
                onClick = {
                    mode = if (mode == "credentials") "device" else "credentials"
                    vm.clearError()
                },
                modifier = Modifier.padding(top = 12.dp).align(Alignment.Start),
            ) {
                Text(
                    if (mode == "credentials") "Sign in with a device ID instead"
                    else "Sign in with username and password instead",
                )
            }
            OutlinedButton(
                onClick = onUsePublicEngine,
                modifier = Modifier.padding(top = 12.dp).align(Alignment.Start),
            ) {
                Text("No Dialog account? Watch free PEO TV channels")
            }
        }
    }
}
