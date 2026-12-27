package eu.dragowing.davyflix.tour

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import eu.dragowing.davyflix.theme.DavyFlixThemeState
import org.siloserver.silo.model.onboarding.OnboardingStep

/** Start reading the next page this many posters before the end. */
private const val LOAD_AHEAD = 18
private const val FOCUS_ATTEMPTS = 30

private fun illustrationFor(key: String?): ImageVector = when (key) {
    "watchlist" -> Icons.Filled.Favorite
    "watch-together" -> Icons.Filled.Groups
    "audiobooks" -> Icons.Filled.Headphones
    "requests" -> Icons.Filled.PlaylistAdd
    "calendar" -> Icons.Filled.CalendarMonth
    else -> Icons.Filled.AutoAwesome
}

/** One tour step. The remote stays on the main button from step to step. */
@Composable
internal fun TourStepScreen(
    steps: List<OnboardingStep>,
    index: Int,
    isTv: Boolean,
    labels: TourLabels,
    onNext: () -> Unit,
    onBack: () -> Unit,
    onSkip: () -> Unit,
) {
    val palette = DavyFlixThemeState.palette
    val primary = remember { FocusRequester() }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = if (isTv) 96.dp else 24.dp, vertical = if (isTv) 48.dp else 24.dp),
    ) {
        AnimatedContent(
            targetState = index,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            label = "tourStep",
        ) { shown ->
            val step = steps[shown]
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                Box(
                    Modifier
                        .size(if (isTv) 88.dp else 64.dp)
                        .background(palette.accent.copy(alpha = 0.16f), RoundedCornerShape(24.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        illustrationFor(step.illustration),
                        contentDescription = null,
                        tint = palette.accentStrong,
                        modifier = Modifier.size(if (isTv) 44.dp else 32.dp),
                    )
                }
                Spacer(Modifier.height(28.dp))
                Text(
                    step.title.orEmpty(),
                    color = TourText,
                    fontSize = if (isTv) 40.sp else 28.sp,
                    lineHeight = if (isTv) 48.sp else 36.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    step.body.orEmpty(),
                    color = TourTextSecondary,
                    fontSize = if (isTv) 21.sp else 16.sp,
                    lineHeight = if (isTv) 31.sp else 25.sp,
                    modifier = Modifier.widthIn(max = 720.dp),
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(bottom = 20.dp),
        ) {
            steps.indices.forEach { i ->
                Box(
                    Modifier
                        .height(6.dp)
                        .width(if (i == index) 20.dp else 6.dp)
                        .background(if (i == index) palette.accent else Color.White.copy(alpha = 0.22f), CircleShape),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val step = steps[index]
            TourButton(
                label = when {
                    step.kind == DavyFlixTour.KIND_HANDOFF -> labels.pickTitles
                    index == steps.lastIndex -> labels.done
                    index == 0 -> labels.showMe
                    else -> labels.next
                },
                primary = true,
                isTv = isTv,
                onClick = onNext,
                modifier = Modifier.focusRequester(primary),
            )
            if (index > 0) TourButton(labels.back, primary = false, isTv = isTv, onClick = onBack)
            if (step.kind != DavyFlixTour.KIND_HANDOFF) {
                TourButton(labels.skipTour, primary = false, isTv = isTv, onClick = onSkip)
            }
        }
    }
    if (isTv) LaunchedEffect(index) { runCatching { primary.requestFocus() } }
}

/** The picker: on TV the buttons stay left of the posters, on the phone below them. */
@Composable
internal fun TastePickerScreen(
    picker: TastePicker,
    isTv: Boolean,
    labels: TourLabels,
    dismissible: Boolean,
    onLoadMore: () -> Unit,
    onDone: () -> Unit,
    onClose: () -> Unit,
) {
    val firstCard = remember { FocusRequester() }
    val action = remember { FocusRequester() }
    val hasItems = picker.items.isNotEmpty()

    if (isTv) {
        Row(Modifier.fillMaxSize().padding(start = 48.dp, top = 36.dp)) {
            Column(Modifier.width(260.dp).fillMaxHeight().padding(bottom = 36.dp)) {
                PickerHeader(isTv, labels)
                Spacer(Modifier.weight(1f))
                PickerStatus(picker, labels)
                Spacer(Modifier.height(14.dp))
                PickerActions(picker, isTv, labels, dismissible, onLoadMore, onDone, onClose, Modifier.focusRequester(action))
            }
            Spacer(Modifier.width(28.dp))
            PosterGrid(picker, isTv, labels, onLoadMore, firstCard, Modifier.weight(1f))
        }
        LaunchedEffect(hasItems) {
            // The grid places its first poster a frame or more after this effect starts.
            repeat(FOCUS_ATTEMPTS) {
                withFrameNanos { }
                val target = if (hasItems) firstCard else action
                if (runCatching { target.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            }
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp)) { PickerHeader(isTv, labels) }
            PosterGrid(picker, isTv, labels, onLoadMore, firstCard, Modifier.weight(1f))
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(DavyFlixThemeState.palette.surfaceElevated)
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            ) {
                PickerStatus(picker, labels)
                Spacer(Modifier.height(10.dp))
                PickerActions(picker, isTv, labels, dismissible, onLoadMore, onDone, onClose, Modifier)
            }
        }
    }
}

@Composable
private fun PickerHeader(isTv: Boolean, labels: TourLabels) {
    Column {
        Text(
            labels.tasteTitle,
            color = TourText,
            fontSize = if (isTv) 32.sp else 26.sp,
            lineHeight = if (isTv) 38.sp else 32.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        Text(labels.tasteBody, color = TourTextSecondary, fontSize = 16.sp, lineHeight = 23.sp)
    }
}

@Composable
private fun PickerStatus(picker: TastePicker, labels: TourLabels) {
    val failed = picker.saveFailed || (picker.loadFailed && picker.items.isEmpty())
    Text(
        when {
            picker.saving -> labels.saving
            picker.saveFailed -> labels.saveFailed
            picker.loadFailed && picker.items.isEmpty() -> labels.loadFailed
            else -> labels.status(picker.picked.size, picker.remaining)
        },
        color = if (failed) Color(0xFFFF8A80) else DavyFlixThemeState.palette.accentStrong,
        fontSize = 17.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun PickerActions(
    picker: TastePicker,
    isTv: Boolean,
    labels: TourLabels,
    dismissible: Boolean,
    onLoadMore: () -> Unit,
    onDone: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier,
) {
    val stuck = picker.loadFailed && picker.items.isEmpty()
    val width = Modifier.fillMaxWidth()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (stuck) {
            TourButton(labels.retry, primary = true, isTv = isTv, onClick = onLoadMore, modifier = modifier.then(width))
        } else {
            TourButton(
                labels.done,
                primary = true,
                isTv = isTv,
                enabled = picker.canSave,
                onClick = onDone,
                modifier = modifier.then(width),
            )
        }
        if (dismissible) {
            TourButton(labels.close, primary = false, isTv = isTv, onClick = onClose, modifier = width)
        } else if (picker.loadFailed || picker.saveFailed) {
            TourButton(labels.later, primary = false, isTv = isTv, onClick = onClose, modifier = width)
        }
    }
}

@Composable
private fun PosterGrid(
    picker: TastePicker,
    isTv: Boolean,
    labels: TourLabels,
    onLoadMore: () -> Unit,
    firstCard: FocusRequester,
    modifier: Modifier,
) {
    val grid = rememberLazyGridState()
    val nearEnd by remember {
        derivedStateOf {
            val last = grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            picker.items.isNotEmpty() && last >= picker.items.size - LOAD_AHEAD
        }
    }
    LaunchedEffect(nearEnd, picker.items.size) { if (nearEnd) onLoadMore() }

    val gap = if (isTv) 18.dp else 10.dp
    LazyVerticalGrid(
        columns = if (isTv) GridCells.Fixed(5) else GridCells.Adaptive(minSize = 100.dp),
        state = grid,
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalArrangement = Arrangement.spacedBy(gap),
        contentPadding = if (isTv) {
            PaddingValues(start = 12.dp, end = 48.dp, top = 12.dp, bottom = 48.dp)
        } else {
            PaddingValues(horizontal = 20.dp, vertical = 12.dp)
        },
        modifier = modifier.fillMaxHeight().focusGroup(),
    ) {
        itemsIndexed(picker.items, key = { _, item -> item.id }) { index, item ->
            PosterCard(
                item = item,
                picked = picker.isPicked(item.id),
                isTv = isTv,
                onClick = { picker.toggle(item.id) },
                modifier = if (index == 0) Modifier.focusRequester(firstCard) else Modifier,
            )
        }
        if (picker.loading) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        } else if (picker.items.isEmpty() && !picker.loadFailed) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(labels.empty, color = TourTextSecondary, fontSize = 16.sp, modifier = Modifier.padding(24.dp))
            }
        }
    }
}

@Composable
private fun PosterCard(item: TasteItem, picked: Boolean, isTv: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val palette = DavyFlixThemeState.palette
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "posterScale")
    val shape = RoundedCornerShape(12.dp)
    Column(modifier = Modifier.scale(scale)) {
        Surface(
            onClick = onClick,
            interactionSource = interaction,
            shape = shape,
            color = palette.surfaceElevated,
            border = when {
                focused -> BorderStroke(3.dp, Color.White)
                picked -> BorderStroke(3.dp, palette.accent)
                else -> null
            },
            modifier = modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .semantics {
                    selected = picked
                    contentDescription = item.title
                },
        ) {
            Box(Modifier.fillMaxSize()) {
                Text(
                    item.title,
                    color = TourTextSecondary,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).padding(8.dp),
                )
                AsyncImage(
                    model = item.posterUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                if (picked) {
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(if (isTv) 32.dp else 26.dp)
                            .clip(CircleShape)
                            .background(palette.accent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.Check, contentDescription = null, tint = palette.onAccent, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        Text(
            item.title,
            color = if (focused || picked) TourText else TourTextSecondary,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun TourButton(
    label: String,
    primary: Boolean,
    isTv: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val palette = DavyFlixThemeState.palette
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val container = when {
        focused && enabled -> Color.White
        primary && enabled -> palette.accent
        else -> Color.White.copy(alpha = 0.10f)
    }
    val content = when {
        focused && enabled -> Color(0xFF101010)
        primary && enabled -> palette.onAccent
        enabled -> TourText
        else -> TourText.copy(alpha = 0.45f)
    }
    // A disabled button keeps its focus stop, so the remote never loses its place.
    Surface(
        onClick = { if (enabled) onClick() },
        interactionSource = interaction,
        shape = RoundedCornerShape(50),
        color = container,
        contentColor = content,
        border = if (focused && !enabled) BorderStroke(2.dp, Color.White.copy(alpha = 0.6f)) else null,
        modifier = modifier,
    ) {
        Text(
            label,
            fontSize = if (isTv) 18.sp else 16.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp),
        )
    }
}
