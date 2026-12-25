package eu.dragowing.davyflix.control

import org.siloserver.silo.android.ui.components.TopBarGlassButton
import org.siloserver.silo.android.ui.components.SiloGlassCapsule
import org.siloserver.silo.android.ui.components.LocalGlassBackdrop
import org.siloserver.silo.android.ui.components.GlassBackdrop
import dev.chrisbanes.haze.rememberHazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.HazeState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import android.app.Dialog
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import org.siloserver.silo.android.cast.SiloCastArtwork
import org.siloserver.silo.android.ui.components.LeftToRight
import org.siloserver.silo.android.ui.components.SeekIntervalIcon
import org.siloserver.silo.android.ui.components.SiloDropdownMenu
import org.siloserver.silo.android.ui.components.SiloMenuItem
import org.siloserver.silo.android.ui.components.rememberVideoSeekIntervals
import org.siloserver.silo.android.ui.screens.cast.rememberSiloCastArtwork
import org.siloserver.silo.android.ui.screens.detail.DetailPageSurface
import org.siloserver.silo.android.ui.screens.player.formatPlaybackSpeed
import org.siloserver.silo.android.ui.util.formatClockTime
import org.siloserver.silo.common.R as CommonR
import org.siloserver.silo.common.i18n.stringResourceWithNames
import org.siloserver.silo.common.i18n.text
import org.siloserver.silo.common.remote.RemoteDevices
import org.siloserver.silo.common.remote.rememberPosition
import org.siloserver.silo.common.remote.text
import org.siloserver.silo.common.ui.components.RoomsIcon
import org.siloserver.silo.common.ui.components.ThumbhashImage
import org.siloserver.silo.model.settings.SeekIntervalPair
import org.siloserver.silo.network.apiv2.RemoteDevice
import org.siloserver.silo.network.apiv2.RemoteTuneControls
import org.siloserver.silo.network.apiv2.RemoteTuning

private val Paper = Color(0xFFF2F2F5)
private val Quiet = Paper.copy(alpha = 0.62f)
private val Problem = Color(0xFFFF6961)
private val Chip = Color.White.copy(alpha = 0.10f)

/** The artwork behind the remote, for the glass of its buttons. */
private val LocalGlass = staticCompositionLocalOf<HazeState?> { null }

/** How long a playback may be away, such as between two streams, before its remote closes. */
private const val AWAY_MS = 6_000L

/** At most this often a sliding volume goes to the server. */
private const val VOLUME_MS = 250L

/** How long a choice shows as made while the player has yet to say so. */
private const val WISH_MS = 6_000L

/**
 * DavyFlix Control: the full-screen remote for whatever plays on another screen of this profile.
 * It works through the server, so also for a TV on another network. Closing it changes nothing there.
 */
object DavyFlixRemote {
    internal val device = MutableStateFlow<String?>(null)

    /** Opens the remote for the screen that plays [session]. False when nothing there can be controlled. */
    fun open(devices: RemoteDevices, session: String?): Boolean {
        val roster = devices.state.value.roster ?: return false
        val source = roster.controlSources(session).firstOrNull() ?: return false
        device.value = source.id
        return true
    }

    fun close() { device.value = null }
}

/** Above every page of the app, like the rooms picker. */
@Composable
fun DavyFlixRemoteHost(devices: RemoteDevices) {
    val id by DavyFlixRemote.device.collectAsState()
    if (id == null) return
    val state by devices.state.collectAsState()
    val current = state.roster?.let { roster -> roster.devices.find { it.id == id && it.sessionId != null }?.let { roster.leaderOf(it) ?: it } }
    // A quality change or the next episode starts another stream, so the last picture stays for a moment.
    var shown by remember(id) { mutableStateOf(current) }
    if (current != null) shown = current
    LaunchedEffect(id, current == null) {
        if (current != null) return@LaunchedEffect
        delay(AWAY_MS)
        DavyFlixRemote.close()
    }
    // This device's own player needs the screen.
    LaunchedEffect(state.starting != null) { if (state.starting != null) DavyFlixRemote.close() }
    val source = shown ?: return
    androidx.compose.ui.window.Dialog(
        onDismissRequest = DavyFlixRemote::close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        VolumeKeys(devices, source)
        RemotePage(devices, source, away = current == null)
    }
}

/** The phone's volume keys work the TV while its remote is open. */
@Composable
private fun VolumeKeys(devices: RemoteDevices, source: RemoteDevice) {
    val latest by rememberUpdatedState(source)
    val view = LocalView.current
    DisposableEffect(view, devices) {
        val window = (view as? DialogWindowProvider)?.window ?: (view.parent as? DialogWindowProvider)?.window
        val dialog = window?.callback as? Dialog
        var wanted: Int? = null
        var at = 0L
        dialog?.setOnKeyListener { _, keyCode, event ->
            val step = when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> 5
                KeyEvent.KEYCODE_VOLUME_DOWN -> -5
                else -> return@setOnKeyListener false
            }
            val volume = latest.controls?.volume ?: return@setOnKeyListener false
            if (event.action == KeyEvent.ACTION_DOWN) {
                // A second press counts on from the first, which the TV may not have taken yet.
                val from = wanted?.takeIf { event.eventTime - at < 2_000 } ?: volume
                val next = (from + step).coerceIn(0, 100)
                wanted = next
                at = event.eventTime
                devices.tune(latest, RemoteTuning(volume = next))
            }
            true
        }
        onDispose { dialog?.setOnKeyListener(null) }
    }
}

@Composable
private fun RemotePage(devices: RemoteDevices, source: RemoteDevice, away: Boolean) {
    val artwork = rememberSiloCastArtwork(source.contentId)
    val state by devices.state.collectAsState()
    val screens = state.roster?.devices.orEmpty()
        .filter { it.id == source.id || source.groupId != null && it.groupId == source.groupId }
        .sortedByDescending { it.id == source.id }.ifEmpty { listOf(source) }
    // Its buttons show the artwork, and its menus the whole remote.
    val glass = rememberHazeState()
    val page = rememberHazeState()
    val window = LocalView.current.rootView
    Box(Modifier.fillMaxSize().hazeSource(page)) {
        Box(Modifier.fillMaxSize().hazeSource(glass)) {
            DetailPageSurface(
                backdropUrl = artwork.backdropUrl ?: artwork.posterUrl,
                backdropThumbhash = if (artwork.backdropUrl != null) artwork.backdropThumbhash else artwork.posterThumbhash,
                tint = Color(0xFF101115),
            ) { Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f))) }
        }
        CompositionLocalProvider(
            LocalGlass provides glass,
            LocalGlassBackdrop provides remember(page, window) { GlassBackdrop(page, window) },
            LocalContentColor provides Paper,
        ) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val wide = maxWidth >= 600.dp && maxWidth > maxHeight
            val poster: Dp = if (wide) minOf(maxHeight * 0.6f, 380.dp) else minOf(maxHeight * 0.34f, 340.dp)
            Column(Modifier.fillMaxSize()) {
                TopBar(devices, source, screens)
                if (wide) {
                    Row(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 24.dp), Arrangement.spacedBy(32.dp), Alignment.CenterVertically) {
                        Column(
                            Modifier.weight(0.4f).fillMaxHeight().verticalScroll(rememberScrollState()),
                            Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
                        ) {
                            Poster(artwork, poster)
                            Titles(artwork)
                        }
                        Column(
                            Modifier.weight(0.6f).fillMaxHeight().verticalScroll(rememberScrollState()),
                            Arrangement.spacedBy(18.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
                        ) { Controls(devices, source, screens, artwork, away) }
                    }
                } else {
                    Column(
                        Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp),
                        Arrangement.spacedBy(18.dp), Alignment.CenterHorizontally,
                    ) {
                        Poster(artwork, poster)
                        Titles(artwork)
                        Controls(devices, source, screens, artwork, away)
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun TopBar(devices: RemoteDevices, source: RemoteDevice, screens: List<RemoteDevice>) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        TopBarGlassButton(LocalGlass.current, DavyFlixRemote::close) {
            Icon(Icons.Filled.KeyboardArrowDown, stringResource(CommonR.string.cast_remote_minimize), Modifier.size(28.dp), tint = Paper)
        }
        val where = if (screens.size > 2) "${source.name} +${screens.size - 1}" else screens.joinToString(" + ") { it.name }
        Text(
            stringResourceWithNames(CommonR.string.cast_playingOn, where), Modifier.weight(1f).padding(horizontal = 8.dp),
            color = Quiet, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelLarge,
        )
        TopBarGlassButton(LocalGlass.current, { devices.openPicker(source.sessionId) }) {
            Icon(RoomsIcon, stringResource(CommonR.string.remote_devices_title), Modifier.size(24.dp), tint = Paper)
        }
    }
}

@Composable
private fun Poster(artwork: SiloCastArtwork, height: Dp) {
    Box(
        Modifier.height(height).aspectRatio(2f / 3f, matchHeightConstraintsFirst = true).clip(RoundedCornerShape(16.dp)).background(Chip),
        contentAlignment = Alignment.Center,
    ) {
        if (artwork.posterUrl == null && artwork.posterThumbhash == null) Icon(Icons.Outlined.Movie, null, tint = Quiet)
        else ThumbhashImage(artwork.posterUrl, artwork.posterThumbhash, contentDescription = null, Modifier.fillMaxSize(), ContentScale.Crop)
    }
}

@Composable
private fun Titles(artwork: SiloCastArtwork) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
        Text(
            artwork.heading ?: artwork.title.orEmpty(), color = Paper, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
            maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge,
        )
        listOfNotNull(artwork.episodeCode?.text(), artwork.episodeTitle).joinToString(" · ").takeIf { it.isNotEmpty() }?.let {
            Text(
                it, color = Quiet, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun Controls(devices: RemoteDevices, source: RemoteDevice, screens: List<RemoteDevice>, artwork: SiloCastArtwork, away: Boolean) {
    val state by devices.state.collectAsState()
    // Everything stays in its place while the TV changes streams. It only takes no taps.
    Column(
        Modifier.fillMaxWidth().widthIn(max = 560.dp).alpha(if (away) 0.4f else 1f),
        Arrangement.spacedBy(18.dp), Alignment.CenterHorizontally,
    ) {
        state.failure?.let {
            Text(
                it.text(), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Problem, textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelLarge,
            )
        }
        val duration = devices.durationHere(source) ?: source.controls?.duration ?: artwork.durations[source.fileId] ?: 0.0
        key(source.contentId, source.fileId) { Scrubber(devices, source, duration, enabled = !away) }
        Transport(devices, source, paused = state.isPaused(source), enabled = !away)
        screens.forEach { screen -> key(screen.id) { Volume(devices, screen, named = screens.size > 1, enabled = !away) } }
        Choices(devices, source, grouped = screens.size > 1, enabled = !away)
        Box {
        SiloGlassCapsule(LocalGlass.current, Modifier.matchParentSize())
        Row(
            Modifier.clip(CircleShape).clickable(enabled = !away, role = Role.Button) {
                devices.control(source)
                devices.stopEverywhere()
                DavyFlixRemote.close()
            }.heightIn(min = 48.dp).padding(horizontal = 20.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Stop, null, Modifier.size(20.dp), tint = Problem)
            Text(
                stringResource(if (screens.size > 1) CommonR.string.remote_devices_stopAll else CommonR.string.cast_remote_stopPlayback),
                color = Paper, style = MaterialTheme.typography.labelLarge,
            )
        }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Scrubber(devices: RemoteDevices, source: RemoteDevice, duration: Double, enabled: Boolean) {
    val position = devices.rememberPosition(source)
    var preview by remember { mutableStateOf<Float?>(null) }
    val live = (preview?.toDouble() ?: position()).let { if (duration > 0) it.coerceIn(0.0, duration) else it.coerceAtLeast(0.0) }
    val label = stringResource(CommonR.string.player_progress_position)
    val spoken = stringResource(CommonR.string.player_progress_positionState, formatClockTime(live), formatClockTime(duration))
    LeftToRight {
        Column(Modifier.fillMaxWidth()) {
            Slider(
                value = if (duration > 0) live.toFloat() else 0f,
                onValueChange = { preview = it },
                onValueChangeFinished = {
                    preview?.let { devices.seek(source, it.toDouble()) }
                    preview = null
                },
                enabled = enabled && duration > 0,
                valueRange = 0f..duration.coerceAtLeast(1.0).toFloat(),
                colors = sliderColors(),
                modifier = Modifier.fillMaxWidth().semantics {
                    contentDescription = label
                    stateDescription = spoken
                },
            )
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                val time = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
                Text(formatClockTime(live), style = time, color = Quiet)
                if (duration > 0) Text("-" + formatClockTime(duration - live), style = time, color = Quiet)
            }
        }
    }
}

@Composable
private fun sliderColors() = SliderDefaults.colors(
    thumbColor = Paper, activeTrackColor = Paper, inactiveTrackColor = Color.White.copy(alpha = 0.18f),
    disabledThumbColor = Quiet, disabledActiveTrackColor = Quiet, disabledInactiveTrackColor = Color.White.copy(alpha = 0.12f),
)

@Composable
private fun Transport(devices: RemoteDevices, source: RemoteDevice, paused: Boolean, enabled: Boolean) {
    val intervals = rememberVideoSeekIntervals(SeekIntervalPair(10, 30))
    LeftToRight {
        Row(horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
            Skip(intervals.backSeconds, forward = false, enabled) { devices.jump(source, -intervals.backSeconds) }
            Surface({ devices.toggle(source) }, Modifier.size(76.dp), enabled = enabled, shape = CircleShape, color = Paper) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                        stringResource(if (paused) CommonR.string.common_play else CommonR.string.player_controls_pause),
                        Modifier.size(38.dp), tint = Color(0xFF14151A),
                    )
                }
            }
            Skip(intervals.forwardSeconds, forward = true, enabled) { devices.jump(source, intervals.forwardSeconds) }
        }
    }
}

@Composable
private fun Skip(seconds: Int, forward: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val label = if (forward) CommonR.plurals.player_skip_forward else CommonR.plurals.player_skip_back
    IconButton(onClick, Modifier.size(56.dp), enabled = enabled) {
        SeekIntervalIcon(forward, seconds, pluralStringResource(label, seconds, seconds), Modifier.size(34.dp), Paper)
    }
}

/** What the viewer just asked for, until the player says it or did not take it. */
@Composable
private fun <T> rememberWish(told: T): Pair<T, (T) -> Unit> {
    var wish by remember { mutableStateOf<Pair<T, T>?>(null) }
    LaunchedEffect(wish, told) {
        val asked = wish ?: return@LaunchedEffect
        if (told != asked.second) {
            wish = null
        } else {
            delay(WISH_MS)
            wish = null
        }
    }
    return (wish?.first ?: told) to { value -> wish = value to told }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Volume(devices: RemoteDevices, screen: RemoteDevice, named: Boolean, enabled: Boolean) {
    val controls = screen.controls ?: return
    val latest by rememberUpdatedState(screen)
    val (muted, wantMuted) = rememberWish(controls.muted == true)
    val volume = controls.volume
    val interactions = remember { MutableInteractionSource() }
    val dragging by interactions.collectIsDraggedAsState()
    var preview by remember { mutableStateOf<Int?>(null) }
    var sent by remember { mutableStateOf<Int?>(null) }
    // The newest value of a slide goes out a few times a second, and its last one always.
    LaunchedEffect(preview) {
        val value = preview ?: return@LaunchedEffect
        delay(VOLUME_MS)
        if (value != sent) {
            sent = value
            devices.tune(latest, RemoteTuning(volume = value))
        }
    }
    LaunchedEffect(dragging, preview, volume) {
        val value = preview ?: return@LaunchedEffect
        if (dragging) return@LaunchedEffect
        // Off by one is the player's own rounding.
        if (volume != null && abs(volume - value) <= 1 && sent == value) {
            preview = null
        } else {
            delay(WISH_MS)
            preview = null
        }
    }
    val shown = preview ?: volume
    val label = stringResource(if (muted) CommonR.string.cast_remote_unmute else CommonR.string.cast_remote_mute)
    Column(Modifier.fillMaxWidth()) {
        if (named) Text(screen.name, color = Quiet, style = MaterialTheme.typography.labelMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton({
                devices.tune(screen, RemoteTuning(muted = !muted))
                wantMuted(!muted)
            }, enabled = enabled) {
                Icon(
                    if (muted || shown == 0) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    label, tint = Paper,
                )
            }
            if (shown != null) {
                val spoken = stringResource(CommonR.string.player_controls_volume)
                Slider(
                    value = if (muted) 0f else shown.toFloat(),
                    onValueChange = { preview = it.roundToInt() },
                    enabled = enabled, valueRange = 0f..100f, interactionSource = interactions, colors = sliderColors(),
                    modifier = Modifier.weight(1f).semantics { contentDescription = spoken },
                )
                Text(
                    "${if (muted) 0 else shown}%", Modifier.widthIn(min = 44.dp), Quiet, textAlign = TextAlign.End,
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                )
            }
        }
    }
}

private class Entry(val id: String, val label: String, val tuning: RemoteTuning)

/** Quality, audio, subtitles and speed of the screen itself, by its own names. */
@Composable
private fun Choices(devices: RemoteDevices, source: RemoteDevice, grouped: Boolean, enabled: Boolean) {
    val controls: RemoteTuneControls = source.controls ?: return
    val off = stringResource(CommonR.string.cast_subtitles_off)
    val pick = { tuning: RemoteTuning -> devices.tune(source, tuning) }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        controls.qualities?.let { options ->
            Choice(
                Icons.Outlined.Tune, stringResource(CommonR.string.cast_remote_quality), enabled,
                options.map { Entry(it.id, it.label, RemoteTuning(qualityId = it.id)) }, options.find { it.selected == true }?.id.orEmpty(),
                Modifier.weight(1f), pick,
            )
        }
        controls.audio?.let { options ->
            Choice(
                Icons.Outlined.GraphicEq, stringResource(CommonR.string.cast_remote_audio), enabled,
                options.map { Entry(it.id, it.label, RemoteTuning(audioId = it.id)) }, options.find { it.selected == true }?.id.orEmpty(),
                Modifier.weight(1f), pick,
            )
        }
        controls.subtitles?.let { options ->
            Choice(
                Icons.Outlined.ClosedCaption, stringResource(CommonR.string.cast_subtitles_title), enabled,
                listOf(Entry("", off, RemoteTuning(subtitlesOff = true))) +
                    options.map { Entry(it.id, it.label, RemoteTuning(subtitleId = it.id)) },
                options.find { it.selected == true }?.id.orEmpty(), Modifier.weight(1f), pick,
            )
        }
        // Screens that play together share one clock.
        controls.speeds?.takeUnless { grouped }?.let { speeds ->
            Choice(
                Icons.Outlined.Speed, stringResource(CommonR.string.player_settings_speed), enabled,
                speeds.map { Entry(it.toString(), formatPlaybackSpeed(it) + "×", RemoteTuning(speed = it)) },
                (speeds.find { abs(it - (controls.speed ?: 1.0)) < 0.01 } ?: 1.0).toString(), Modifier.weight(1f), pick,
            )
        }
    }
}

@Composable
private fun Choice(
    icon: ImageVector,
    caption: String,
    enabled: Boolean,
    entries: List<Entry>,
    told: String,
    modifier: Modifier,
    onPick: (RemoteTuning) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val (selected, want) = rememberWish(told)
    Box(modifier) {
        val current = entries.find { it.id == selected }?.label
        SiloGlassCapsule(LocalGlass.current, Modifier.matchParentSize(), cornerRadius = 18.dp)
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                .semantics { current?.let { stateDescription = it } }
                .clickable(enabled = enabled, role = Role.Button) { open = true }
                .heightIn(min = 72.dp).padding(vertical = 10.dp, horizontal = 6.dp),
            Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
        ) {
            Icon(icon, null, Modifier.size(22.dp), tint = Paper)
            Text(caption, color = Paper, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
            if (current != null) {
                Text(current, color = Quiet, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
            }
        }
        SiloDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            entries.forEach { entry ->
                SiloMenuItem(label = entry.label, checked = entry.id == selected, onClick = {
                    open = false
                    if (entry.id != selected) {
                        want(entry.id)
                        onPick(entry.tuning)
                    }
                })
            }
        }
    }
}
