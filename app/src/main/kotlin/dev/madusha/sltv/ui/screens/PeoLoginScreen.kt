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
import dev.madusha.sltv.AppContainer
import dev.madusha.sltv.core.provider.peo.PeoNumberState
import dev.madusha.sltv.core.provider.peo.PeoOutcome
import dev.madusha.sltv.ui.appViewModel
import dev.madusha.sltv.ui.components.TvTextField
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class PeoStep { Phone, Password, ForgotCode, ForgotNew, SignupCode, SignupDetails, Profile }

data class PeoLoginUi(
    val step: PeoStep = PeoStep.Phone,
    val busy: Boolean = false,
    val error: String? = null,
    val info: String? = null,
    val shownPhone: String = "",
    val signedIn: Boolean = false,
)

/**
 * The PEO TV account flows as one small state machine. Every network call happens on an explicit button press and is
 * made once; failed password sign-ins additionally enforce a client-side cooldown (3 s, then 60 s after three
 * failures, 5 min after a lock/rate-limit answer) so a mistyped password can never be hammered into an account lock.
 */
class PeoLoginViewModel(private val c: AppContainer) : ViewModel() {
    private val api get() = checkNotNull(c.peo.auth) { "PEO account engine is not active" }

    private val _ui = MutableStateFlow(PeoLoginUi())
    val ui: StateFlow<PeoLoginUi> = _ui.asStateFlow()

    private var phone = ""
    private var failures = 0
    private var blockedUntil = 0L
    private var codeSentAt = 0L

    private fun launchOp(block: suspend () -> Unit) {
        if (_ui.value.busy) return
        _ui.update { it.copy(busy = true, error = null, info = null) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(error = "Something went wrong (${e.javaClass.simpleName}). Try again.") }
            } finally {
                _ui.update { it.copy(busy = false) }
            }
        }
    }

    private fun fail(f: PeoOutcome.Fail) = _ui.update { it.copy(error = f.message) }
    private fun go(step: PeoStep, info: String? = null) = _ui.update { it.copy(step = step, info = info, error = null) }

    fun checkNumber(raw: String) {
        val p = api.normalizePhone(raw)
        if (p == null) {
            _ui.update { it.copy(error = "Enter a Sri Lankan mobile number, like 077 123 4567.") }
            return
        }
        launchOp {
            phone = p
            _ui.update { it.copy(shownPhone = pretty(p)) }
            when (val r = api.validate(p)) {
                is PeoOutcome.Fail -> fail(r)
                is PeoOutcome.Ok -> when (r.value) {
                    PeoNumberState.EXISTS -> go(PeoStep.Password)
                    PeoNumberState.NEW -> when (val s = api.sendSignupCode(p)) {
                        is PeoOutcome.Fail -> fail(s)
                        is PeoOutcome.Ok -> { codeSentAt = now(); go(PeoStep.SignupCode, "We texted a code to ${pretty(p)}.") }
                    }
                }
            }
        }
    }

    fun login(password: String) {
        blockedMessage()?.let { m -> _ui.update { it.copy(error = m) }; return }
        if (password.isEmpty()) {
            _ui.update { it.copy(error = "Enter your password.") }
            return
        }
        launchOp {
            when (val r = api.login(phone, password)) {
                is PeoOutcome.Ok -> {
                    failures = 0
                    if (r.value) go(PeoStep.Profile) else _ui.update { it.copy(signedIn = true) }
                }
                is PeoOutcome.Fail -> {
                    failures++
                    blockedUntil = now() + when {
                        r.code == 423 || r.code == 429 -> 5 * 60_000L
                        failures >= 3 -> 60_000L
                        else -> 3_000L
                    }
                    fail(r)
                }
            }
        }
    }

    fun startForgot() = sendCode(forgot = true, then = PeoStep.ForgotCode)

    fun resendCode() {
        val forgot = _ui.value.step == PeoStep.ForgotCode
        if (now() - codeSentAt < 30_000L) {
            _ui.update { it.copy(error = "A code was just sent. Give it a moment, then try again.") }
            return
        }
        sendCode(forgot, then = _ui.value.step)
    }

    private fun sendCode(forgot: Boolean, then: PeoStep) {
        launchOp {
            val r = if (forgot) api.sendResetCode(phone) else api.sendSignupCode(phone)
            when (r) {
                is PeoOutcome.Fail -> fail(r)
                is PeoOutcome.Ok -> { codeSentAt = now(); go(then, "We texted a code to ${pretty(phone)}.") }
            }
        }
    }

    fun verifyReset(code: String) {
        if (code.length < 4) return _ui.update { it.copy(error = "Enter the code from the text message.") }
        launchOp {
            when (val r = api.verifyResetCode(phone, code.trim())) {
                is PeoOutcome.Fail -> fail(r)
                is PeoOutcome.Ok -> go(PeoStep.ForgotNew)
            }
        }
    }

    fun resetPassword(pw: String, again: String) {
        passwordProblem(pw, again)?.let { m -> return _ui.update { it.copy(error = m) } }
        launchOp {
            when (val r = api.resetPassword(phone, pw)) {
                is PeoOutcome.Fail -> fail(r)
                is PeoOutcome.Ok -> go(PeoStep.Password, "Password updated. Sign in with the new one.")
            }
        }
    }

    fun verifySignup(code: String) {
        if (code.length < 4) return _ui.update { it.copy(error = "Enter the code from the text message.") }
        launchOp {
            when (val r = api.verifySignupCode(phone, code.trim())) {
                is PeoOutcome.Fail -> fail(r)
                is PeoOutcome.Ok -> go(PeoStep.SignupDetails)
            }
        }
    }

    fun signup(name: String, pw: String, again: String) {
        if (name.isBlank()) return _ui.update { it.copy(error = "Enter your name.") }
        passwordProblem(pw, again)?.let { m -> return _ui.update { it.copy(error = m) } }
        launchOp {
            when (val r = api.signup(phone, pw, name.trim())) {
                is PeoOutcome.Fail -> fail(r)
                is PeoOutcome.Ok -> if (r.value) go(PeoStep.Profile) else _ui.update { it.copy(signedIn = true) }
            }
        }
    }

    fun createProfile(name: String) {
        if (name.isBlank()) return _ui.update { it.copy(error = "Give the profile a name.") }
        launchOp {
            when (val r = api.createProfile(name.trim())) {
                is PeoOutcome.Fail -> fail(r)
                is PeoOutcome.Ok -> _ui.update { it.copy(signedIn = true) }
            }
        }
    }

    /** If the profile can't be created the account is still signed in; let the user carry on and see what plays. */
    fun skipProfile() = _ui.update { it.copy(signedIn = true) }

    fun back() = when (_ui.value.step) {
        PeoStep.ForgotCode, PeoStep.ForgotNew -> go(PeoStep.Password)
        PeoStep.Profile -> Unit
        else -> go(PeoStep.Phone)
    }

    private fun passwordProblem(pw: String, again: String): String? = when {
        pw.length < 6 -> "Use at least 6 characters."
        pw != again -> "The two passwords don't match."
        else -> null
    }

    private fun blockedMessage(): String? {
        val left = blockedUntil - now()
        return if (left > 0) "Please wait ${left / 1000 + 1} s before trying again." else null
    }

    private fun now() = System.currentTimeMillis()

    /** "94771234567" → "+94 77 123 4567". */
    private fun pretty(p: String) = if (p.length == 11) "+${p.take(2)} ${p.substring(2, 4)} ${p.substring(4, 7)} ${p.substring(7)}" else p
}

@Composable
fun PeoLoginScreen(onSignedIn: () -> Unit, onUseFree: () -> Unit, onUseDialog: () -> Unit) {
    val vm = appViewModel { PeoLoginViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    val first = remember { FocusRequester() }
    var phone by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    // Secrets and codes are dropped whenever the step changes.
    var pass by remember(ui.step) { mutableStateOf("") }
    var pass2 by remember(ui.step) { mutableStateOf("") }
    var code by remember(ui.step) { mutableStateOf("") }

    LaunchedEffect(ui.signedIn) { if (ui.signedIn) onSignedIn() }
    LaunchedEffect(ui.step) { runCatching { first.requestFocus() } }
    BackHandler(enabled = ui.step != PeoStep.Phone && ui.step != PeoStep.Profile) { vm.back() }

    // Same root-level vertical D-pad handling as the Dialog sign-in: a focused text editor would otherwise trap Up/Down.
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
            Text("PEO TV", style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.primary)
            Text("Your account, on the big screen.", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Sign in with your PEO TV number, or create an account in a minute. Prefer not to? The Free engine needs no account.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Column(Modifier.width(520.dp).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
            val (title, subtitle) = when (ui.step) {
                PeoStep.Phone -> "Sign in or sign up" to "Enter your mobile number. We'll check whether it already has a PEO TV account."
                PeoStep.Password -> "Welcome back" to "Signing in as ${ui.shownPhone}."
                PeoStep.ForgotCode -> "Reset your password" to "Enter the code we texted to ${ui.shownPhone}."
                PeoStep.ForgotNew -> "Choose a new password" to "Use at least 6 characters."
                PeoStep.SignupCode -> "Create your account" to "There's no PEO TV account for ${ui.shownPhone} yet. Enter the code we texted to create one."
                PeoStep.SignupDetails -> "Almost there" to "Your name, and a password for this account."
                PeoStep.Profile -> "Create your profile" to "Profiles keep viewing settings apart. You can manage them later in the PEO TV app."
            }
            Text(title, style = MaterialTheme.typography.headlineMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp, bottom = 20.dp),
            )

            when (ui.step) {
                PeoStep.Phone -> {
                    TvTextField(
                        value = phone, onValueChange = { phone = it }, label = "Mobile number",
                        modifier = Modifier.focusRequester(first),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { vm.checkNumber(phone) }),
                    )
                    Primary("Continue", ui.busy) { vm.checkNumber(phone) }
                    Secondary("Use the Free engine instead", onUseFree)
                    Secondary("Use Dialog Play instead", onUseDialog)
                }
                PeoStep.Password -> {
                    TvTextField(
                        value = pass, onValueChange = { pass = it }, label = "Password",
                        modifier = Modifier.focusRequester(first),
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { vm.login(pass) }),
                    )
                    Primary(if (ui.busy) "Signing in…" else "Sign in", ui.busy) { vm.login(pass) }
                    Secondary("Forgot password?", vm::startForgot)
                    Secondary("Use a different number", vm::back)
                }
                PeoStep.ForgotCode, PeoStep.SignupCode -> {
                    TvTextField(
                        value = code, onValueChange = { code = it.filter(Char::isDigit).take(8) }, label = "Code from the text message",
                        modifier = Modifier.focusRequester(first),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { if (ui.step == PeoStep.ForgotCode) vm.verifyReset(code) else vm.verifySignup(code) }),
                    )
                    Primary("Verify", ui.busy) { if (ui.step == PeoStep.ForgotCode) vm.verifyReset(code) else vm.verifySignup(code) }
                    Secondary("Send a new code", vm::resendCode)
                    Secondary("Back", vm::back)
                }
                PeoStep.ForgotNew -> {
                    TvTextField(
                        value = pass, onValueChange = { pass = it }, label = "New password",
                        modifier = Modifier.focusRequester(first),
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                    )
                    TvTextField(
                        value = pass2, onValueChange = { pass2 = it }, label = "Repeat the new password",
                        modifier = Modifier.padding(top = 16.dp),
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { vm.resetPassword(pass, pass2) }),
                    )
                    Primary("Set password", ui.busy) { vm.resetPassword(pass, pass2) }
                    Secondary("Back", vm::back)
                }
                PeoStep.SignupDetails -> {
                    TvTextField(
                        value = name, onValueChange = { name = it }, label = "Your name",
                        modifier = Modifier.focusRequester(first),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                    )
                    TvTextField(
                        value = pass, onValueChange = { pass = it }, label = "Password",
                        modifier = Modifier.padding(top = 16.dp),
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                    )
                    TvTextField(
                        value = pass2, onValueChange = { pass2 = it }, label = "Repeat the password",
                        modifier = Modifier.padding(top = 16.dp),
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { vm.signup(name, pass, pass2) }),
                    )
                    Primary(if (ui.busy) "Creating…" else "Create account", ui.busy) { vm.signup(name, pass, pass2) }
                    Secondary("Back", vm::back)
                }
                PeoStep.Profile -> {
                    TvTextField(
                        value = name, onValueChange = { name = it }, label = "Profile name",
                        modifier = Modifier.focusRequester(first),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { vm.createProfile(name) }),
                    )
                    Primary(if (ui.busy) "Creating…" else "Create profile", ui.busy) { vm.createProfile(name) }
                    if (ui.error != null) Secondary("Continue without a profile", vm::skipProfile)
                }
            }

            ui.info?.let {
                Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp))
            }
            ui.error?.let {
                Text(it, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 16.dp))
            }
        }
    }
}

@Composable
internal fun Primary(label: String, busy: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = !busy, modifier = Modifier.padding(top = 24.dp)) { Text(label) }
}

@Composable
internal fun Secondary(label: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.padding(top = 12.dp)) { Text(label) }
}
