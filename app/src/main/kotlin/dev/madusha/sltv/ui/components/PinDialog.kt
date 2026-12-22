package dev.madusha.sltv.ui.components

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import dev.madusha.sltv.ui.util.androidKeyCode
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.madusha.sltv.R


/**
 * 4-digit PIN entry for D-pad remotes: an on-screen keypad AND hardware digit/backspace keys.
 * Auto-submits at 4 digits; [error] is shown under the dots and clears the entry.
 */
@Composable
fun PinPad(
    title: String,
    onSubmit: (String) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    error: String? = null,
    busy: Boolean = false,
    onCancel: (() -> Unit)? = null,
) {
    var pin by remember { mutableStateOf("") }
    val first = remember { FocusRequester() }
    val dotsDescription = stringResource(R.string.pin_dots_description, pin.length)
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    LaunchedEffect(error) { if (error != null) pin = "" } // wrong PIN → start over

    fun push(d: Int) {
        if (busy || pin.length >= 4) return
        pin += d
        if (pin.length == 4) onSubmit(pin)
    }

    Column(
        modifier.onKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
            val code = e.androidKeyCode
            when (code) {
                in AndroidKeyEvent.KEYCODE_0..AndroidKeyEvent.KEYCODE_9 -> { push(code - AndroidKeyEvent.KEYCODE_0); true }
                in AndroidKeyEvent.KEYCODE_NUMPAD_0..AndroidKeyEvent.KEYCODE_NUMPAD_9 -> { push(code - AndroidKeyEvent.KEYCODE_NUMPAD_0); true }
                AndroidKeyEvent.KEYCODE_DEL -> { pin = pin.dropLast(1); true }
                else -> false
            }
        },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .padding(vertical = 6.dp)
                .semantics { contentDescription = dotsDescription },
        ) {
            repeat(4) { i ->
                Box(
                    Modifier.size(16.dp).background(
                        if (i < pin.length) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.2f),
                        CircleShape,
                    ),
                )
            }
        }
        Text(
            error ?: if (busy) stringResource(R.string.pin_checking) else " ",
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall,
            color = if (error != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val rows = listOf(listOf(1, 2, 3), listOf(4, 5, 6), listOf(7, 8, 9))
        rows.forEachIndexed { r, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEachIndexed { c, d ->
                    KeyButton(d.toString(), Modifier.then(if (r == 1 && c == 1) Modifier.focusRequester(first) else Modifier)) { push(d) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KeyButton("⌫", Modifier) { pin = pin.dropLast(1) }
            KeyButton("0", Modifier) { push(0) }
            if (onCancel != null) KeyButton("✕", Modifier) { onCancel() }
        }
    }
}

@Composable
private fun KeyButton(label: String, modifier: Modifier, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = modifier.width(84.dp)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** Full-screen scrim + PinPad, used inside the player and the Parental settings screen. */
@Composable
fun PinOverlay(
    title: String,
    onSubmit: (String) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    error: String? = null,
    busy: Boolean = false,
    onCancel: (() -> Unit)? = null,
) {
    Box(modifier.fillMaxSize().background(Color(0xF2070B14)), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(20.dp))
                .padding(horizontal = 40.dp, vertical = 28.dp),
        ) {
            PinPad(title, onSubmit, subtitle = subtitle, error = error, busy = busy, onCancel = onCancel)
        }
    }
}
