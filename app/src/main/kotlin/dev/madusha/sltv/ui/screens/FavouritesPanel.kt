package dev.madusha.sltv.ui.screens

import dev.madusha.sltv.ui.util.clock
import dev.madusha.sltv.ui.theme.AppShape
import dev.madusha.sltv.ui.components.AppButton
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.madusha.sltv.R
import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.NowInfo
import dev.madusha.sltv.core.data.favouriteNine
import dev.madusha.sltv.ui.components.requestFocusWithRetry
import dev.madusha.sltv.ui.theme.LocalAppPalette
import dev.madusha.sltv.ui.theme.Dimens
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

private const val IDLE_CLOSE_MS = 20_000L

/** Nine large tiles over the running picture: made to be used from memory, from across the room. */
@Composable
fun FavouritesPanel(
    channelsFlow: StateFlow<List<Channel>?>,
    airingFlow: StateFlow<Map<Long, NowInfo>>,
    currentId: Long?,
    favoriteIds: Set<Long>,
    onPick: (Channel) -> Unit,
    onAllChannels: () -> Unit,
    onIdle: () -> Unit,
) {
    val lineup = channelsFlow.collectAsStateWithLifecycle().value.orEmpty()
    val airing by airingFlow.collectAsStateWithLifecycle()
    val shown = favouriteNine(lineup, favoriteIds)
    val start = shown.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
    val startFocus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(-1) }
    LaunchedEffect(shown.isNotEmpty()) { if (shown.isNotEmpty()) startFocus.requestFocusWithRetry() }
    // Opened by accident and left alone: go back to the picture.
    LaunchedEffect(focused) {
        delay(IDLE_CLOSE_MS)
        onIdle()
    }

    val palette = LocalAppPalette.current
    Column(
        Modifier.fillMaxSize().background(palette.scrim).padding(horizontal = Dimens.SafeH, vertical = Dimens.SafeV),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.live_favourites), style = MaterialTheme.typography.headlineMedium, color = Color.White)
            Text(clock(System.currentTimeMillis()), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (lineup.none { it.id in favoriteIds }) {
            Text(stringResource(R.string.player_no_favourites), style = MaterialTheme.typography.bodyMedium, color = Color.White)
        }
        for (row in 0 until 3) {
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (column in 0 until 3) {
                    val index = row * 3 + column
                    val channel = shown.getOrNull(index)
                    if (channel == null) {
                        Spacer(Modifier.weight(1f))
                    } else {
                        var modifier = Modifier.weight(1f).fillMaxHeight().onFocusChanged { if (it.isFocused) focused = index }
                        if (index == start) modifier = modifier.focusRequester(startFocus)
                        Tile(channel, airing[channel.id]?.title, channel.id == currentId, { onPick(channel) }, modifier)
                    }
                }
            }
        }
        AppButton(onClick = onAllChannels, modifier = Modifier.onFocusChanged { if (it.isFocused) focused = shown.size }) {
            Text(stringResource(R.string.live_all_channels, lineup.size))
        }
    }
}

@Composable
private fun Tile(channel: Channel, programme: String?, playing: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val palette = LocalAppPalette.current
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(AppShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            focusedContainerColor = MaterialTheme.colorScheme.primary,
            focusedContentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        // The thick coral edge marks the channel that is playing now.
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(if (playing) 3.dp else 1.dp, if (playing) palette.live else MaterialTheme.colorScheme.border), shape = AppShape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Dark plate so light logos stay visible on the accent focus fill.
            if (channel.logoUrl != null) {
                AsyncImage(
                    model = channel.logoUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(80.dp, 48.dp).background(MaterialTheme.colorScheme.surfaceVariant, AppShape).padding(4.dp),
                )
            }
            Column {
                Text(
                    listOfNotNull(channel.number?.toString(), channel.name).joinToString("  "),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                programme?.let { Text(it, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}
