package eu.dragowing.davyflix.livetv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private const val GROUP_COLUMN_DP = 260

/**
 * Live TV on Android TV in the layout of IPTV set-top boxes:
 *
 * - left, the groups (Nu op tv, Favorieten, Recent bekeken, Alle zenders, the
 *   provider's groups), the guide follows the focused group;
 * - top, the focused programme's info next to the live preview;
 * - below, the guide.
 *
 * OK on a channel plays it in the preview ([LiveTvPreview]); OK on the
 * channel that already plays there opens the full-screen player. Long OK
 * toggles the favourite. Leaving the screen keeps the preview playing as the
 * mini player in the rest of the app.
 */
@Composable
internal fun LiveTvTvLayout(
    channels: List<IptvChannel>,
    categories: IptvCategories?,
    recents: List<String>,
    nowMs: Long,
    onToggleFavorite: (IptvChannel) -> Unit,
    onClearRecents: () -> Unit,
    onSettings: () -> Unit,
) {
    val context = LocalContext.current
    val groups = remember(categories) {
        listOf(PlayerGroup.OnNow, PlayerGroup.Favorites, PlayerGroup.Recent, PlayerGroup.All) +
            categories?.items.orEmpty().map { PlayerGroup.Category(it.id, it.name) }
    }
    var groupKey by remember { mutableStateOf(LiveTvSession.lastGroupKey ?: PlayerGroup.All.key) }
    val group = groups.firstOrNull { it.key == groupKey } ?: PlayerGroup.All
    var query by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }

    // What is on now changes by itself, so that group follows the clock.
    val onNowKey = if (group == PlayerGroup.OnNow) nowMs else 0L
    val shown = remember(group, channels, recents, query, onNowKey) {
        val q = query.trim()
        if (q.isEmpty()) {
            channelsOf(group, channels, recents)
        } else {
            channels.filter { channel ->
                channel.name.contains(q, ignoreCase = true) ||
                    channel.number.toString() == q ||
                    channel.now?.title?.contains(q, ignoreCase = true) == true
            }
        }
    }
    val countOf = remember(channels, recents) {
        val byCategory = channels.groupingBy { it.categoryId }.eachCount()
        val known = channels.mapTo(HashSet()) { it.id }
        val counts: (PlayerGroup) -> Int = { g ->
            when (g) {
                PlayerGroup.Favorites -> channels.count { it.isFavorite }
                PlayerGroup.Recent -> recents.count { it in known }
                PlayerGroup.All -> channels.size
                PlayerGroup.OnNow -> onNowChannels(channels, System.currentTimeMillis()).size
                is PlayerGroup.Category -> byCategory[g.id] ?: 0
            }
        }
        counts
    }

    var focusedChannel by remember { mutableStateOf(LiveTvPreview.channel ?: shown.firstOrNull()) }
    var focusedProgramme by remember { mutableStateOf<IptvProgramme?>(null) }
    // The guide opens on the channel in the preview, once.
    val initialFocus = remember { LiveTvPreview.channel?.id }

    // Like a set-top box: Live TV starts on the channel watched last.
    LaunchedEffect(Unit) {
        if (!LiveTvPreview.isActive) {
            val last = recents.firstNotNullOfOrNull { id -> channels.firstOrNull { it.id == id } }
            if (last != null) LiveTvPreview.play(context, last, shown)
        }
    }

    fun choose(channel: IptvChannel) {
        if (LiveTvPreview.channel?.id == channel.id && LiveTvPreview.errorText == null) {
            // Already playing: the preview grows to full screen, no reload.
            LiveTv.playFromPreview(context, channel, shown)
        } else {
            LiveTvPreview.play(context, channel, shown)
        }
    }

    fun selectGroup(g: PlayerGroup) {
        if (g.key == groupKey && query.isEmpty()) return
        groupKey = g.key
        LiveTvSession.lastGroupKey = g.key
        query = ""
    }

    Row(Modifier.fillMaxSize().background(LiveTvBackground)) {
        // Groups.
        Column(
            Modifier
                .width(GROUP_COLUMN_DP.dp)
                .fillMaxHeight()
                .background(Brush.horizontalGradient(listOf(Color(0xFF111319), LiveTvBackground)))
                .padding(start = 32.dp, end = 12.dp, top = 8.dp),
        ) {
            Text(
                LiveTv.MENU_LABEL,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier.padding(start = 12.dp, bottom = 12.dp),
            )
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.weight(1f),
            ) {
                item {
                    GroupRow(
                        label = "Zoeken",
                        icon = Icons.Filled.Search,
                        selected = searchOpen,
                        onClick = { searchOpen = true },
                    )
                }
                items(groups, key = { it.key }) { g ->
                    GroupRow(
                        label = g.label,
                        icon = when (g) {
                            PlayerGroup.Favorites -> Icons.Filled.Favorite
                            PlayerGroup.Recent -> Icons.Filled.History
                            PlayerGroup.All -> Icons.Filled.Apps
                            PlayerGroup.OnNow -> Icons.Filled.LiveTv
                            is PlayerGroup.Category -> null
                        },
                        count = countOf(g),
                        selected = g.key == group.key && query.isEmpty(),
                        onClick = {
                            searchOpen = false
                            selectGroup(g)
                        },
                        // The guide follows the focused group, except while a search shows.
                        onFocused = { if (query.isBlank()) selectGroup(g) },
                    )
                    if (g == PlayerGroup.Recent && g.key == group.key && countOf(g) > 0) {
                        GroupRow(
                            label = "Recent bekeken wissen",
                            icon = Icons.Filled.Clear,
                            selected = false,
                            onClick = onClearRecents,
                            indent = true,
                        )
                    }
                }
                item {
                    GroupRow(
                        label = LiveTv.SETTINGS_LABEL,
                        icon = Icons.Filled.Settings,
                        selected = false,
                        onClick = onSettings,
                    )
                }
            }
        }

        // Info, preview and guide.
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
            val previewWidth = maxWidth * 0.42f
            val previewHeight = previewWidth * (9f / 16f)
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(previewHeight + 32.dp)
                        .padding(top = 16.dp, bottom = 16.dp, end = 32.dp),
                ) {
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(start = 16.dp, end = 24.dp),
                    ) {
                        InfoPanel(
                            channel = focusedChannel,
                            programme = focusedProgramme,
                            nowMs = nowMs,
                            isTv = true,
                            isPlaying = focusedChannel != null && focusedChannel?.id == LiveTvPreview.channel?.id,
                        )
                    }
                    PreviewBox(Modifier.size(previewWidth, previewHeight))
                }
                if (searchOpen) {
                    LaunchedEffect(Unit) {
                        delay(50)
                        runCatching { searchFocus.requestFocus() }
                    }
                    SearchField(
                        query = query,
                        onQueryChange = { query = it },
                        modifier = Modifier
                            .padding(start = 16.dp, end = 32.dp, bottom = 8.dp)
                            .focusRequester(searchFocus),
                    )
                }
                Text(
                    text = buildString {
                        append(if (query.isBlank()) group.label else "Zoeken: ${query.trim()}")
                        append("  ·  ${shown.size} zenders")
                        append("  ·  OK: kijken  ·  nog eens OK: volledig scherm  ·  OK ingedrukt houden: favoriet")
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 16.dp, end = 32.dp, bottom = 6.dp),
                )
                ProviderNotice(Modifier.padding(start = 16.dp, end = 32.dp, bottom = 6.dp))
                if (shown.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = when {
                                query.isNotBlank() -> "Geen zenders gevonden."
                                group == PlayerGroup.Favorites -> "Nog geen favorieten. Houd OK ingedrukt op een zender om hem toe te voegen."
                                group == PlayerGroup.Recent -> "Nog niets bekeken."
                                group == PlayerGroup.OnNow -> "Er is nu geen gids voor je zenders."
                                else -> "Geen zenders in deze groep."
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(32.dp),
                        )
                    }
                } else if (group == PlayerGroup.OnNow && query.isBlank()) {
                    OnNowGrid(
                        channels = shown,
                        nowMs = nowMs,
                        playingId = LiveTvPreview.channel?.id,
                        onPlay = ::choose,
                        onToggleFavorite = onToggleFavorite,
                        onFocus = { channel ->
                            focusedChannel = channel
                            focusedProgramme = null
                        },
                    )
                } else {
                    GuideGrid(
                        channels = shown,
                        isTv = true,
                        nowMs = nowMs,
                        sidePadding = 8.dp,
                        onPlay = ::choose,
                        onToggleFavorite = onToggleFavorite,
                        playingId = LiveTvPreview.channel?.id,
                        focusChannelId = initialFocus,
                        onFocusItem = { channel, programme ->
                            focusedChannel = channel
                            focusedProgramme = programme
                        },
                        showFavoriteButton = false,
                        scrollResetKey = group.key + "|" + query.trim(),
                    )
                }
            }
        }
    }
}

@Composable
private fun PreviewBox(modifier: Modifier) {
    val channel = LiveTvPreview.channel
    Box(
        modifier
            .onGloballyPositioned { coords ->
                val b = coords.boundsInWindow()
                LiveTvPreview.previewBounds = android.graphics.Rect(
                    b.left.toInt(),
                    b.top.toInt(),
                    b.right.toInt(),
                    b.bottom.toInt(),
                )
            }
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black)
            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(12.dp)),
    ) {
        if (channel == null) {
            Text(
                "Kies een zender om hier te kijken",
                color = Color(0x99FFFFFF),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(16.dp),
            )
        } else {
            LiveTvPreviewVideo(Modifier.fillMaxSize())
            if (LiveTvPreview.buffering && LiveTvPreview.errorText == null) {
                CircularProgressIndicator(
                    color = LiveTvAccent,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(36.dp),
                )
            }
            LiveTvPreview.errorText?.let {
                Text(
                    it,
                    color = Color.White,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(16.dp),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                LiveBadge()
                Spacer(Modifier.width(8.dp))
                Text(
                    buildString {
                        if (channel.number > 0) append(channel.number).append("  ")
                        append(channel.name)
                    },
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun GroupRow(
    label: String,
    icon: ImageVector?,
    selected: Boolean,
    onClick: () -> Unit,
    count: Int? = null,
    onFocused: (() -> Unit)? = null,
    indent: Boolean = false,
) {
    Box(Modifier.padding(start = if (indent) 20.dp else 0.dp)) {
        PanelRow(selected = selected, onClick = onClick, onFocused = onFocused) {
            if (icon != null) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = if (icon == Icons.Filled.Favorite) LiveTvLive else androidx.compose.material3.LocalContentColor.current,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(10.dp))
            }
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (count != null) {
                Text(
                    count.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0x80FFFFFF),
                )
            }
        }
    }
}
