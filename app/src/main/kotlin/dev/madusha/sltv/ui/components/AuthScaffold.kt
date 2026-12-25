package dev.madusha.sltv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.madusha.sltv.ui.theme.AppShape
import dev.madusha.sltv.ui.theme.Dimens

/** Sign-in layout: who you are signing in to on the left, the current step in one card on the right. */
@Composable
fun AuthScaffold(brand: String, tagline: String, intro: String, content: @Composable ColumnScope.() -> Unit) {
    val focusManager = LocalFocusManager.current
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = Dimens.SafeH, vertical = Dimens.SafeV)
            // A focused text editor would otherwise trap Up/Down (observed on the onn stick), so the
            // directional move is done here, before the field sees the event.
            .onPreviewKeyEvent { event ->
                val vertical = event.key == Key.DirectionDown || event.key == Key.DirectionUp
                if (event.type == KeyEventType.KeyDown && vertical) {
                    focusManager.moveFocus(if (event.key == Key.DirectionDown) FocusDirection.Down else FocusDirection.Up)
                    true
                } else {
                    false
                }
            },
        horizontalArrangement = Arrangement.spacedBy(40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(brand, style = MaterialTheme.typography.displaySmall, color = scheme.primary)
            Text(tagline, style = MaterialTheme.typography.titleLarge)
            Text(intro, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        }
        // Scrolls so the longest step (three fields) is never cut off.
        Column(
            Modifier.width(440.dp).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Center,
        ) {
            Column(
                Modifier.fillMaxWidth().background(scheme.surface, AppShape).border(1.dp, scheme.border, AppShape).padding(24.dp),
                content = content,
            )
        }
    }
}
