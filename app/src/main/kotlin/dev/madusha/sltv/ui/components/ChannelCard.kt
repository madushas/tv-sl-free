package dev.madusha.sltv.ui.components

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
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
import androidx.tv.material3.Button
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Glow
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
import dev.madusha.sltv.ui.theme.AppColors
import dev.madusha.sltv.ui.theme.Dimens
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
    val reduceEffects = rememberReducedMotion()
    Surface(
        onClick = onClick,
        onLongClick = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            onOptions() // MENU-less remotes (Google TV) reach the options dialog by holding OK
        },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(Dimens.CardRadius)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = scheme.surface,
            focusedContainerColor = scheme.surfaceVariant,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = if (reduceEffects) 1f else 1.06f),
        glow = if (reduceEffects) {
            ClickableSurfaceDefaults.glow()
        } else {
            ClickableSurfaceDefaults.glow(focusedGlow = Glow(scheme.primary.copy(alpha = 0.30f), 14.dp))
        },
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, scheme.primary), shape = RoundedCornerShape(Dimens.CardRadius))),
        modifier = modifier
            .height(156.dp)
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.androidKeyCode == AndroidKeyEvent.KEYCODE_MENU) {
                    onOptions()
                    true
                } else {
                    false
                }
            },
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Box(
                Modifier.fillMaxWidth().height(70.dp).background(
                    Brush.verticalGradient(listOf(Color(0x24FFFFFF), Color(0x0DFFFFFF))),
                    RoundedCornerShape(10.dp),
                ),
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
                        Modifier.align(Alignment.TopEnd).padding(4.dp).background(Color(0x99000000), RoundedCornerShape(10.dp)).padding(horizontal = 5.dp, vertical = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (locked) Icon(Icons.Filled.Lock, stringResource(R.string.cd_locked), Modifier.size(15.dp), tint = Color.White)
                        if (isFavorite) Icon(Icons.Filled.Star, stringResource(R.string.cd_favourite), Modifier.size(16.dp), tint = AppColors.Star)
                        if (unstable) Icon(Icons.Filled.Warning, stringResource(R.string.cd_unstable_stream), Modifier.size(15.dp), tint = AppColors.Live)
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = listOfNotNull(channel.number?.toString(), channel.name).joinToString("  "),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (now != null) stringResource(R.string.badge_now) else stringResource(R.string.badge_live), style = MaterialTheme.typography.labelSmall, color = AppColors.Live)
                    Text(
                        text = now?.title ?: stringResource(R.string.channel_on_air),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                ThinProgress(now?.progress(nowMs) ?: 0f, Modifier.padding(top = 2.dp), color = AppColors.Live)
            }
        }
    }
}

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
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.padding(32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(channel.name, style = MaterialTheme.typography.titleLarge)
                Button(onClick = onPlay, modifier = Modifier.focusRequester(first).fillMaxWidth()) { Text(stringResource(R.string.channel_watch)) }
                Button(onClick = onToggleFavorite, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(if (isFavorite) R.string.channel_remove_favourite else R.string.channel_add_favourite))
                }
                if (isLocked != null) {
                    Button(onClick = onToggleLock, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(if (isLocked) R.string.channel_remove_pin else R.string.channel_lock_pin))
                    }
                }
                if (canMove) {
                    Button(onClick = onMoveUp, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.channel_move_up)) }
                    Button(onClick = onMoveDown, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.channel_move_down)) }
                }
                Button(onClick = onHide, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.channel_hide)) }
                Text(
                    stringResource(R.string.channel_hide_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
