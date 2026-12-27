package eu.dragowing.davyflix.wrapped

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import coil3.compose.AsyncImage
import eu.dragowing.davyflix.theme.DavyFlixThemeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

// The recap as a story of full-screen scenes, for the phone and the TV. It
// follows web/src/components/wrapped/ in DragoWing/DavyFlix: same scenes, same
// colors (Silo's blue, red and orange), our name and icon.

internal const val WRAPPED_FONT_BOLD = "fonts/davyflix_jakarta_800.ttf"
private const val WRAPPED_FONT = "fonts/davyflix_jakarta_600.ttf"
internal const val WRAPPED_MARK = "davyflix_mark.png"
internal const val WRAPPED_ESTIMATED = "Een deel van de oudere kijktijd is geschat."

internal val WrBlue = Color(0xFF0034FB)
internal val WrRed = Color(0xFFF50B4F)
internal val WrOrange = Color(0xFFFA7604)
internal val WrNight = Color(0xFF05070D)
internal val WrNavy = Color(0xFF101820)
private val WrBlueText = Color(0xFF7BA4FF)
internal val WrInk = Color(0xFFF1F4F8)
internal val WrMuted = WrInk.copy(alpha = 0.66f)
internal val WrLine = WrInk.copy(alpha = 0.16f)
internal val WrStripe = Brush.horizontalGradient(
    0f to Color.Transparent, 0.25f to WrBlue, 0.55f to WrRed, 0.8f to WrOrange, 1f to Color.Transparent,
)

sealed interface WrappedState {
    data object Loading : WrappedState
    data object Failed : WrappedState
    data class Ready(val report: WrappedReport) : WrappedState
}

/**
 * Sizes for one screen, as the website's `clamp(min, n * vw, max)`. [vw] is a
 * hundredth of the screen; a wide, short screen goes by its height, so a scene
 * scales like a slide.
 */
internal class WrappedMetrics(val wide: Boolean, private val vw: Float, private val fontScale: Float) {
    fun dp(min: Float, vws: Float, max: Float): Dp = (vws * vw).coerceIn(min, max).dp

    @Composable
    fun sp(min: Float, vws: Float, max: Float): TextUnit =
        with(LocalDensity.current) { (dp(min, vws, max) * fontScale).toSp() }
}

@Composable
internal fun rememberWrappedFonts(): FontFamily {
    val assets = LocalContext.current.assets
    return remember(assets) {
        FontFamily(
            Font(WRAPPED_FONT, assets, FontWeight.SemiBold),
            Font(WRAPPED_FONT_BOLD, assets, FontWeight.ExtraBold),
        )
    }
}

@Composable
internal fun rememberWrappedMark(): ImageBitmap {
    val assets = LocalContext.current.assets
    return remember(assets) {
        assets.open(WRAPPED_MARK).use(android.graphics.BitmapFactory::decodeStream).asImageBitmap()
    }
}

@Composable
internal fun WrappedStory(
    state: WrappedState,
    year: Int,
    years: List<Int>,
    isTv: Boolean,
    onYear: (Int) -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit,
) {
    val fonts = rememberWrappedFonts()
    val report = (state as? WrappedState.Ready)?.report
    val scenes = remember(report) { report?.let(::scenesOf).orEmpty() }
    var index by remember(report) { mutableIntStateOf(0) }
    // On the TV the arrows walk through the story; Up moves to the year.
    var onYearChip by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }

    fun go(step: Int) {
        if (scenes.isEmpty()) return
        index = if (step > 0 && index == scenes.lastIndex) 0 else (index + step).coerceIn(0, scenes.lastIndex)
    }

    fun nextYear() = onYear(years[(years.indexOf(year) + 1) % years.size])

    // One target for the whole story: the remote never has to find a button.
    val keys = if (!isTv) {
        Modifier
    } else {
        Modifier
            .focusRequester(focus)
            .onPreviewKeyEvent { event ->
                val press = event.type == KeyEventType.KeyDown
                when (event.key) {
                    Key.DirectionRight -> if (press && !onYearChip) go(1)
                    Key.DirectionLeft -> if (press && !onYearChip) go(-1)
                    Key.DirectionUp -> if (press) onYearChip = true
                    Key.DirectionDown -> if (press) onYearChip = false
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> if (press && event.nativeKeyEvent.repeatCount == 0) {
                        when {
                            onYearChip -> nextYear()
                            state is WrappedState.Failed -> onRetry()
                            else -> go(1)
                        }
                    }
                    else -> return@onPreviewKeyEvent false
                }
                true
            }
            .focusable()
    }
    if (isTv) LaunchedEffect(Unit) { focus.requestFocus() }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(WrNight)
            .then(keys)
            .pointerInput(scenes) {
                var dragged = 0f
                detectHorizontalDragGestures(
                    onDragStart = { dragged = 0f },
                    onDragEnd = {
                        // A swipe never wraps around from the last scene to the first.
                        if (dragged < -48.dp.toPx() && index < scenes.lastIndex) go(1)
                        if (dragged > 48.dp.toPx()) go(-1)
                    },
                ) { _, amount -> dragged += amount }
            },
    ) {
        val wide = maxWidth > maxHeight
        val vw = if (wide) min(maxWidth.value / 100, maxHeight.value * 1.6f / 100) else maxWidth.value / 100
        val metrics = WrappedMetrics(wide, vw, LocalDensity.current.fontScale.coerceIn(0.85f, 1.3f))
        val scene = scenes.getOrNull(index)
        SceneBackground(scene, report, wide)
        val edge = metrics.dp(20f, 5.5f, 96f)
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = edge, vertical = if (isTv) 24.dp else 8.dp),
        ) {
            StoryHeader(fonts, year, isTv, onYearChip, onYear = ::nextYear, onClose = onClose)
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds(), contentAlignment = Alignment.CenterStart) {
                when (state) {
                    WrappedState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = WrBlueText)
                    WrappedState.Failed -> Column {
                        Heading("Kan Wrapped niet laden.", metrics, fonts)
                        Spacer(Modifier.height(20.dp))
                        PillButton("Opnieuw proberen", fonts, primary = true, onClick = onRetry)
                    }
                    is WrappedState.Ready -> AnimatedContent(
                        targetState = scene,
                        transitionSpec = {
                            (fadeIn(tween(420)) + slideInVertically(tween(420)) { it / 24 }) togetherWith fadeOut(tween(140))
                        },
                        label = "wrapped scene",
                    ) { shown ->
                        SceneFrame(wide) {
                            if (shown != null) SceneBody(shown, state.report, metrics, fonts, isTv)
                        }
                    }
                }
            }
            StoryFooter(fonts, report?.tz, scenes.size, index, isTv, onPrevious = { go(-1) }, onNext = { go(1) })
        }
    }
}

/**
 * Keeps a scene in one screen. A tall phone scrolls what does not fit; a wide
 * screen, where a remote cannot scroll, makes the whole scene a little smaller.
 */
@Composable
private fun SceneFrame(wide: Boolean, content: @Composable ColumnScope.() -> Unit) {
    if (!wide) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 16.dp), content = content)
        }
        return
    }
    Box(Modifier.fillMaxSize().padding(vertical = 10.dp), contentAlignment = Alignment.CenterStart) {
        Column(
            Modifier.fillMaxWidth().layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                val scale = min(1f, constraints.maxHeight / placeable.height.coerceAtLeast(1).toFloat())
                layout(placeable.width, (placeable.height * scale).roundToInt()) {
                    placeable.placeWithLayer(0, 0) {
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                    }
                }
            },
            content = content,
        )
    }
}

@Composable
private fun SceneBackground(scene: Scene?, report: WrappedReport?, wide: Boolean) {
    val light = when (scene) {
        Scene.Origins, Scene.Actor -> WrOrange
        Scene.Rewatch, Scene.Streak -> WrRed
        else -> WrBlue
    }
    val side = when (scene) {
        Scene.FirstTitle -> 0.12f
        Scene.EpisodeRun, Scene.LatestTitle, Scene.TopMovies, Scene.Finale -> 0.5f
        else -> 0.88f
    }
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.linearGradient(0f to WrNavy, 0.7f to WrNight))
        drawRect(
            Brush.radialGradient(
                0f to light.copy(alpha = 0.18f), 1f to Color.Transparent,
                center = Offset(size.width * side, size.height * 0.52f), radius = size.maxDimension * 0.55f,
            ),
        )
    }
    val still = report?.let { r -> scene?.let { backdropOf(it, r) } }
    if (still != null) StillBackdrop(still, scene, wide)
    if (scene == Scene.Actor && report?.actorPhotoUrl == null) Spotlight()
}

/** A still from the viewer's own title, darkened under the text. */
@Composable
private fun StillBackdrop(still: String, scene: Scene?, wide: Boolean) {
    val even = scene in setOf(Scene.EpisodeRun, Scene.LatestTitle, Scene.TopMovies, Scene.TopShows, Scene.Habits)
    var loaded by remember(still) { mutableStateOf(false) }
    val appear = remember(still) { Animatable(0f) }
    LaunchedEffect(loaded) { if (loaded) appear.animateTo(1f, tween(700)) }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = appear.value }) {
        AsyncImage(
            model = still,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            onSuccess = { loaded = true },
            modifier = Modifier.fillMaxSize(),
        )
        val shade = if (even || !wide) {
            Brush.horizontalGradient(listOf(WrNight.copy(alpha = 0.78f), WrNight.copy(alpha = 0.78f)))
        } else {
            Brush.horizontalGradient(
                0.12f to WrNight.copy(alpha = 0.94f), 0.55f to WrNight.copy(alpha = 0.72f), 1f to WrNight.copy(alpha = 0.38f),
            )
        }
        Box(Modifier.fillMaxSize().background(shade))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 0.88f to WrNight)))
    }
}

/** Two crossing lights behind an actor without a photo. */
@Composable
private fun Spotlight() {
    Canvas(Modifier.fillMaxSize()) {
        fun beam(top: Float, left: Float, right: Float) = drawPath(
            Path().apply {
                moveTo(size.width * top, 0f)
                lineTo(size.width * right, size.height)
                lineTo(size.width * left, size.height)
                close()
            },
            WrOrange.copy(alpha = 0.16f),
        )
        beam(0.66f, 0.62f, 1.05f)
        beam(0.95f, 0.45f, 0.9f)
    }
}

@Composable
private fun StoryHeader(
    fonts: FontFamily,
    year: Int,
    isTv: Boolean,
    yearFocused: Boolean,
    onYear: () -> Unit,
    onClose: () -> Unit,
) {
    val mark = rememberWrappedMark()
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
            Image(mark, contentDescription = null, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(8.dp))
            Label(WRAPPED_NAME, fonts, 17.dp, Modifier.weight(1f), bold = true)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (yearFocused) WrInk else Color.Transparent)
                    .border(1.dp, WrLine, CircleShape)
                    .then(
                        if (isTv) {
                            Modifier.semantics { contentDescription = "Wrapped-jaar $year" }
                        } else {
                            Modifier.clickable(onClickLabel = "Ander jaar", onClick = onYear)
                        },
                    )
                    .heightIn(min = if (isTv) 34.dp else 44.dp)
                    .padding(horizontal = 14.dp),
            ) {
                val color = if (yearFocused) WrNight else WrInk
                Label(year.toString(), fonts, 15.dp, color = color)
                Icon(Icons.Filled.UnfoldMore, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
            }
            if (!isTv) {
                Spacer(Modifier.width(8.dp))
                RoundButton(Icons.Filled.Close, "Sluiten", onClick = onClose)
            }
        }
        Box(Modifier.fillMaxWidth().height(2.5.dp).graphicsLayer { alpha = 0.55f }.background(WrStripe))
    }
}

@Composable
private fun StoryFooter(
    fonts: FontFamily,
    tz: String?,
    count: Int,
    index: Int,
    isTv: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    val last = index == count - 1
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 50.dp),
    ) {
        Label(tz.orEmpty(), fonts, 12.dp, Modifier.weight(1f), color = WrMuted)
        if (count < 2) return@Row
        Row(
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier
                .padding(horizontal = 10.dp)
                .width(if (isTv) 260.dp else 118.dp)
                .semantics { contentDescription = "Scène ${index + 1} van $count" },
        ) {
            repeat(count) {
                Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(if (it <= index) WrInk else WrLine))
            }
        }
        // On the TV these only show what Left and Right do.
        RoundButton(
            Icons.AutoMirrored.Filled.ArrowBack, "Vorige scène",
            enabled = index > 0, interactive = !isTv, onClick = onPrevious,
        )
        Spacer(Modifier.width(8.dp))
        RoundButton(
            if (last) Icons.Filled.Replay else Icons.AutoMirrored.Filled.ArrowForward,
            if (last) "Opnieuw afspelen" else "Volgende scène",
            primary = true, interactive = !isTv, onClick = onNext,
        )
    }
}

@Composable
private fun RoundButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    primary: Boolean = false,
    interactive: Boolean = true,
    onClick: () -> Unit,
) {
    val palette = DavyFlixThemeState.palette
    Box(
        Modifier
            .size(46.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.35f }
            .clip(CircleShape)
            .background(if (primary) palette.accent else Color.Transparent)
            .border(1.dp, if (primary) Color.Transparent else WrLine, CircleShape)
            .then(if (interactive) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = if (primary) palette.onAccent else WrInk, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun PillButton(label: String, fonts: FontFamily, primary: Boolean, icon: ImageVector? = null, onClick: () -> Unit) {
    val palette = DavyFlixThemeState.palette
    val color = if (primary) palette.onAccent else WrInk
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (primary) palette.accent else Color.Transparent)
            .border(1.dp, if (primary) Color.Transparent else WrLine, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .heightIn(min = 46.dp)
            .padding(horizontal = 16.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Label(label, fonts, 15.dp, color = color)
    }
}

// --- text -------------------------------------------------------------------

/** Small text of the frame itself; [size] ignores the system font scale. */
@Composable
internal fun Label(
    text: String,
    fonts: FontFamily,
    size: Dp,
    modifier: Modifier = Modifier,
    color: Color = WrInk,
    bold: Boolean = false,
) {
    Text(
        text,
        modifier = modifier,
        color = color,
        fontFamily = fonts,
        fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.SemiBold,
        fontSize = with(LocalDensity.current) { size.toSp() },
        letterSpacing = (-0.02).em,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun Heading(text: String, m: WrappedMetrics, fonts: FontFamily, size: TextUnit? = null, align: TextAlign = TextAlign.Start) {
    Text(
        text,
        modifier = Modifier.semantics { heading() },
        color = WrInk,
        fontFamily = fonts,
        fontWeight = FontWeight.SemiBold,
        fontSize = size ?: m.sp(26f, 5f, 88f),
        lineHeight = 1.14.em,
        letterSpacing = (-0.025).em,
        textAlign = align,
        style = TextStyle(lineBreak = LineBreak.Heading),
    )
}

@Composable
private fun WrappedMetrics.smallHeading() = sp(22f, 3f, 58f)

/** The big fact of a scene. A long name steps down in size. */
@Composable
private fun Stat(
    text: String,
    m: WrappedMetrics,
    fonts: FontFamily,
    vws: Float = 7f,
    min: Float = 37f,
    color: Color = WrInk,
    align: TextAlign = TextAlign.Start,
) {
    val fit = if (text.length > 44) 0.46f else if (text.length > 22) 0.68f else 1f
    Text(
        text,
        modifier = Modifier.padding(vertical = 6.dp),
        color = color,
        fontFamily = fonts,
        fontWeight = FontWeight.ExtraBold,
        fontSize = m.sp(min * fit, vws * fit, 128f * fit),
        lineHeight = 1.06.em,
        letterSpacing = (-0.05).em,
        textAlign = align,
        style = TextStyle(lineBreak = LineBreak.Heading),
    )
}

@Composable
private fun Body(
    text: String,
    m: WrappedMetrics,
    fonts: FontFamily,
    modifier: Modifier = Modifier,
    color: Color = WrInk.copy(alpha = 0.86f),
    align: TextAlign = TextAlign.Start,
    small: Boolean = false,
    maxLines: Int = Int.MAX_VALUE,
) {
    Text(
        text,
        modifier = modifier,
        color = color,
        fontFamily = fonts,
        fontWeight = FontWeight.SemiBold,
        fontSize = if (small) m.sp(13f, 1.25f, 18f) else m.sp(16f, 1.9f, 29f),
        lineHeight = 1.4.em,
        textAlign = align,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

// --- scenes -----------------------------------------------------------------

@Composable
private fun ColumnScope.SceneBody(scene: Scene, r: WrappedReport, m: WrappedMetrics, fonts: FontFamily, isTv: Boolean) {
    when (scene) {
        Scene.Time -> TimeScene(r, m, fonts)
        Scene.Origins -> OriginsScene(r, m, fonts)
        Scene.FirstTitle -> r.firstTitle?.let { FirstTitleScene(it, m, fonts) }
        Scene.Mix -> PairScene(
            "Unieke films en afleveringen gestreamd",
            r.movies.takeIf { it > 0 }?.let { count(it, "film", "films") }, r.topMovies.firstOrNull(),
            r.episodes.takeIf { it > 0 }?.let(::episodesText), r.topSeries.firstOrNull(),
            m, fonts,
            note = "Elk item telt één keer mee als het dit jaar is voltooid of minstens 30 seconden is gestreamd.",
        )
        Scene.TopShows -> TopShowsScene(r.topSeries, m, fonts)
        Scene.TopMovies -> TopMoviesScene(r.topMovies, m, fonts)
        Scene.EpisodeRun -> r.episodeRun?.let { EpisodeRunScene(it, m, fonts) }
        Scene.Rewatch -> r.rewatch?.let { RewatchScene(it, m, fonts) }
        Scene.Actor -> ActorScene(r, m, fonts)
        Scene.Taste -> PairScene(
            "Je smaak naar kijktijd",
            r.genre, r.genreTitle,
            r.decade.takeIf { it > 0 }?.let { "Jaren $it" }, r.decadeTitle,
            m, fonts,
        )
        Scene.Streak -> StreakScene(r, m, fonts)
        Scene.Rhythm -> RhythmScene(r, m, fonts, isTv)
        Scene.LatestTitle -> r.latestTitle?.let { LatestTitleScene(it, m, fonts) }
        Scene.Habits -> HabitsScene(viewingHabits(r), m, fonts)
        Scene.Style -> watchingStyle(r)?.let { StyleScene(it, r, m, fonts) }
        Scene.Finale -> FinaleScene(r, m, fonts, isTv)
    }
}

@Composable
private fun TimeScene(r: WrappedReport, m: WrappedMetrics, fonts: FontFamily) {
    val still = remember(r) { backdropOf(Scene.Time, r) }
    val facts: @Composable () -> Unit = {
        if (r.watchSeconds > 0) {
            Heading("Tijd die je hebt gekeken", m, fonts, m.sp(24f, 3.3f, 58f))
            Stat(durationText(r.watchSeconds), m, fonts, vws = if (m.wide) 9.8f else 14f, min = 48f)
            Body(count(r.activeDays, "kijkdag", "kijkdagen"), m, fonts)
            Spacer(Modifier.height(14.dp))
            Body(
                "Totalen tellen alleen zichtbare, vastgelegde streaming van films en afleveringen; " +
                    "imports en offline kijken tellen niet mee.",
                m, fonts, Modifier.widthIn(max = 420.dp), color = WrMuted, small = true,
            )
            if (r.estimated) Body(WRAPPED_ESTIMATED, m, fonts, color = WrMuted, small = true)
        } else {
            Heading("Geen vastgelegde kijkactiviteit voor dit jaar.", m, fonts)
        }
    }
    when {
        still != null -> Column(Modifier.widthIn(max = 560.dp)) { facts() }
        m.wide -> Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(0.6f)) { facts() }
            FilmReel(Modifier.weight(0.4f).aspectRatio(1f))
        }
        else -> {
            FilmReel(Modifier.align2(0.55f))
            Spacer(Modifier.height(20.dp))
            facts()
        }
    }
}

/** A square of [fraction] of the width, in the middle. */
private fun Modifier.align2(fraction: Float) = fillMaxWidth().layout { measurable, constraints ->
    val side = (constraints.maxWidth * fraction).roundToInt()
    val placeable = measurable.measure(Constraints.fixed(side, side))
    layout(constraints.maxWidth, side) { placeable.place((constraints.maxWidth - side) / 2, 0) }
}

/** The spool that stands in when there is no still to show. */
@Composable
private fun FilmReel(modifier: Modifier) {
    val turn = remember { Animatable(-40f) }
    LaunchedEffect(Unit) { turn.animateTo(-18f, tween(1400, easing = FastOutSlowInEasing)) }
    Canvas(modifier.graphicsLayer { rotationZ = turn.value }) {
        val shape = filmReel(center.x, center.y, size.minDimension / 2 - 4).asComposePath().apply { fillType = PathFillType.EvenOdd }
        drawPath(shape, Brush.linearGradient(0f to WrBlueText, 0.42f to WrNavy, 0.68f to WrNight, 1f to WrRed.copy(alpha = 0.5f)))
        drawPath(
            shape,
            Brush.linearGradient(0f to WrBlueText, 0.38f to WrBlue, 0.72f to WrRed, 1f to WrOrange),
            style = Stroke(width = 4.dp.toPx()),
        )
    }
}

@Composable
private fun OriginsScene(r: WrappedReport, m: WrappedMetrics, fonts: FontFamily) {
    val names = mapOf("plex" to "Plex", "jellyfin" to "Jellyfin", "emby" to "Emby")
    val events = (
        r.imports.map {
            Triple(it.completedOn, "Eerste vastgelegde geschiedenis geïmporteerd uit ${names[it.source] ?: it.source}", null)
        } + listOfNotNull(r.firstWatchedOn?.let { Triple(it, "Eerste vastgelegde stream op DavyFlix", r.originTitle?.title) })
        ).sortedBy { it.first }
    Heading("Waar het begon", m, fonts)
    Spacer(Modifier.height(18.dp))
    events.forEach { (date, label, title) ->
        Row(Modifier.padding(bottom = 14.dp)) {
            Box(Modifier.padding(top = 5.dp).size(14.dp).background(WrOrange, CircleShape))
            Spacer(Modifier.width(m.dp(14f, 2.2f, 34f)))
            Column {
                Body(label, m, fonts)
                Stat(dateText(date), m, fonts, vws = 3.7f, min = 24f)
                title?.let { Body(it, m, fonts, maxLines = 1) }
            }
        }
    }
}

@Composable
private fun FirstTitleScene(item: WrappedTitle, m: WrappedMetrics, fonts: FontFamily) {
    val art: @Composable () -> Unit = {
        Box(Modifier.width(m.dp(150f, 20f, 300f)), contentAlignment = Alignment.Center) {
            // Three bands of color slide in from the edge behind the poster.
            Canvas(Modifier.fillMaxWidth().aspectRatio(2f / 3)) {
                val from = -size.width * 2
                val to = size.width * 0.85f
                listOf(WrBlue, WrRed, WrOrange).forEachIndexed { i, color ->
                    val y = size.height * (0.12f + i * 0.26f)
                    val h = size.height * 0.235f
                    val rise = (to - from) * 0.14f
                    drawPath(
                        Path().apply {
                            moveTo(from, y + rise)
                            lineTo(to, y)
                            lineTo(to, y + h)
                            lineTo(from, y + h + rise)
                            close()
                        },
                        Brush.horizontalGradient(0f to Color.Transparent, 1f to color, startX = from * 0.55f, endX = to),
                    )
                }
            }
            Poster(item, Modifier.fillMaxWidth().rotate(-7f), fonts)
        }
    }
    FeatureRow(m, art) {
        Heading("Eerste titel van het jaar", m, fonts, m.smallHeading())
        TitleStat(item, m, fonts)
        item.day?.let { Body(dateText(it), m, fonts) }
    }
}

@Composable
private fun RewatchScene(item: WrappedTitle, m: WrappedMetrics, fonts: FontFamily) {
    val art: @Composable () -> Unit = {
        Box(Modifier.width(m.dp(150f, 19f, 280f)).padding(6.dp)) {
            listOf(WrBlue to -16f, WrRed to -4f).forEach { (color, angle) ->
                Box(Modifier.fillMaxWidth().aspectRatio(2f / 3).rotate(angle).clip(RoundedCornerShape(8.dp)).background(color))
            }
            Poster(item, Modifier.fillMaxWidth().rotate(9f), fonts)
        }
    }
    FeatureRow(m, art, artFirst = !m.wide) {
        Heading("Vaakst opnieuw bekeken film", m, fonts, m.smallHeading())
        TitleStat(item, m, fonts)
        Spacer(Modifier.height(8.dp))
        Box(Modifier.background(WrLine, CircleShape).padding(horizontal = 16.dp, vertical = 8.dp)) {
            Body(count(item.watches, "afzonderlijke weergave", "afzonderlijke weergaven"), m, fonts)
        }
    }
}

@Composable
private fun FeatureRow(m: WrappedMetrics, art: @Composable () -> Unit, artFirst: Boolean = true, facts: @Composable ColumnScope.() -> Unit) {
    if (!m.wide) {
        Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) { art() }
        Column(content = facts)
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (artFirst) {
            Box(Modifier.weight(0.38f), contentAlignment = Alignment.Center) { art() }
            Spacer(Modifier.width(m.dp(16f, 5f, 80f)))
        }
        Column(Modifier.weight(0.57f), content = facts)
        if (!artFirst) Box(Modifier.weight(0.38f), contentAlignment = Alignment.Center) { art() }
    }
}

@Composable
private fun TitleStat(item: WrappedTitle, m: WrappedMetrics, fonts: FontFamily, align: TextAlign = TextAlign.Start, vws: Float = 7f) {
    Stat(item.title, m, fonts, align = align, vws = vws, min = 34f)
    if (item.year > 0) Body(item.year.toString(), m, fonts, color = WrMuted, align = align)
}

/** Two tickets: the second one is light, and stands to the right on a phone. */
@Composable
private fun ColumnScope.PairScene(
    heading: String,
    first: String?,
    firstTitle: WrappedTitle?,
    second: String?,
    secondTitle: WrappedTitle?,
    m: WrappedMetrics,
    fonts: FontFamily,
    note: String? = null,
) {
    Heading(heading, m, fonts, m.sp(25f, 3.8f, 72f))
    Spacer(Modifier.height(m.dp(18f, 3f, 48f)))
    val tickets: @Composable (Modifier) -> Unit = { secondModifier ->
        first?.let { Ticket(it, firstTitle, WrBlue, Color.White, m, fonts, Modifier) }
        if (first != null && second != null) Spacer(Modifier.size(14.dp))
        second?.let { Ticket(it, secondTitle, WrInk, WrNight, m, fonts, secondModifier) }
    }
    if (m.wide) Row { tickets(Modifier) } else tickets(Modifier.align(Alignment.End))
    note?.let {
        Spacer(Modifier.height(18.dp))
        Body(it, m, fonts, Modifier.widthIn(max = 420.dp), color = WrMuted, small = true)
    }
}

private val TicketShape = GenericShape { size, _ ->
    fillType = PathFillType.EvenOdd
    addRoundRect(androidx.compose.ui.geometry.RoundRect(Rect(Offset.Zero, size), CornerRadius(size.height * 0.1f)))
    val r = size.height * 0.11f
    addOval(Rect(Offset(0f, size.height / 2), r))
    addOval(Rect(Offset(size.width, size.height / 2), r))
}

@Composable
private fun Ticket(
    text: String,
    item: WrappedTitle?,
    color: Color,
    ink: Color,
    m: WrappedMetrics,
    fonts: FontFamily,
    modifier: Modifier,
) {
    Column(modifier) {
        Box(Modifier.clip(TicketShape).background(color).padding(horizontal = m.dp(24f, 3.6f, 64f), vertical = m.dp(16f, 2.4f, 44f))) {
            Text(
                text,
                color = ink,
                fontFamily = fonts,
                fontWeight = FontWeight.ExtraBold,
                fontSize = m.sp(28f, 4.3f, 80f),
                lineHeight = 1.1.em,
                letterSpacing = (-0.045).em,
            )
        }
        if (item?.posterUrl != null) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 14.dp)) {
                Poster(item, Modifier.width(m.dp(48f, 6.5f, 100f)), fonts)
                Spacer(Modifier.width(12.dp))
                Body(item.title, m, fonts, Modifier.widthIn(max = 180.dp), color = WrInk, maxLines = 3)
            }
        }
    }
}

@Composable
private fun TopShowsScene(items: List<WrappedTitle>, m: WrappedMetrics, fonts: FontFamily) {
    Heading("Topseries naar kijktijd", m, fonts, m.smallHeading())
    val most = items.maxOf { it.watchSeconds }
    items.forEachIndexed { i, item ->
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = m.dp(18f, 1.8f, 30f))) {
            Text(
                "${i + 1}",
                modifier = Modifier.width(m.dp(34f, 6f, 90f)),
                color = WrInk,
                fontFamily = fonts,
                fontWeight = FontWeight.ExtraBold,
                fontSize = m.sp(38f, 5.4f, 92f),
            )
            Poster(item, Modifier.width(m.dp(56f, 6.2f, 96f)), fonts)
            Spacer(Modifier.width(m.dp(14f, 2.4f, 36f)))
            Column(Modifier.weight(1f)) {
                TitleLine(item, m, fonts)
                val detail = listOfNotNull(
                    durationText(item.watchSeconds),
                    item.episodes.takeIf { it > 0 }?.let(::episodesText),
                ).joinToString(", ")
                Body(detail, m, fonts, color = WrBlueText)
                Spacer(Modifier.height(6.dp))
                GrowingBar(if (most > 0) (item.watchSeconds / most).toFloat() else 0f)
            }
        }
    }
}

@Composable
private fun TitleLine(item: WrappedTitle, m: WrappedMetrics, fonts: FontFamily) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            item.title,
            modifier = Modifier.weight(1f, fill = false),
            color = WrInk,
            fontFamily = fonts,
            fontWeight = FontWeight.ExtraBold,
            fontSize = m.sp(19f, 3f, 54f),
            letterSpacing = (-0.04).em,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (item.year > 0) {
            Spacer(Modifier.width(8.dp))
            Body(item.year.toString(), m, fonts, color = WrMuted)
        }
    }
}

@Composable
private fun GrowingBar(fraction: Float) {
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    Box(
        Modifier
            .fillMaxWidth(fraction.coerceIn(0.01f, 1f))
            .height(5.dp)
            .graphicsLayer {
                scaleX = grow.value
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
            }
            .clip(CircleShape)
            .background(Brush.horizontalGradient(listOf(WrBlue, WrBlueText))),
    )
}

@Composable
private fun ColumnScope.TopMoviesScene(items: List<WrappedTitle>, m: WrappedMetrics, fonts: FontFamily) {
    Box(Modifier.align(Alignment.CenterHorizontally)) {
        Heading("Topfilms naar kijktijd", m, fonts, m.smallHeading(), TextAlign.Center)
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(m.dp(12f, 5f, 80f), Alignment.CenterHorizontally),
        modifier = Modifier.fillMaxWidth().padding(top = m.dp(18f, 2f, 36f)),
    ) {
        items.forEachIndexed { i, item ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = if (m.wide) Modifier.width(m.dp(130f, 20f, 300f)) else Modifier.weight(1f),
            ) {
                Box {
                    Poster(item, Modifier.fillMaxWidth(if (m.wide) 0.78f else 1f).padding(start = 8.dp), fonts)
                    Text(
                        "${i + 1}",
                        modifier = Modifier.align(Alignment.BottomStart),
                        color = WrInk,
                        fontFamily = fonts,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = m.sp(44f, 7f, 120f),
                        lineHeight = 1.em,
                        style = TextStyle(shadow = androidx.compose.ui.graphics.Shadow(WrNight, blurRadius = 18f)),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Body(item.title, m, fonts, color = WrInk, align = TextAlign.Center, maxLines = 2)
                if (item.year > 0) Body(item.year.toString(), m, fonts, color = WrMuted, small = true)
                Body(durationText(item.watchSeconds), m, fonts, color = WrBlueText, small = true)
            }
        }
    }
}

@Composable
private fun EpisodeRunScene(item: WrappedTitle, m: WrappedMetrics, fonts: FontFamily) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Heading("Meeste verschillende afleveringen van één serie op één dag", m, fonts, m.smallHeading(), TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth()) {
            FilmStrip(Modifier.fillMaxWidth().height(m.dp(96f, 13f, 200f)).rotate(-3f), frames = 11, filled = 0)
            Poster(item, Modifier.width(m.dp(120f, 13.5f, 200f)), fonts)
        }
        Spacer(Modifier.height(10.dp))
        Stat(episodesText(item.episodes), m, fonts, vws = 5.6f, min = 34f, color = WrBlueText, align = TextAlign.Center)
        Body(listOfNotNull(item.title, item.year.takeIf { it > 0 }?.toString()).joinToString(" · "), m, fonts, color = WrInk, align = TextAlign.Center)
        item.day?.let { Body(dateText(it), m, fonts, color = WrMuted, align = TextAlign.Center) }
    }
}

/** A strip of film; the first [filled] frames alternate in blue. */
@Composable
private fun FilmStrip(modifier: Modifier, frames: Int, filled: Int) {
    Canvas(modifier) {
        val step = size.width / frames
        val hole = size.height * 0.05f
        repeat(frames) { i ->
            drawRect(
                if (i < filled && i % 2 == 1) WrBlue else WrInk.copy(alpha = 0.18f),
                Offset(i * step + step * 0.04f, size.height * 0.16f),
                Size(step * 0.92f, size.height * 0.68f),
            )
        }
        var x = 0f
        while (x < size.width) {
            drawRect(WrBlueText.copy(alpha = if (filled > 0) 1f else 0.35f), Offset(x, 0f), Size(hole * 2, hole))
            drawRect(WrBlueText.copy(alpha = if (filled > 0) 1f else 0.35f), Offset(x, size.height - hole), Size(hole * 2, hole))
            x += hole * 3.2f
        }
    }
}

@Composable
private fun ActorScene(r: WrappedReport, m: WrappedMetrics, fonts: FontFamily) {
    val facts: @Composable ColumnScope.() -> Unit = {
        Heading("Het vaakst op je scherm", m, fonts, m.smallHeading())
        Stat(r.actor.orEmpty(), m, fonts, vws = 6f)
        Body("Te zien in ${count(r.actorTitles, "titel", "titels")} die je hebt gekeken", m, fonts)
        Row(horizontalArrangement = Arrangement.spacedBy(m.dp(10f, 1.6f, 30f)), modifier = Modifier.padding(top = 18.dp)) {
            r.actorWorks.forEach { work ->
                Column(Modifier.width(m.dp(78f, 10f, 150f))) {
                    Poster(work, Modifier.fillMaxWidth(), fonts)
                    Spacer(Modifier.height(6.dp))
                    // One long word gets an ellipsis instead of breaking mid-word.
                    Body(work.title, m, fonts, small = true, maxLines = if (' ' in work.title) 2 else 1)
                }
            }
        }
    }
    val photo = r.actorPhotoUrl
    if (photo == null) {
        Column(content = facts)
    } else {
        val face = WrappedTitle(r.actor.orEmpty(), "person", 0, photo, null, 0.0, 0, null, 0, 0)
        FeatureRow(m, art = { Poster(face, Modifier.width(m.dp(150f, 22f, 340f)), fonts) }, facts = facts)
    }
}

@Composable
private fun StreakScene(r: WrappedReport, m: WrappedMetrics, fonts: FontFamily) {
    Heading("Langste kijkreeks", m, fonts, m.smallHeading())
    Stat(count(r.longestStreak, "dag op rij", "dagen op rij"), m, fonts)
    r.streakStart?.let {
        Body("${dateText(it)} – ${dateText(it.plusDays(r.longestStreak - 1L))}", m, fonts)
    }
    val frames = r.longestStreak.coerceAtMost(14)
    FilmStrip(
        Modifier.fillMaxWidth().padding(vertical = 18.dp).height(m.dp(48f, 8f, 120f)).rotate(-1.5f),
        frames = frames, filled = frames,
    )
    r.streakTitle?.let { Body("Het meest gekeken in die dagen: ${it.title}", m, fonts) }
    r.usualHour?.let { Body("Je begon meestal om %02d:00 met kijken.".format(it), m, fonts) }
}

@Composable
private fun RhythmScene(r: WrappedReport, m: WrappedMetrics, fonts: FontFamily, isTv: Boolean) {
    val most = r.months.max()
    val peak = r.months.indexOf(most)
    var selected by remember(r) { mutableIntStateOf(peak) }
    val winner = r.monthlyWinners.firstOrNull { it.month == selected + 1 }
    if (r.monthlyWinners.isEmpty()) {
        Heading("Jouw jaar, maand voor maand", m, fonts, m.sp(25f, 3.8f, 72f))
    } else {
        Heading("Meest bekeken per maand", m, fonts, m.sp(25f, 3.8f, 72f))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 14.dp).heightIn(min = m.dp(120f, 14f, 220f)),
        ) {
            winner?.let {
                Poster(it, Modifier.width(m.dp(80f, 9f, 140f)).rotate(-4f), fonts)
                Spacer(Modifier.width(m.dp(18f, 3f, 48f)))
            }
            Column {
                Body("${durationText(r.months[selected])} in totaal in ${monthName(selected)}", m, fonts)
                winner?.let {
                    Stat(it.title, m, fonts, vws = 4f, min = 24f)
                    if (it.watchSeconds > 0) Body("${durationText(it.watchSeconds)} aan deze titel besteed", m, fonts, color = WrMuted)
                }
            }
        }
    }
    val rise = remember { Animatable(0f) }
    LaunchedEffect(Unit) { rise.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    Row(
        horizontalArrangement = Arrangement.spacedBy(m.dp(4f, 1f, 18f)),
        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp).height(m.dp(150f, 19f, 320f)),
    ) {
        r.months.forEachIndexed { i, seconds ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .semantics(mergeDescendants = true) { contentDescription = "${monthName(i)}, ${durationText(seconds)}" }
                    // The website picks a month too; on the TV the busiest one stays.
                    .then(
                        if (!isTv && seconds > 0 && r.monthlyWinners.isNotEmpty()) {
                            Modifier.clickable { selected = i }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(if (most > 0) (seconds / most).toFloat().coerceAtLeast(0.02f) else 0.02f)
                            .graphicsLayer {
                                scaleY = rise.value
                                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
                            }
                            .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                            .background(if (i == selected) WrInk else WrBlueText.copy(alpha = 0.72f)),
                    )
                }
                Body(monthName(i).take(1).uppercase(), m, fonts, Modifier.padding(top = 6.dp), color = WrInk, small = true)
            }
        }
    }
    if (r.monthlyWinners.isEmpty() && most > 0) Body(peakMonthText(r.months), m, fonts, color = WrBlueText)
    val busiest = r.busiestDay
    if (busiest != null && r.busiestDaySeconds > 0) {
        Body(
            "De drukste dag was ${dateText(busiest)}, met ${durationText(r.busiestDaySeconds)} kijktijd.",
            m, fonts, color = WrBlueText,
        )
    }
}

@Composable
private fun LatestTitleScene(item: WrappedTitle, m: WrappedMetrics, fonts: FontFamily) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Box(contentAlignment = Alignment.Center) {
            // Rings like the leader at the end of a reel.
            Canvas(Modifier.size(m.dp(240f, 26f, 380f), m.dp(230f, 22f, 330f))) {
                repeat(7) { drawCircle(WrLine, size.height * (0.3f + it * 0.045f), style = Stroke(1.dp.toPx())) }
            }
            Poster(item, Modifier.width(m.dp(140f, 13.5f, 210f)).rotate(-4f), fonts)
        }
        Heading("Laatste titel van het jaar", m, fonts, m.smallHeading(), TextAlign.Center)
        TitleStat(item, m, fonts, TextAlign.Center, vws = 5.4f)
        item.day?.let { Body(dateText(it), m, fonts) }
    }
}

@Composable
private fun HabitsScene(habits: List<Habit>, m: WrappedMetrics, fonts: FontFamily) {
    Heading("Je gewoontes dit jaar", m, fonts, m.sp(25f, 3.8f, 72f))
    Spacer(Modifier.height(14.dp))
    val card: @Composable (Habit, Modifier) -> Unit = { habit, modifier ->
        Row(
            modifier
                .clip(RoundedCornerShape(12.dp))
                .background(WrNight.copy(alpha = 0.5f))
                .border(1.dp, WrLine, RoundedCornerShape(12.dp))
                .padding(m.dp(12f, 1.5f, 24f)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (habit.item?.posterUrl != null) {
                Poster(habit.item, Modifier.width(m.dp(64f, 8f, 120f)), fonts)
                Spacer(Modifier.width(14.dp))
            }
            Column {
                Body(habit.label, m, fonts, color = WrBlueText, small = true)
                habit.figure?.let { Stat(it, m, fonts, vws = 3.6f, min = 24f) }
                Body(habit.line, m, fonts, small = m.wide)
            }
        }
    }
    habits.chunked(if (m.wide) 2 else 1).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 12.dp)) {
            row.forEach { card(it, Modifier.weight(1f)) }
            if (m.wide && row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun StyleScene(style: WatchingStyle, r: WrappedReport, m: WrappedMetrics, fonts: FontFamily) {
    val posters = remember(r) { r.wallTitles() }
    val wall: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.rotate(6f)) {
            posters.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { Poster(it, Modifier.width(m.dp(84f, 9.5f, 150f)), fonts) }
                }
            }
        }
    }
    val facts: @Composable ColumnScope.() -> Unit = {
        Heading("Je kijkstijl", m, fonts, m.smallHeading())
        Stat(style.label, m, fonts, vws = 7.5f)
        Body(styleProof(style, r), m, fonts, color = WrInk)
        Spacer(Modifier.height(8.dp))
        Body(style.tease, m, fonts, color = WrMuted)
    }
    if (posters.size >= 3) FeatureRow(m, wall, artFirst = !m.wide, facts = facts) else Column(content = facts)
}

@Composable
private fun FinaleScene(r: WrappedReport, m: WrappedMetrics, fonts: FontFamily, isTv: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val card by produceState<Bitmap?>(null, r, m.wide) {
        value = withContext(Dispatchers.Default) { renderWrappedCard(context, r, portrait = !m.wide) }
    }
    val bitmap = card
    val ratio = if (m.wide) 2000f / 1125 else 1080f / 1350

    fun export(failure: String, action: suspend (Bitmap) -> Unit) {
        val ready = bitmap ?: return
        scope.launch {
            try {
                action(ready)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(context, failure, Toast.LENGTH_LONG).show()
            }
        }
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        val size = if (m.wide) Modifier.width(m.dp(300f, 62f, 900f)) else Modifier.fillMaxWidth(0.86f)
        Box(size.aspectRatio(ratio), contentAlignment = Alignment.Center) {
            if (bitmap == null) {
                CircularProgressIndicator(color = WrBlueText)
            } else {
                Image(
                    remember(bitmap) { bitmap.asImageBitmap() },
                    contentDescription = "$WRAPPED_NAME ${r.year}, ${durationText(r.watchSeconds)}",
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Heading("Terugblik op het jaar", m, fonts, m.sp(20f, 2.2f, 36f), TextAlign.Center)
        if (isTv) {
            Body("Bewaar of deel deze afbeelding vanuit de telefoon-app of de website.", m, fonts, color = WrMuted, align = TextAlign.Center, small = true)
            return@Column
        }
        Body(
            if (watchingStyle(r) != null) {
                "Bevat alleen het jaar, totalen, een maandgrafiek en je kijkstijl. Profielnamen, titels en kijkdatums staan er niet in."
            } else {
                "Bevat alleen het jaar en de totalen, zonder profielnamen, titels of kijkdatums."
            },
            m, fonts, Modifier.widthIn(max = 460.dp), color = WrMuted, align = TextAlign.Center, small = true,
        )
        if (bitmap == null) return@Column
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (canSaveWrappedCard) {
                PillButton("PNG opslaan", fonts, primary = true, icon = Icons.Filled.Download) {
                    export("Kan de samenvattingsafbeelding niet opslaan.") {
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                            withContext(Dispatchers.IO) { saveWrappedCard(context, it, r.year) }
                            Toast.makeText(context, "Opgeslagen in Afbeeldingen, map DavyFlix.", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            PillButton("Delen", fonts, primary = !canSaveWrappedCard, icon = Icons.Filled.Share) {
                export("Kan de samenvattingsafbeelding niet delen.") {
                    context.startActivity(withContext(Dispatchers.IO) { shareWrappedCard(context, it, r.year) })
                }
            }
        }
    }
}

@Composable
private fun Poster(item: WrappedTitle, modifier: Modifier, fonts: FontFamily) {
    var failed by remember(item.posterUrl) { mutableStateOf(false) }
    Box(
        modifier.aspectRatio(2f / 3).clip(RoundedCornerShape(8.dp)).background(WrNavy),
        contentAlignment = Alignment.Center,
    ) {
        if (item.posterUrl == null || failed) {
            Icon(Icons.Filled.Movie, contentDescription = null, tint = WrMuted, modifier = Modifier.size(28.dp))
        } else {
            AsyncImage(
                model = item.posterUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onError = { failed = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
