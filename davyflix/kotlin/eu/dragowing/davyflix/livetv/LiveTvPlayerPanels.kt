package eu.dragowing.davyflix.livetv

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

// The full-screen player's panels in the layout of IPTV set-top boxes: the
// channel list that slides in on the left (D-pad left or Back) and the TV
// guide (OK) with the playing channel as a live preview in the top-right
// corner. The stream keeps playing under both.

/** A channel group in the player's channel list. */
internal sealed class PlayerGroup(val key: String, val label: String) {
    data object Favorites : PlayerGroup("favorites", "Favorieten")
    data object Recent : PlayerGroup("recent", "Recent bekeken")
    data object All : PlayerGroup("all", "Alle zenders")

    /** What is on now on every channel, as cards instead of the guide (TV screen only). */
    data object OnNow : PlayerGroup("on-now", "Nu op tv")
    class Category(val id: String, name: String) : PlayerGroup("category:$id", name)
}

/** The channels of [group], in list order (recent: newest first). */
internal fun channelsOf(
    group: PlayerGroup,
    all: List<IptvChannel>,
    recents: List<String>,
): List<IptvChannel> = when (group) {
    PlayerGroup.Favorites -> all.filter { it.isFavorite }
    PlayerGroup.Recent -> {
        val byId = all.associateBy { it.id }
        recents.mapNotNull { byId[it] }
    }
    PlayerGroup.All -> all
    PlayerGroup.OnNow -> onNowChannels(all, System.currentTimeMillis())
    is PlayerGroup.Category -> all.filter { it.categoryId == group.id }
}

/** Channels with a programme on now: DavyFlix Live first, then the favourites, then the rest. */
internal fun onNowChannels(all: List<IptvChannel>, nowMs: Long): List<IptvChannel> =
    all.filter { it.nowAndNext(nowMs).first != null }
        .sortedBy { if (it.isLibrary) 0 else if (it.isFavorite) 1 else 2 }

private val PanelScrim = Brush.horizontalGradient(
    listOf(Color(0xF20B0C10), Color(0xE60B0C10), Color(0xB30B0C10), Color.Transparent),
)

/**
 * Semi-transparent channel list on the left: groups (Favorieten, Recent
 * bekeken, Alle zenders, the provider's groups) next to the channels of the
 * focused group, each with number, logo, name and what is on now. Choosing a
 * channel zaps to it and makes its group the zap list; long OK toggles the
 * favourite.
 */
@Composable
internal fun ChannelListPanel(
    isTv: Boolean,
    groups: List<PlayerGroup>,
    group: PlayerGroup,
    channels: List<IptvChannel>,
    playingId: String?,
    nowMs: Long,
    onGroup: (PlayerGroup) -> Unit,
    onPick: (IptvChannel) -> Unit,
    onToggleFavorite: (IptvChannel) -> Unit,
    onCaptions: () -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    val groupWidth = if (isTv) 220.dp else 160.dp
    val channelWidth = if (isTv) 400.dp else 280.dp
    val channelFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val playingIndex = channels.indexOfFirst { it.id == playingId }
    var focusedFirst by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (playingIndex > 0) listState.scrollToItem((playingIndex - 3).coerceAtLeast(0))
        delay(80)
        runCatching { channelFocus.requestFocus() }
        focusedFirst = true
    }

    Row(
        Modifier
            .fillMaxHeight()
            .width((groupWidth + channelWidth) * 1.25f)
            .background(PanelScrim),
    ) {
        LazyColumn(
            contentPadding = PaddingValues(vertical = if (isTv) 32.dp else 16.dp, horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .width(groupWidth)
                .fillMaxHeight(),
        ) {
            item {
                Text(
                    "Groepen",
                    color = Color(0x99FFFFFF),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 12.dp, bottom = 8.dp),
                )
            }
            itemsIndexed(groups, key = { _, g -> g.key }) { _, g ->
                val icon = when (g) {
                    PlayerGroup.Favorites -> Icons.Filled.Favorite
                    PlayerGroup.Recent -> Icons.Filled.History
                    PlayerGroup.All -> Icons.AutoMirrored.Filled.List
                    else -> null
                }
                PanelRow(
                    selected = g.key == group.key,
                    // Like a set-top box: the channels follow the focused group.
                    onFocused = { if (focusedFirst) onGroup(g) },
                    onClick = { onGroup(g) },
                ) {
                    if (icon != null) {
                        Icon(
                            icon,
                            contentDescription = null,
                            tint = if (g == PlayerGroup.Favorites) LiveTvLive else Color(0xCCFFFFFF),
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(
                        g.label,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            item {
                Spacer(Modifier.height(12.dp))
                PanelRow(selected = false, onClick = onCaptions) {
                    Icon(Icons.Outlined.ClosedCaption, contentDescription = null, tint = Color(0xCCFFFFFF), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("Ondertiteling", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        Column(
            Modifier
                .width(channelWidth)
                .fillMaxHeight()
                .padding(top = if (isTv) 32.dp else 16.dp),
        ) {
            Text(
                "${group.label} · ${channels.size}",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 12.dp, bottom = 8.dp),
            )
            if (channels.isEmpty()) {
                Text(
                    when (group) {
                        PlayerGroup.Favorites -> "Nog geen favorieten. Houd OK ingedrukt op een zender om hem toe te voegen."
                        PlayerGroup.Recent -> "Zenders die je kijkt, verschijnen hier."
                        else -> "Geen zenders in deze groep."
                    },
                    color = Color(0xB3FFFFFF),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(12.dp),
                )
            }
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = 24.dp, start = 4.dp, end = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(channels, key = { _, ch -> ch.id }) { index, channel ->
                    val focusHere = index == playingIndex.coerceAtLeast(0)
                    ChannelRow(
                        channel = channel,
                        playing = channel.id == playingId,
                        nowMs = nowMs,
                        isTv = isTv,
                        modifier = if (focusHere) Modifier.focusRequester(channelFocus) else Modifier,
                        onClick = { onPick(channel) },
                        onLongClick = { onToggleFavorite(channel) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PanelRow(
    selected: Boolean,
    onClick: () -> Unit,
    onFocused: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    LaunchedEffect(focused) { if (focused) onFocused?.invoke() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(
                when {
                    focused -> Color(0x40FFFFFF)
                    selected -> Color(0x1FFFFFFF)
                    else -> Color.Transparent
                },
            )
            .combinedClickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides if (focused || selected) Color.White else Color(0xCCFFFFFF),
        ) { content() }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelRow(
    channel: IptvChannel,
    playing: Boolean,
    nowMs: Long,
    isTv: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val (now, _) = channel.nowAndNext(nowMs)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (focused) Color(0x40FFFFFF) else if (playing) LiveTvAccent.copy(alpha = 0.16f) else Color.Transparent)
            .then(if (focused) Modifier.border(2.dp, LiveTvAccent, RoundedCornerShape(8.dp)) else Modifier)
            .combinedClickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(horizontal = 8.dp, vertical = if (isTv) 8.dp else 6.dp),
    ) {
        Text(
            text = if (channel.number > 0) channel.number.toString() else "",
            color = if (playing) LiveTvAccent else Color(0x99FFFFFF),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(40.dp),
        )
        ChannelLogo(channel, size = if (isTv) 44.dp else 36.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    channel.name,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (channel.isFavorite) {
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Filled.Favorite, contentDescription = "Favoriet", tint = LiveTvLive, modifier = Modifier.size(14.dp))
                }
            }
            if (now != null) {
                Text(
                    now.title,
                    color = Color(0xB3FFFFFF),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                LinearProgressIndicator(
                    progress = { now.progress(nowMs) },
                    color = LiveTvAccent,
                    trackColor = Color(0x33FFFFFF),
                    modifier = Modifier
                        .padding(top = 3.dp)
                        .fillMaxWidth()
                        .height(2.dp),
                )
            }
        }
    }
}

/** Width and height of the live preview while the guide is open. */
internal fun guidePreviewSize(screenWidth: Dp): Pair<Dp, Dp> {
    val width = screenWidth * 0.34f
    return width to width * (9f / 16f)
}

/** Margin around the preview in the guide. */
internal val GuidePreviewMargin = 20.dp

/**
 * The TV guide over the playing stream: an info panel for the focused
 * programme on the top left, the live preview top right (the player itself,
 * shrunk into the gap this overlay leaves), and the guide below. Choosing a
 * channel or a programme on now tunes to it and closes the guide.
 */
@Composable
internal fun GuideOverlay(
    isTv: Boolean,
    screenWidth: Dp,
    channels: List<IptvChannel>,
    playing: IptvChannel?,
    nowMs: Long,
    onPlay: (IptvChannel) -> Unit,
    onToggleFavorite: (IptvChannel) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    val (previewWidth, previewHeight) = guidePreviewSize(screenWidth)
    var focusedChannel by remember { mutableStateOf(playing) }
    var focusedProgramme by remember { mutableStateOf<IptvProgramme?>(null) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.height(previewHeight + GuidePreviewMargin * 2)) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(LiveTvBackground)
                    .padding(horizontal = if (isTv) 48.dp else 20.dp, vertical = GuidePreviewMargin),
            ) {
                InfoPanel(focusedChannel, focusedProgramme, nowMs, isTv, isPlaying = focusedChannel?.id == playing?.id)
            }
            // The preview shows through here.
            Spacer(Modifier.width(previewWidth + GuidePreviewMargin * 2))
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(LiveTvBackground),
        ) {
            GuideGrid(
                channels = channels,
                isTv = isTv,
                nowMs = nowMs,
                sidePadding = if (isTv) 32.dp else 8.dp,
                onPlay = onPlay,
                onToggleFavorite = onToggleFavorite,
                playingId = playing?.id,
                focusChannelId = playing?.id ?: channels.firstOrNull()?.id,
                onFocusItem = { channel, programme ->
                    focusedChannel = channel
                    focusedProgramme = programme
                },
            )
        }
    }
}

@Composable
internal fun InfoPanel(
    channel: IptvChannel?,
    programme: IptvProgramme?,
    nowMs: Long,
    isTv: Boolean,
    isPlaying: Boolean,
) {
    if (channel == null) return
    val (now, next) = channel.nowAndNext(nowMs)
    val shown = programme ?: now
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ChannelLogo(channel, size = if (isTv) 56.dp else 40.dp)
            Spacer(Modifier.width(14.dp))
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (channel.number > 0) {
                        Text(
                            channel.number.toString(),
                            color = Color(0x99FFFFFF),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        channel.name,
                        color = Color(0x99FFFFFF),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isPlaying) {
                        Spacer(Modifier.width(8.dp))
                        LiveBadge()
                    }
                }
                Text(
                    shown?.title?.ifBlank { null } ?: channel.name,
                    color = Color.White,
                    style = if (isTv) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (shown != null) {
            val onAir = shown.isOnAir(nowMs)
            val minutesLeft = ((shown.endMs - nowMs + 59_999) / 60_000).coerceAtLeast(0)
            Text(
                buildString {
                    append(LiveTv.timeRange(shown))
                    when {
                        onAir -> append("  ·  nog $minutesLeft min")
                        shown.startMs > nowMs -> append("  ·  straks")
                    }
                    shown.subtitle?.let { append("  ·  ").append(it) }
                    shown.category?.let { append("  ·  ").append(it) }
                },
                color = Color(0xB3FFFFFF),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (onAir) {
                LinearProgressIndicator(
                    progress = { shown.progress(nowMs) },
                    color = LiveTvAccent,
                    trackColor = Color(0x33FFFFFF),
                    modifier = Modifier
                        .fillMaxWidth(0.6f)
                        .height(3.dp),
                )
            }
            shown.description?.let {
                Text(
                    it,
                    color = Color(0xCCFFFFFF),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = if (isTv) 3 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (programme == null && next != null) {
                Text(
                    "Straks ${LiveTv.time(next.startMs)}: ${next.title}",
                    color = Color(0x80FFFFFF),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            Text("Geen programma-info", color = Color(0x99FFFFFF), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
internal fun LiveBadge(behindSeconds: Long = 0L, live: Boolean = true) {
    Text(
        // Paused or rewound: how far behind live.
        text = if (live) "LIVE" else LiveTv.behind(behindSeconds),
        color = Color.White,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(if (live) LiveTvLive else Color(0xFF3A3D48))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}
