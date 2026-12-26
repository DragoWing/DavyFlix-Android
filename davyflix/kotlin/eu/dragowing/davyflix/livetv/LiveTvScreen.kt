package eu.dragowing.davyflix.livetv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Guide rows are fetched for this many channels per request, as they scroll into view. */
private const val GUIDE_CHUNK = 100
private const val GUIDE_HOURS = 6
private const val REFRESH_MILLIS = 60_000L

/**
 * DavyFlix Live: IPTV and library channels and programme guide on one screen, with
 * favourites, categories, regions and search. Every row is a channel with its
 * programmes on a shared timeline, so what is on now and later shows without
 * switching tabs. Used as the phone's "Live" tab and inside
 * [LiveTvActivity] on Android TV. Selecting a channel opens
 * [LiveTvPlayerActivity], which zaps through the list as filtered here.
 *
 * Favourites live on the server per profile (`/api/v2/iptv/favorites`), the
 * same list the web app uses.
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
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    var recentOnly by rememberSaveable { mutableStateOf(false) }
    var recents by remember { mutableStateOf(LiveTvSession.cachedRecents) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // Favourite changes not yet confirmed by a reload, so the heart flips at once.
    val favoriteOverrides = remember { mutableStateMapOf<String, Boolean>() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(reloadKey) {
        if (channels.isEmpty()) loading = true
        try {
            val loadedCategories = IptvApi.categories()
            val loadedChannels = IptvApi.channels()
            categories = loadedCategories
            channels = loadedChannels
            recents = try {
                IptvApi.recents().also { LiveTvSession.cachedRecents = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LiveTvSession.cachedRecents
            }
            favoriteOverrides.clear()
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
                    favoriteOverrides.clear()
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
    val withFavorites = remember(channels, favoriteOverrides.toMap()) {
        if (favoriteOverrides.isEmpty()) {
            channels
        } else {
            channels.map { ch -> favoriteOverrides[ch.id]?.let { ch.copy(isFavorite = it) } ?: ch }
        }
    }
    val favoriteCount = remember(withFavorites) { withFavorites.count { it.isFavorite } }
    val recentChannels = remember(withFavorites, recents) {
        val byId = withFavorites.associateBy { it.id }
        recents.mapNotNull { byId[it] }
    }
    val filtered = remember(withFavorites, recentChannels, categoryById, region, categoryId, query, favoritesOnly, recentOnly) {
        val q = query.trim()
        (if (recentOnly) recentChannels else withFavorites).filter { channel ->
            (!favoritesOnly || channel.isFavorite) &&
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

    fun toggleFavorite(channel: IptvChannel) {
        val next = !channel.isFavorite
        favoriteOverrides[channel.id] = next
        scope.launch {
            try {
                IptvApi.setFavorite(channel.id, next)
                LiveTvSession.cachedChannels = LiveTvSession.cachedChannels.map {
                    if (it.id == channel.id) it.copy(isFavorite = next) else it
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                favoriteOverrides.remove(channel.id)
                android.widget.Toast.makeText(
                    context,
                    "Favoriet opslaan lukt niet: ${e.message ?: "onbekende fout"}",
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    fun clearRecents() {
        val previous = recents
        recents = emptyList()
        recentOnly = false
        LiveTvSession.cachedRecents = emptyList()
        scope.launch {
            try {
                IptvApi.clearRecents()
                android.widget.Toast.makeText(context, "Recent bekeken is gewist", android.widget.Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                recents = previous
                LiveTvSession.cachedRecents = previous
                android.widget.Toast.makeText(
                    context,
                    "Wissen lukt niet: ${e.message ?: "onbekende fout"}",
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    // Android TV: groups on the left, info and live preview on top, guide below.
    if (isTv && channels.isNotEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(contentPadding),
        ) {
            LiveTvTvLayout(
                channels = withFavorites,
                categories = categories,
                recents = recents,
                nowMs = nowMs,
                onToggleFavorite = { channel ->
                    toggleFavorite(channel)
                    android.widget.Toast.makeText(
                        context,
                        if (channel.isFavorite) "${channel.name} uit favorieten gehaald" else "${channel.name} toegevoegd aan favorieten",
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                },
                onClearRecents = ::clearRecents,
                onSettings = { LiveTv.openSettings(context) },
            )
        }
        return
    }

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
                error = IptvException(200, "Er zijn nu geen zenders."),
                onRetry = { reloadKey++ },
                onSettings = { LiveTv.openSettings(context) },
            )

            else -> {
                SearchField(
                    query = query,
                    onQueryChange = { query = it },
                    modifier = Modifier.padding(horizontal = sidePadding, vertical = 4.dp),
                )
                ProviderNotice(Modifier.padding(horizontal = sidePadding, vertical = 4.dp))
                if (query.isBlank() && !favoritesOnly && !recentOnly && categoryId == null && region == null) {
                    OnNowRow(withFavorites, nowMs, sidePadding) { LiveTv.play(context, it, filtered) }
                }
                val regions = categories?.regions.orEmpty()
                ChipRow(sidePadding) {
                    item {
                        LiveChip(
                            label = "Favorieten ($favoriteCount)",
                            selected = favoritesOnly,
                            leadingIcon = if (favoritesOnly) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        ) {
                            favoritesOnly = !favoritesOnly
                            if (favoritesOnly) recentOnly = false
                        }
                    }
                    if (recentChannels.isNotEmpty() || recentOnly) {
                        item {
                            LiveChip(
                                label = "Recent bekeken (${recentChannels.size})",
                                selected = recentOnly,
                            ) {
                                recentOnly = !recentOnly
                                if (recentOnly) favoritesOnly = false
                            }
                        }
                    }
                    if (recentOnly && recentChannels.isNotEmpty()) {
                        item {
                            LiveChip(
                                label = "Wissen",
                                selected = false,
                                leadingIcon = Icons.Filled.Clear,
                                onClick = ::clearRecents,
                            )
                        }
                    }
                    if (regions.size > 1) {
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
                Text(
                    text = "${filtered.size} zenders",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = sidePadding, vertical = 6.dp),
                )
                if (filtered.isEmpty()) {
                    CenterBox {
                        Text(
                            text = if (favoritesOnly && favoriteCount == 0) {
                                "Nog geen favorieten. Kies het hartje bij een zender om er een toe te voegen."
                            } else {
                                "Geen zenders gevonden."
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(32.dp),
                        )
                    }
                } else {
                    GuideGrid(
                        channels = filtered,
                        isTv = isTv,
                        nowMs = nowMs,
                        sidePadding = sidePadding,
                        onPlay = { LiveTv.play(context, it, filtered) },
                        onToggleFavorite = ::toggleFavorite,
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
                text = if (error.notConfigured) "Nog geen zenders" else "Live laden lukt niet",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = if (error.notConfigured) {
                    "Vul je Xtream Codes-gegevens of M3U-playlist in om je zenders hier te zien. " +
                        "Eigen 24/7-zenders uit de bibliotheek maakt de beheerder op de website: Live → Instellingen → Zenders."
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
internal fun SearchField(query: String, onQueryChange: (String) -> Unit, modifier: Modifier) {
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
private fun LiveChip(
    label: String,
    selected: Boolean,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1) },
        leadingIcon = leadingIcon?.let { icon ->
            { Icon(icon, contentDescription = null, tint = if (selected) LiveTvLive else LocalContentColor.current) }
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = LiveTvAccent,
            selectedLabelColor = Color(0xFF111217),
        ),
    )
}

@Composable
internal fun ChannelLogo(channel: IptvChannel, size: Dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(channel.logoColor()),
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
                color = if (channel.color != null) Color.White else LiveTvAccent,
            )
        }
    }
}

/**
 * Channels and guide in one list. Guide rows load in chunks of [GUIDE_CHUNK]
 * for the channels around the visible ones, so long lineups need no paging
 * and the first screen shows quickly. Until a row's guide arrives it shows
 * the now/next the channel list already carries.
 */
/**
 * The guide: per channel a row with its programmes on a shared timeline and a
 * red line at the current time. Also used by the player's guide overlay, which
 * passes [playingId] (marked with a red bar), [focusChannelId] (focused and
 * scrolled to when shown) and [onFocusItem] (fills the info panel).
 */
@Composable
internal fun GuideGrid(
    channels: List<IptvChannel>,
    isTv: Boolean,
    nowMs: Long,
    sidePadding: Dp,
    onPlay: (IptvChannel) -> Unit,
    onToggleFavorite: (IptvChannel) -> Unit,
    playingId: String? = null,
    focusChannelId: String? = null,
    onFocusItem: ((IptvChannel, IptvProgramme?) -> Unit)? = null,
    showFavoriteButton: Boolean = true,
    scrollResetKey: Any? = null,
) {
    // A new hour moves the window, so the rows are fetched again.
    val hour = nowMs / 3_600_000L
    val rows = remember(hour) { mutableStateMapOf<String, List<IptvProgramme>>() }
    var window by remember(hour) { mutableStateOf<Pair<Long, Long>?>(null) }
    var guideError by remember(hour) { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val latestChannels by androidx.compose.runtime.rememberUpdatedState(channels)

    LaunchedEffect(hour, listState) {
        val requested = mutableSetOf<String>()
        snapshotFlow {
            val visible = listState.layoutInfo.visibleItemsInfo
            val first = visible.firstOrNull()?.index ?: 0
            val last = visible.lastOrNull()?.index ?: 0
            Triple(first, last, latestChannels)
        }.collect { (first, last, list) ->
            while (true) {
                val from = (first - 20).coerceAtLeast(0)
                val to = (last + 60).coerceAtMost(list.size)
                if (from >= to) break
                val missing = list.subList(from, to)
                    .map { it.id }
                    .filter { it !in requested }
                    .take(GUIDE_CHUNK)
                if (missing.isEmpty()) break
                requested += missing
                try {
                    val guide = IptvApi.guide(missing, GUIDE_HOURS)
                    if (window == null) window = guide.startMs to guide.endMs
                    guide.rows.forEach { rows[it.channelId] = it.programmes }
                    missing.forEach { id -> if (id !in rows) rows[id] = emptyList() }
                    guideError = null
                } catch (e: CancellationException) {
                    requested -= missing.toSet()
                    throw e
                } catch (e: Exception) {
                    // Let a later scroll try these channels again.
                    requested -= missing.toSet()
                    guideError = e.message ?: "De gids laden lukt niet."
                    break
                }
            }
        }
    }

    val startMs = window?.first ?: (hour * 3_600_000L)
    val endMs = window?.second?.coerceAtLeast(startMs + 60 * 60_000L) ?: (startMs + GUIDE_HOURS * 3_600_000L)
    val dpPerMinute = if (isTv) 5.dp else 4.dp
    val channelColumn = if (isTv) 220.dp else 128.dp
    val rowHeight = if (isTv) 72.dp else 64.dp
    val totalWidth = dpPerMinute * ((endMs - startMs) / 60_000f)
    val hScroll = rememberScrollState()
    val density = LocalDensity.current

    fun x(ms: Long): Dp = dpPerMinute * ((ms.coerceIn(startMs, endMs) - startMs) / 60_000f)

    // Start with "now" a little in from the left edge.
    LaunchedEffect(startMs) {
        val target = with(density) { (x(nowMs) - dpPerMinute * 20f).coerceAtLeast(0.dp).roundToPx() }
        hScroll.scrollTo(target)
    }

    // A new group starts at its first channel.
    var lastResetKey by remember { mutableStateOf(scrollResetKey) }
    LaunchedEffect(scrollResetKey) {
        if (scrollResetKey != lastResetKey) {
            lastResetKey = scrollResetKey
            listState.scrollToItem(0)
        }
    }
    val favoriteColumn = if (showFavoriteButton) FAVORITE_BUTTON else 0.dp

    val firstFocus = remember { FocusRequester() }
    var focusedOnce by rememberSaveable { mutableStateOf(false) }
    val focusIndex = remember(channels, focusChannelId) {
        channels.indexOfFirst { it.id == focusChannelId }.coerceAtLeast(0)
    }
    if (focusChannelId != null) {
        // The player's guide opens on the playing channel.
        LaunchedEffect(focusChannelId) {
            listState.scrollToItem((focusIndex - 2).coerceAtLeast(0))
            delay(100)
            runCatching { firstFocus.requestFocus() }
        }
    } else if (isTv) {
        // On TV, land on the first channel instead of the back button.
        LaunchedEffect(Unit) {
            if (!focusedOnce) {
                delay(100)
                if (runCatching { firstFocus.requestFocus() }.isSuccess) focusedOnce = true
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        guideError?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = sidePadding, vertical = 4.dp),
            )
        }
        // Time ruler, every half hour.
        Row(Modifier.padding(start = sidePadding).height(28.dp)) {
            Spacer(Modifier.width(channelColumn + favoriteColumn))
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
            state = listState,
            contentPadding = PaddingValues(start = sidePadding, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(channels, key = { _, channel -> channel.id }) { index, channel ->
                Row(Modifier.height(rowHeight), verticalAlignment = Alignment.CenterVertically) {
                    if (showFavoriteButton) FavoriteButton(channel) { onToggleFavorite(channel) }
                    GuideChannelCell(
                        channel = channel,
                        width = channelColumn,
                        isTv = isTv,
                        modifier = if (index == focusIndex) Modifier.focusRequester(firstFocus) else Modifier,
                        playing = channel.id == playingId,
                        onClick = { onPlay(channel) },
                        onLongClick = { onToggleFavorite(channel) },
                        onFocused = onFocusItem?.let { cb -> { cb(channel, null) } },
                    )
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .horizontalScroll(hScroll),
                    ) {
                        Box(Modifier.width(totalWidth).fillMaxHeight()) {
                            val loaded = rows[channel.id]
                            val programmes = loaded.orEmpty().filter { it.endMs > startMs && it.startMs < endMs }
                            if (programmes.isEmpty()) {
                                val placeholder = when {
                                    loaded != null -> "Geen gids voor deze zender"
                                    else -> channel.nowAndNext(nowMs).first?.let { "Nu: ${it.title}" }
                                }
                                if (placeholder != null) {
                                    Text(
                                        text = placeholder,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .align(Alignment.CenterStart)
                                            .offset(x = x(nowMs) + 8.dp),
                                    )
                                }
                            }
                            programmes.forEach { programme ->
                                val left = x(programme.startMs)
                                val width = x(programme.endMs) - left - 3.dp
                                if (width > 4.dp) {
                                    val leftPx = with(density) { left.roundToPx() }
                                    val roomPx = with(density) { (width - 72.dp).coerceAtLeast(0.dp).roundToPx() }
                                    ProgrammeCell(
                                        // Keep the title in view when the programme started off screen.
                                        titleShift = { (hScroll.value - leftPx).coerceIn(0, roomPx) },
                                        programme = programme,
                                        onAir = programme.isOnAir(nowMs),
                                        progress = if (programme.isOnAir(nowMs)) programme.progress(nowMs) else 0f,
                                        modifier = Modifier
                                            .offset(x = left)
                                            .width(width)
                                            .fillMaxHeight(),
                                        onClick = { onPlay(channel) },
                                        onFocused = onFocusItem?.let { cb -> { cb(channel, programme) } },
                                    )
                                }
                            }
                            if (nowMs in startMs until endMs) {
                                Box(
                                    Modifier
                                        .offset(x = x(nowMs))
                                        .width(2.dp)
                                        .fillMaxHeight()
                                        .background(LiveTvAccent),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private val FAVORITE_BUTTON = 44.dp

@Composable
private fun FavoriteButton(channel: IptvChannel, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        shape = RoundedCornerShape(8.dp),
        color = if (focused) LiveTvSurfaceHigh else Color.Transparent,
        border = if (focused) BorderStroke(2.dp, LiveTvAccent) else null,
        modifier = Modifier
            .width(FAVORITE_BUTTON - 4.dp)
            .fillMaxHeight(),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = if (channel.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                contentDescription = if (channel.isFavorite) {
                    "${channel.name} verwijderen uit favorieten"
                } else {
                    "${channel.name} toevoegen aan favorieten"
                },
                tint = if (channel.isFavorite) LiveTvLive else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun GuideChannelCell(
    channel: IptvChannel,
    width: Dp,
    isTv: Boolean,
    modifier: Modifier,
    playing: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onFocused: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    if (onFocused != null) {
        LaunchedEffect(focused) { if (focused) onFocused() }
    }
    Box(
        modifier = modifier
            .width(width - 4.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(8.dp))
            .background(if (focused) LiveTvSurfaceHigh else LiveTvSurface)
            .then(if (focused) Modifier.border(2.dp, LiveTvAccent, RoundedCornerShape(8.dp)) else Modifier)
            .combinedClickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        if (playing) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(LiveTvAccent),
            )
        }
        Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            ChannelLogo(channel, size = if (isTv) 48.dp else 40.dp)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                if (channel.number > 0) {
                    Text(
                        text = channel.number.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (playing) LiveTvAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = channel.name,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (channel.isFavorite) {
                Icon(
                    Icons.Filled.Favorite,
                    contentDescription = "Favoriet",
                    tint = LiveTvLive,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun ProgrammeCell(
    programme: IptvProgramme,
    onAir: Boolean,
    progress: Float,
    modifier: Modifier,
    onClick: () -> Unit,
    onFocused: (() -> Unit)? = null,
    titleShift: () -> Int = { 0 },
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    if (onFocused != null) {
        LaunchedEffect(focused) { if (focused) onFocused() }
    }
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
        Box {
            if (onAir && !focused && progress > 0f) {
                // What has aired so far, as a slightly lighter band.
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progress)
                        .background(Color(0x14FFFFFF)),
                )
            }
            Column(
                Modifier
                    .offset { androidx.compose.ui.unit.IntOffset(titleShift(), 0) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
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
}
