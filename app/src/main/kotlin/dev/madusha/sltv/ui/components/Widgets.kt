package dev.madusha.sltv.ui.components

import dev.madusha.sltv.ui.theme.AppShape
import androidx.tv.material3.Border
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.madusha.sltv.ui.theme.LocalAppPalette
import kotlinx.coroutines.delay


@Composable
fun ScreenHeader(title: String, modifier: Modifier = Modifier, subtitle: String? = null, trailing: @Composable (() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().padding(bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column {
            Text(title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        trailing?.invoke()
    }
}

/** Filter chip: focusable, selected state uses the accent. */
@Composable
fun FilterChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        // Selected is announced; selectable() would add a second focusable click target around the Surface's own.
        modifier = modifier.semantics { this.selected = selected },
        shape = ClickableSurfaceDefaults.shape(AppShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) scheme.surfaceVariant else scheme.surface,
            contentColor = if (selected) scheme.primary else scheme.onSurfaceVariant,
            focusedContainerColor = scheme.primary,
            focusedContentColor = scheme.onPrimary,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, if (selected) scheme.primary else scheme.border), shape = AppShape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Text(text, Modifier.padding(horizontal = 18.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge)
    }
}

/** Non-interactive status pill (LIVE, CATCH-UP, 12+ …). */
@Composable
fun Badge(text: String, color: Color? = null, modifier: Modifier = Modifier) {
    val palette = LocalAppPalette.current
    Text(
        text,
        modifier = modifier
            .background(color ?: palette.live, AppShape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelSmall,
        color = palette.ink,
    )
}

/** Thin progress bar (programme progress on cards and in the banner). */
@Composable
fun ThinProgress(fraction: Float, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary, height: Dp = 3.dp) {
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(fraction.coerceIn(0f, 1f), 0f..1f) }
            .background(color.copy(alpha = 0.25f)),
    ) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(height).background(color))
    }
}

@Composable
fun ToastBubble(text: String, modifier: Modifier = Modifier) {
    val palette = LocalAppPalette.current
    Text(
        text,
        modifier = modifier
            .semantics { liveRegion = LiveRegionMode.Polite } // TalkBack reads confirmations
            .background(palette.scrim, AppShape)
            .border(1.dp, MaterialTheme.colorScheme.border, AppShape)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = Color.White,
    )
}

/** One duration policy for every transient message on every screen. */
const val TOAST_MS = 3_000L

/**
 * The one transient-message host: shows [message] as a [ToastBubble] and clears it through [onTimeout]
 * after [TOAST_MS]. [persistent] messages (errors, action results) stay until the next action replaces them.
 */
@Composable
fun ToastHost(message: String?, onTimeout: () -> Unit, modifier: Modifier = Modifier, persistent: Boolean = false) {
    if (message == null) return
    LaunchedEffect(message, persistent) {
        if (!persistent) {
            delay(TOAST_MS)
            onTimeout()
        }
    }
    ToastBubble(message, modifier)
}

/** Uniform settings/list row: title, optional value on the right, optional supporting line. */
@Composable
fun SettingsRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    value: String? = null,
    supporting: String? = null,
    selected: Boolean = false,
) {
    AppListItem(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        headlineContent = { Text(title) },
        supportingContent = supporting?.let { { Text(it) } },
        trailingContent = value?.let { { Text(it) } },
    )
}
