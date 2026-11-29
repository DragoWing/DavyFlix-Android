package eu.dragowing.davyflix.livetv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private enum class LiveTvTab { Channels, Guide }

/** The guide loads at most this many of the filtered channels at once. */
private const val GUIDE_CHANNELS = 150
private const val GUIDE_HOURS = 6
private const val REFRESH_MILLIS = 60_000L

/**
 * DavyFlix Live TV: channel list with categories, regions and search, and a
 * programme guide. Used as the phone's "Live TV" tab and inside
 * [LiveTvActivity] on Android TV. Selecting a channel opens
 * [LiveTvPlayerActivity], which zaps through the list as filtered here.
 */
@Composable
fun LiveTvScreen(
    modifier: Modifier = Modifier,
    isTv: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    onBack: (() -> Unit)? = null,
) {
    LiveTvTheme {
        LiveTvContent(modifier, isTv, contentPadding, onBack)
    }
}

@Composable
private fun LiveTvContent(
    modifier: Modifier,
    isTv: Boolean,
    contentPadding: PaddingValues,
    onBack: (() -> Unit)?,
) {
    val context = LocalContext.current
    var reloadKey by remember { mutableIntStateOf(0) }
    var channels by remember { mutableStateOf(LiveTvSession.cachedChannels) }
    var categories by remember { mutableStateOf(LiveTvSession.cachedCategories) }
    var loading by remember { mutableStateOf(channels.isEmpty()) }
    var error by remember { mutableStateOf<IptvException?>(null) }
    var region by rememberSaveable { mutableStateOf<String?>(null) }
    var categoryId by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var tab by rememberSaveable { mutableStateOf(LiveTvTab.Channels) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(reloadKey) {
        if (channels.isEmpty()) loading = true
        try {
            val loadedCategories = IptvApi.categories()
            val loadedChannels = IptvApi.channels()
            categories = loadedCategories
            channels = loadedChannels
            LiveTvSession.cachedCategories = loadedCategories
            LiveTvSession.cachedChannels = loadedChannels
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: IptvException) {
            error = e
            if (e.notConfigured) {
                channels = emptyList()
                categories = null
                LiveTvSession.clear()
            }
        } catch (e: Exception) {
            error = IptvException(0, e.message ?: "Onbekende fout")
        }
        loading = false
        nowMs = System.currentTimeMillis()
        // Keep "Nu" and the progress bars current while the screen is open.
        while (true) {
            delay(REFRESH_MILLIS)
            nowMs = System.currentTimeMillis()
            if ((nowMs / REFRESH_MILLIS) % 3L == 0L && error == null) {
                try {
                    val fresh = IptvApi.channels()
                    channels = fresh
                    LiveTvSession.cachedChannels = fresh
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Keep the list on screen; the next round tries again.
                }
            }
        }
    }

    // Back from the settings or the player: load again, so a newly saved
    // source shows up and now/next is fresh.
    var paused by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        if (paused) {
            paused = false
            reloadKey++
        }
        onPauseOrDispose { paused = true }
    }

    val categoryById = remember(categories) { categories?.items?.associateBy { it.id }.orEmpty() }
    val filtered = remember(channels, categoryById, region, categoryId, query) {
        val q = query.trim()
        channels.filter { channel ->
            (categoryId == null || channel.categoryId == categoryId) &&
                (region == null || categoryById[channel.categoryId]?.region == region) &&
                (
                    q.isEmpty() ||
                        channel.name.contains(q, ignoreCase = true) ||
                        channel.number.toString() == q ||
                        channel.now?.title?.contains(q, ignoreCase = true) == true
                    )
        }
    }
    val visibleCategories = remember(categories, region) {
        categories?.items.orEmpty().filter { region == null || it.region == region }
    }
    val sidePadding = if (isTv) 48.dp else 16.dp

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(contentPadding),
    ) {
        Header(
            isTv = isTv,
            sidePadding = sidePadding,
            onBack = onBack,
            onSettings = { LiveTv.openSettings(context) },
        )

        when {
            loading && channels.isEmpty() -> CenterBox {
                CircularProgressIndicator(color = LiveTvAccent)
            }

            channels.isEmpty() && error != null -> ErrorState(
                error = error!!,
                onRetry = { reloadKey++ },
                onSettings = { LiveTv.openSettings(context) },
            )

            channels.isEmpty() -> ErrorState(
                error = IptvException(200, "De IPTV-bron heeft geen live zenders."),
                onRetry = { reloadKey++ },
                onSettings = { LiveTv.openSettings(context) },
            )

            else -> {
                SearchField(
                    query = query,
                    onQueryChange = { query = it },
                    modifier = Modifier.padding(horizontal = sidePadding, vertical = 4.dp),
                )
                val regions = categories?.regions.orEmpty()
                if (regions.size > 1) {
                    ChipRow(sidePadding) {
                        item {
                            LiveChip("Alle regio's", region == null) {
                                region = null
                                categoryId = null
                            }
                        }
                        items(regions) { r ->
                            LiveChip(r, region == r) {
                                region = r
                                categoryId = null
                            }
                        }
                    }
                }
                if (visibleCategories.isNotEmpty()) {
                    ChipRow(sidePadding) {
                        item { LiveChip("Alle categorieën", categoryId == null) { categoryId = null } }
                        items(visibleCategories, key = { it.id }) { category ->
                            val label = if (category.channelCount > 0) {
                                "${category.name} (${category.channelCount})"
                            } else {
                                category.name
                            }
                            LiveChip(label, categoryId == category.id) { categoryId = category.id }
                        }
                    }
                }
                TabRow(
                    selectedTabIndex = tab.ordinal,
                    containerColor = Color.Transparent,
                    contentColor = LiveTvAccent,
                    modifier = Modifier.padding(horizontal = sidePadding),
                ) {
                    Tab(
                        selected = tab == LiveTvTab.Channels,
                        onClick = { tab = LiveTvTab.Channels },
                        text = { Text("Zenders (${filtered.size})") },
                    )
                    Tab(
                        selected = tab == LiveTvTab.Guide,
                        onClick = { tab = LiveTvTab.Guide },
                        text = { Text("Gids") },
                    )
                }
                when (tab) {
                    LiveTvTab.Channels -> ChannelList(
                        channels = filtered,
                        isTv = isTv,
                        nowMs = nowMs,
                        sidePadding = sidePadding,
                        onPlay = { LiveTv.play(context, it, filtered) },
                    )
                    LiveTvTab.Guide -> GuideGrid(
                        channels = filtered,
                        isTv = isTv,
                        nowMs = nowMs,
                        sidePadding = sidePadding,
                        onPlay = { LiveTv.play(context, it, filtered) },
                    )
                }
            }
        }
    }
}

@Composable
private fun Header(isTv: Boolean, sidePadding: Dp, onBack: (() -> Unit)?, onSettings: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = if (onBack != null) sidePadding - 12.dp else sidePadding, end = sidePadding - 12.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Terug")
            }
        }
        Text(
            text = LiveTv.MENU_LABEL,
            style = if (isTv) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onSettings) {
            Icon(Icons.Filled.Settings, contentDescription = LiveTv.SETTINGS_LABEL)
        }
    }
}

@Composable
private fun CenterBox(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun ErrorState(error: IptvException, onRetry: () -> Unit, onSettings: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(error) { runCatching { focus.requestFocus() } }
    CenterBox {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(32.dp),
        ) {
            Text(
                text = if (error.notConfigured) "Nog geen IPTV ingesteld" else "Live TV laden lukt niet",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = if (error.notConfigured) {
                    "Vul je Xtream Codes-gegevens of M3U-playlist in om je zenders hier te zien."
                } else {
                    error.message.orEmpty()
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (error.notConfigured) {
                    Button(onClick = onSettings, modifier = Modifier.focusRequester(focus)) { Text("IPTV instellen") }
                } else {
                    Button(onClick = onRetry, modifier = Modifier.focusRequester(focus)) { Text("Opnieuw proberen") }
                    OutlinedButton(onClick = onSettings) { Text("Instellingen") }
                }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit, modifier: Modifier) {
    val keyboard = LocalSoftwareKeyboardController.current
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        placeholder = { Text("Zoek zender, nummer of programma") },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Filled.Clear, contentDescription = "Wissen")
                }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun ChipRow(sidePadding: Dp, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = sidePadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
        content = content,
    )
}

@Composable
private fun LiveChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = LiveTvAccent,
            selectedLabelColor = Color(0xFF111217),
        ),
    )
}

@Composable
private fun ChannelList(
    channels: List<IptvChannel>,
    isTv: Boolean,
    nowMs: Long,
    sidePadding: Dp,
    onPlay: (IptvChannel) -> Unit,
) {
    if (channels.isEmpty()) {
        CenterBox {
            Text("Geen zenders gevonden.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val listState = rememberLazyListState()
    val firstFocus = remember { FocusRequester() }
    var focusedOnce by rememberSaveable { mutableStateOf(false) }
    if (isTv) {
        // On TV, land on the first channel instead of the back button.
        LaunchedEffect(Unit) {
            if (!focusedOnce) {
                delay(100)
                if (runCatching { firstFocus.requestFocus() }.isSuccess) focusedOnce = true
            }
        }
    }
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(horizontal = sidePadding, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        itemsIndexed(channels, key = { _, channel -> channel.id }) { index, channel ->
            ChannelRow(
                channel = channel,
                nowMs = nowMs,
                isTv = isTv,
                onClick = { onPlay(channel) },
                modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
            )
        }
    }
}

@Composable
private fun ChannelRow(
    channel: IptvChannel,
    nowMs: Long,
    isTv: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        shape = RoundedCornerShape(12.dp),
        color = if (focused) LiveTvSurfaceHigh else LiveTvSurface,
        border = if (focused) BorderStroke(2.dp, LiveTvAccent) else null,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChannelLogo(channel, size = if (isTv) 64.dp else 52.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (channel.number > 0) {
                        Text(
                            text = channel.number.toString(),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                    Text(
                        text = channel.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val (now, next) = channel.nowAndNext(nowMs)
                if (now != null) {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = LiveTvLive, fontWeight = FontWeight.Bold)) { append("Nu  ") }
                            append(now.title)
                            withStyle(SpanStyle(color = Color(0xFF9DA2AE))) { append("  ${LiveTv.timeRange(now)}") }
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    LinearProgressIndicator(
                        progress = { now.progress(nowMs) },
                        color = LiveTvAccent,
                        trackColor = Color(0xFF34373F),
                        modifier = Modifier
                            .fillMaxWidth(if (isTv) 0.5f else 0.8f)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp)),
                    )
                } else {
                    Text(
                        text = if (channel.hasGuide) "Geen programma-info voor nu" else "Geen gids beschikbaar",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (next != null) {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append("Straks ${LiveTv.time(next.startMs)}  ") }
                            append(next.title)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun ChannelLogo(channel: IptvChannel, size: Dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF2A2D36)),
        contentAlignment = Alignment.Center,
    ) {
        val logo = channel.logoUrl
        if (logo != null) {
            AsyncImage(
                model = logo,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(5.dp),
            )
        } else {
            Text(
                text = channel.name.filter { it.isLetterOrDigit() }.take(3).uppercase(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = LiveTvAccent,
            )
        }
    }
}

@Composable
private fun GuideGrid(
    channels: List<IptvChannel>,
    isTv: Boolean,
    nowMs: Long,
    sidePadding: Dp,
    onPlay: (IptvChannel) -> Unit,
) {
    val shown = remember(channels) { channels.take(GUIDE_CHANNELS) }
    val ids = remember(shown) { shown.map { it.id } }
    var guide by remember { mutableStateOf<IptvGuide?>(null) }
    var guideError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(ids) {
        guideError = null
        if (ids.isEmpty()) {
            guide = null
            return@LaunchedEffect
        }
        try {
            guide = IptvApi.guide(ids, GUIDE_HOURS)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            guideError = e.message ?: "De gids laden lukt niet."
        }
    }

    val current = guide
    when {
        ids.isEmpty() -> CenterBox { Text("Geen zenders gevonden.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        current == null && guideError != null -> CenterBox { Text(guideError.orEmpty(), color = MaterialTheme.colorScheme.error) }
        current == null -> CenterBox { CircularProgressIndicator(color = LiveTvAccent) }
        else -> GuideTimeline(
            guide = current,
            channels = shown,
            truncated = channels.size > shown.size,
            isTv = isTv,
            nowMs = nowMs,
            sidePadding = sidePadding,
            onPlay = onPlay,
        )
    }
}

@Composable
private fun GuideTimeline(
    guide: IptvGuide,
    channels: List<IptvChannel>,
    truncated: Boolean,
    isTv: Boolean,
    nowMs: Long,
    sidePadding: Dp,
    onPlay: (IptvChannel) -> Unit,
) {
    val dpPerMinute = if (isTv) 5.dp else 4.dp
    val channelColumn = if (isTv) 200.dp else 120.dp
    val rowHeight = if (isTv) 72.dp else 64.dp
    val startMs = guide.startMs
    val endMs = maxOf(guide.endMs, startMs + 60 * 60_000L)
    val totalWidth = dpPerMinute * ((endMs - startMs) / 60_000f)
    val byChannel = remember(guide) { guide.rows.associate { it.channelId to it.programmes } }
    val hScroll = rememberScrollState()
    val density = LocalDensity.current

    fun x(ms: Long): Dp = dpPerMinute * ((ms.coerceIn(startMs, endMs) - startMs) / 60_000f)

    // Start with "now" a little in from the left edge.
    LaunchedEffect(guide) {
        val target = with(density) { (x(nowMs) - dpPerMinute * 20f).coerceAtLeast(0.dp).roundToPx() }
        hScroll.scrollTo(target)
    }

    Column(Modifier.fillMaxSize()) {
        if (truncated) {
            Text(
                text = "De gids toont de eerste $GUIDE_CHANNELS zenders. Kies een categorie of zoek om andere te zien.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = sidePadding, vertical = 4.dp),
            )
        }
        // Time ruler, every half hour.
        Row(Modifier.padding(start = sidePadding).height(28.dp)) {
            Spacer(Modifier.width(channelColumn))
            Box(
                Modifier
                    .weight(1f)
                    .horizontalScroll(hScroll),
            ) {
                Box(Modifier.width(totalWidth).fillMaxHeight()) {
                    val halfHour = 30 * 60_000L
                    var tick = (startMs + halfHour - 1) / halfHour * halfHour
                    while (tick < endMs) {
                        Text(
                            text = LiveTv.time(tick),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.offset(x = x(tick) + 4.dp),
                        )
                        tick += halfHour
                    }
                }
            }
        }
        LazyColumn(
            contentPadding = PaddingValues(start = sidePadding, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(channels, key = { it.id }) { channel ->
                Row(Modifier.height(rowHeight)) {
                    GuideChannelCell(channel, channelColumn, isTv) { onPlay(channel) }
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .horizontalScroll(hScroll),
                    ) {
                        Box(Modifier.width(totalWidth).fillMaxHeight()) {
                            val programmes = byChannel[channel.id].orEmpty()
                                .filter { it.endMs > startMs && it.startMs < endMs }
                            if (programmes.isEmpty()) {
                                Text(
                                    text = "Geen gids voor deze zender",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .align(Alignment.CenterStart)
                                        .offset(x = x(nowMs) + 8.dp),
                                )
                            }
                            programmes.forEach { programme ->
                                val left = x(programme.startMs)
                                val width = x(programme.endMs) - left - 3.dp
                                if (width > 4.dp) {
                                    ProgrammeCell(
                                        programme = programme,
                                        onAir = programme.isOnAir(nowMs),
                                        modifier = Modifier
                                            .offset(x = left)
                                            .width(width)
                                            .fillMaxHeight(),
                                        onClick = { onPlay(channel) },
                                    )
                                }
                            }
                            if (nowMs in startMs until endMs) {
                                Box(
                                    Modifier
                                        .offset(x = x(nowMs))
                                        .width(2.dp)
                                        .fillMaxHeight()
                                        .background(LiveTvLive),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GuideChannelCell(channel: IptvChannel, width: Dp, isTv: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        shape = RoundedCornerShape(8.dp),
        color = if (focused) LiveTvSurfaceHigh else LiveTvSurface,
        border = if (focused) BorderStroke(2.dp, LiveTvAccent) else null,
        modifier = Modifier
            .width(width - 4.dp)
            .fillMaxHeight(),
    ) {
        Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            ChannelLogo(channel, size = if (isTv) 48.dp else 40.dp)
            if (isTv) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = channel.name,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            } else if (channel.number > 0) {
                Spacer(Modifier.width(6.dp))
                Text(channel.number.toString(), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun ProgrammeCell(programme: IptvProgramme, onAir: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        shape = RoundedCornerShape(8.dp),
        color = when {
            focused -> LiveTvAccent
            onAir -> Color(0xFF2C3040)
            else -> LiveTvSurface
        },
        contentColor = if (focused) Color(0xFF111217) else Color.White,
        modifier = modifier,
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Text(
                text = programme.title.ifBlank { "Onbekend programma" },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (onAir) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = LiveTv.timeRange(programme),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                color = if (focused) Color(0xFF33363F) else Color(0xFF9DA2AE),
            )
        }
    }
}
