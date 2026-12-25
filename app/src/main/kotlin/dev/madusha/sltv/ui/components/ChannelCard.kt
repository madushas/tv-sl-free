package dev.madusha.sltv.ui.components

import androidx.compose.ui.text.font.FontWeight
import dev.madusha.sltv.ui.theme.AppShape
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Star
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.KeyEventType
import dev.madusha.sltv.ui.util.androidKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.madusha.sltv.R
import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.NowInfo
import dev.madusha.sltv.ui.theme.LocalAppPalette
import dev.madusha.sltv.ui.util.rememberReducedMotion


private const val LOGO_W = 320
private const val LOGO_H = 180

/**
 * Hold OK = toggle favourite (with haptic + toast from the caller); MENU key = options dialog.
 * The progress bar is the current programme's progress — same data the guide already cached.
 */
@Composable
fun ChannelCard(
    channel: Channel,
    now: NowInfo?,
    nowMs: Long,
    isFavorite: Boolean,
    locked: Boolean,
    /** Too many recent playback failures: shows a warning, so the user knows to try another source. */
    unstable: Boolean = false,
    onClick: () -> Unit,
    onOptions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    val palette = LocalAppPalette.current
    val reduceEffects = rememberReducedMotion()
    Surface(
        onClick = onClick,
        onLongClick = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            onOptions() // MENU-less remotes (Google TV) reach the options dialog by holding OK
        },
        shape = ClickableSurfaceDefaults.shape(AppShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = scheme.surface,
            contentColor = scheme.onSurface,
            focusedContainerColor = scheme.surfaceVariant,
            focusedContentColor = scheme.onSurface,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = if (reduceEffects) 1f else 1.04f),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, scheme.border), shape = AppShape),
            focusedBorder = Border(BorderStroke(3.dp, scheme.primary), shape = AppShape),
        ),
        modifier = modifier
            .height(148.dp)
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.androidKeyCode == AndroidKeyEvent.KEYCODE_MENU) {
                    onOptions()
                    true
                } else {
                    false
                }
            },
    ) {
        Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(
                Modifier.fillMaxWidth().weight(1f).background(scheme.surfaceVariant, AppShape),
                contentAlignment = Alignment.Center,
            ) {
                if (channel.logoUrl != null) {
                    val context = LocalContext.current
                    val request = remember(channel.logoUrl) {
                        ImageRequest.Builder(context).data(channel.logoUrl).size(LOGO_W, LOGO_H).build()
                    }
                    AsyncImage(
                        model = request,
                        contentDescription = channel.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(6.dp),
                    )
                } else {
                    Text(channel.number?.toString() ?: channel.name.take(3), style = MaterialTheme.typography.headlineSmall)
                }
                if (locked || isFavorite || unstable) {
                    Row(
                        Modifier.align(Alignment.TopEnd).background(palette.scrim, AppShape).padding(horizontal = 5.dp, vertical = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (locked) Icon(Icons.Filled.Lock, stringResource(R.string.cd_locked), Modifier.size(15.dp), tint = Color.White)
                        if (isFavorite) Icon(Icons.Filled.Star, stringResource(R.string.cd_favourite), Modifier.size(16.dp), tint = palette.star)
                        if (unstable) Icon(Icons.Filled.Warning, stringResource(R.string.cd_unstable_stream), Modifier.size(15.dp), tint = palette.warn)
                    }
                }
            }
            Text(
                text = listOfNotNull(channel.number?.toString(), channel.name).joinToString("  "),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = now?.title ?: stringResource(R.string.channel_on_air),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            ThinProgress(now?.progress(nowMs) ?: 0f, color = palette.live)
        }
    }
}

private val ENTER_KEY_CODES = setOf(
    AndroidKeyEvent.KEYCODE_DPAD_CENTER,
    AndroidKeyEvent.KEYCODE_ENTER,
    AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
)

@Composable
fun ChannelActionsDialog(
    channel: Channel,
    isFavorite: Boolean,
    /** null = parental PIN not set up, so no lock option. */
    isLocked: Boolean?,
    onPlay: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleLock: () -> Unit,
    onHide: () -> Unit,
    /** Reorder is offered only on the full lineup (not a favourites or category view). */
    canMove: Boolean = false,
    onMoveUp: () -> Unit = {},
    onMoveDown: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    // The menu opens on a D-pad OK repeat while the finger is still holding the button. Swallow the
    // rest of that press (repeats + key up) so the first focused action is not activated by it.
    var swallowHeldOk by remember { mutableStateOf(true) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = AppShape,
            modifier = Modifier.onPreviewKeyEvent { e ->
                if (e.androidKeyCode !in ENTER_KEY_CODES || !swallowHeldOk) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) {
                    // A fresh press after the opening hold (the key-up was lost or the menu came from MENU): let it through.
                    swallowHeldOk = false
                    return@onPreviewKeyEvent false
                }
                if (e.type == KeyEventType.KeyUp) {
                    swallowHeldOk = false
                    return@onPreviewKeyEvent true
                }
                true // remaining repeats of the hold that opened the menu
            },
        ) {
            Column(Modifier.padding(32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(channel.name, style = MaterialTheme.typography.titleLarge)
                AppButton(onClick = onPlay, modifier = Modifier.focusRequester(first).fillMaxWidth()) { Text(stringResource(R.string.channel_watch)) }
                AppButton(onClick = onToggleFavorite, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(if (isFavorite) R.string.channel_remove_favourite else R.string.channel_add_favourite))
                }
                if (isLocked != null) {
                    AppButton(onClick = onToggleLock, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(if (isLocked) R.string.channel_remove_pin else R.string.channel_lock_pin))
                    }
                }
                if (canMove) {
                    AppButton(onClick = onMoveUp, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.channel_move_up)) }
                    AppButton(onClick = onMoveDown, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.channel_move_down)) }
                }
                AppButton(onClick = onHide, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.channel_hide)) }
                Text(
                    stringResource(R.string.channel_hide_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
