package dev.madusha.sltv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.madusha.sltv.R
import dev.madusha.sltv.ui.TabMemory


/**
 * Centred message with a Retry button (the shared error language). Focuses the button on show by default;
 * pass [autoFocus] = false when the error sits next to a list the user is still browsing.
 */
@Composable
fun ErrorRetry(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier, autoFocus: Boolean = true) {
    val focus = remember { FocusRequester() }
    if (autoFocus) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(
        modifier = modifier.fillMaxSize().padding(48.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message)
        Box(Modifier.height(16.dp))
        Button(onClick = onRetry, modifier = Modifier.focusRequester(focus)) { Text(stringResource(R.string.common_retry)) }
    }
}

@Composable
fun OfflineBanner(modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primary).padding(vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(stringResource(R.string.common_offline), color = MaterialTheme.colorScheme.onPrimary)
    }
}

/**
 * Plain foundation text field (TV Material has no TextField we can rely on).
 * DPAD-centre on it opens the TV's on-screen keyboard; the border shows D-pad focus.
 *
 * BasicTextField consumes vertical D-pad events for cursor movement, which traps focus
 * forever on a TV (observed live on the Onn stick: DOWN inside the Username field never
 * reached Password). Single-line fields have nothing to scroll vertically, so Up/Down
 * release focus and let normal focus search move to the next control.
 */
@Composable
fun TvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    // TV focus-proxy pattern. A BasicTextField that takes D-pad focus consumes
    // Up/Down for cursor movement and can never be escaped (observed on the Onn
    // stick: focus was trapped until the process died). So the D-pad chain never
    // touches the editor: a focusable Box (the proxy) holds focus; DPAD-center
    // starts editing by focusing the inner editor and showing the IME; when the
    // IME goes away, focus returns to the proxy and normal traversal resumes.
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    val proxyFocus = remember { FocusRequester() }
    val editorFocus = remember { FocusRequester() }
    var proxyFocused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme

    LaunchedEffect(imeVisible) {
        if (!imeVisible && editing) {
            editing = false // canFocus=false below releases the editor's focus
            proxyFocus.requestFocus()
        }
    }

    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp)
                .focusProperties { canFocus = true }
                .focusRequester(proxyFocus)
                .onFocusChanged { proxyFocused = it.isFocused }
                .focusable()
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionCenter && !editing) {
                        editing = true
                        editorFocus.requestFocus()
                        keyboard?.show()
                        true
                    } else {
                        false
                    }
                }
                .background(scheme.surfaceVariant, RoundedCornerShape(8.dp))
                .border(
                    2.dp,
                    if (editing || proxyFocused) scheme.primary else scheme.surfaceVariant,
                    RoundedCornerShape(8.dp),
                )
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(
                    color = scheme.onSurface,
                    fontSize = MaterialTheme.typography.bodyLarge.fontSize,
                ),
                cursorBrush = SolidColor(scheme.primary),
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                visualTransformation = visualTransformation,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusProperties { canFocus = editing } // unfocusable while browsing
                    .focusRequester(editorFocus),
            )
        }
    }
}


/**
 * Requests focus once the target is actually attached. A bare requestFocus() right after a panel appears can run
 * before lazy-list items exist; it then throws and focus stays on the previous owner (the panel looks "dead").
 * Returns whether focus was taken, so callers can fall back instead of leaving the screen focusless.
 */
suspend fun FocusRequester.requestFocusWithRetry(attempts: Int = 6): Boolean {
    repeat(attempts) {
        if (runCatching { requestFocus() }.isSuccess) return true
        kotlinx.coroutines.delay(40)
    }
    return false
}

/**
 * Keeps a tab's focus across navigation: records the focused item's [key] and, when the tab is
 * entered again, puts focus back on the item with the remembered key.
 * Apply before the focus target in the modifier chain.
 */
@Composable
fun Modifier.focusMemory(key: String, memory: TabMemory): Modifier {
    val requester = remember { FocusRequester() }
    LaunchedEffect(key, memory.restoreKey) {
        // Only a successful restore clears the key: Home has a bounded fallback for the rest.
        if (memory.restoreKey == key && requester.requestFocusWithRetry()) memory.restoreKey = null
    }
    return this
        .focusRequester(requester)
        .onFocusChanged { if (it.isFocused) memory.focusKey = key }
}
