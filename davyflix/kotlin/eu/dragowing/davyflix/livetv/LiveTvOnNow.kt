package eu.dragowing.davyflix.livetv

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

/** The phone's "Nu op tv" row holds at most this many channels. */
private const val ON_NOW_ROW_MAX = 30

/** Phone: a row with what is on now on DavyFlix Live and IPTV channels. */
@Composable
internal fun OnNowRow(
    channels: List<IptvChannel>,
    nowMs: Long,
    sidePadding: Dp,
    onPlay: (IptvChannel) -> Unit,
) {
    val shown = remember(channels, nowMs) { onNowChannels(channels, nowMs).take(ON_NOW_ROW_MAX) }
    if (shown.isEmpty()) return
    Column(Modifier.padding(bottom = 8.dp)) {
        Text(
            PlayerGroup.OnNow.label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(horizontal = sidePadding, vertical = 6.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = sidePadding),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(shown, key = { it.id }) { channel ->
                OnNowCard(channel, nowMs, Modifier.width(168.dp), onClick = { onPlay(channel) })
            }
        }
    }
}

/** TV: the same as a grid, in the place of the guide. */
@Composable
internal fun OnNowGrid(
    channels: List<IptvChannel>,
    nowMs: Long,
    playingId: String?,
    onPlay: (IptvChannel) -> Unit,
    onToggleFavorite: (IptvChannel) -> Unit,
    onFocus: (IptvChannel) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        contentPadding = PaddingValues(start = 16.dp, end = 32.dp, top = 4.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(channels, key = { it.id }) { channel ->
            OnNowCard(
                channel = channel,
                nowMs = nowMs,
                modifier = Modifier.fillMaxWidth(),
                playing = channel.id == playingId,
                onClick = { onPlay(channel) },
                onLongClick = { onToggleFavorite(channel) },
                onFocused = { onFocus(channel) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun OnNowCard(
    channel: IptvChannel,
    nowMs: Long,
    modifier: Modifier,
    playing: Boolean = false,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onFocused: (() -> Unit)? = null,
) {
    val programme = channel.nowAndNext(nowMs).first ?: return
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    if (onFocused != null) {
        LaunchedEffect(focused) { if (focused) onFocused() }
    }
    val minutesLeft = ((programme.endMs - nowMs + 59_999) / 60_000).coerceAtLeast(0)
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier
            .clip(shape)
            .background(if (focused) LiveTvSurfaceHigh else LiveTvSurface)
            .then(
                when {
                    focused -> Modifier.border(2.dp, LiveTvAccent, shape)
                    playing -> Modifier.border(1.dp, LiveTvAccent, shape)
                    else -> Modifier
                },
            )
            .combinedClickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(channel.logoColor()),
        ) {
            if (programme.imageUrl != null) {
                AsyncImage(
                    model = programme.imageUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.align(Alignment.Center)) { ChannelLogo(channel, size = 48.dp) }
            }
            Text(
                channel.name,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xB3000000))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        LinearProgressIndicator(
            progress = { programme.progress(nowMs) },
            color = LiveTvAccent,
            trackColor = Color(0x33FFFFFF),
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp),
        )
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Text(
                programme.title.ifBlank { channel.name },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(programme.subtitle, "nog $minutesLeft min").joinToString("  ·  "),
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xB3FFFFFF),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** What stands behind a channel's logo: a DavyFlix Live channel's own colour, else grey. */
internal fun IptvChannel.logoColor(): Color {
    val rgb = color?.removePrefix("#")?.takeIf { it.length == 6 }?.toLongOrNull(16) ?: return Color(0xFF2A2D36)
    return Color(0xFF000000L or rgb)
}

/** Shown while the profile's IPTV provider does not answer; the DavyFlix Live channels go on. */
@Composable
internal fun ProviderNotice(modifier: Modifier) {
    if (!IptvApi.providerUnavailable) return
    Text(
        "Je IPTV-provider antwoordt nu niet. Je ziet alleen de DavyFlix Live-zenders.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
        modifier = modifier,
    )
}
