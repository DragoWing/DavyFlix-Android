package eu.dragowing.davyflix.livetv

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import org.siloserver.silo.model.settings.SubtitleAppearance
import org.siloserver.silo.model.settings.SubtitleBackgroundStylePreset
import org.siloserver.silo.model.settings.SubtitleFontSizePreset
import java.util.Locale

/**
 * Subtitles in the Live TV player: the stream's own text tracks (DVB
 * subtitles and CEA-608/708 captions in MPEG-TS, WebVTT and CEA-608 in HLS,
 * as Media3 exposes them), Live Captions as a fallback, and the profile's
 * subtitle appearance (`playback.subtitle_appearance`, shared with the web
 * app), or the system caption style via CaptioningManager when "Use system
 * settings" is on.
 */

/** What the viewer picked: off, a stream track (by [LiveTvTextTrack.key]), or Live Captions. */
sealed interface CaptionChoice {
    data object Off : CaptionChoice
    data class Track(val key: String) : CaptionChoice
    data object Live : CaptionChoice
}

data class LiveTvTextTrack(val key: String, val label: String)

private const val PREFS = "davyflix_livetv"
private const val PREF_CHOICE = "captions"
private const val PREF_LIVE_LANGUAGE = "live_captions_language"

val LIVE_CAPTION_LANGUAGES = listOf("nl-NL", "en-US", "en-GB", "de-DE", "fr-FR", "es-ES", "it-IT", "tr-TR", "pl-PL")

object LiveTvCaptionPrefs {
    fun choice(context: Context): CaptionChoice {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(PREF_CHOICE, "off").orEmpty()
        return when {
            raw == "live" -> CaptionChoice.Live
            raw.startsWith("track:") -> CaptionChoice.Track(raw.removePrefix("track:"))
            else -> CaptionChoice.Off
        }
    }

    fun setChoice(context: Context, choice: CaptionChoice) {
        val raw = when (choice) {
            CaptionChoice.Off -> "off"
            CaptionChoice.Live -> "live"
            is CaptionChoice.Track -> "track:${choice.key}"
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(PREF_CHOICE, raw).apply()
    }

    fun liveLanguage(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(PREF_LIVE_LANGUAGE, null)
            ?: if (Locale.getDefault().language == "nl") "nl-NL" else "en-US"

    fun setLiveLanguage(context: Context, tag: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(PREF_LIVE_LANGUAGE, tag).apply()
    }
}

@OptIn(markerClass = [UnstableApi::class])
object LiveTvTextTracks {
    private fun keyOf(format: Format): String =
        "${format.language.orEmpty()}|${format.label.orEmpty()}|${format.sampleMimeType.orEmpty()}"

    private fun labelOf(format: Format, ordinal: Int): String {
        val language = format.language
            ?.takeIf { it.isNotBlank() && it != C.LANGUAGE_UNDETERMINED }
            ?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.forLanguageTag("nl")).replaceFirstChar { c -> c.titlecase() } }
        val kind = when (format.sampleMimeType) {
            MimeTypes.APPLICATION_CEA608, MimeTypes.APPLICATION_CEA708 -> "CC"
            MimeTypes.APPLICATION_DVBSUBS -> "DVB"
            MimeTypes.TEXT_VTT -> "WebVTT"
            else -> null
        }
        val name = format.label?.takeIf { it.isNotBlank() } ?: language ?: "Ondertiteling $ordinal"
        return if (kind != null && !name.contains(kind)) "$name ($kind)" else name
    }

    /** The text tracks the stream offers now. */
    fun list(player: Player): List<LiveTvTextTrack> {
        val out = mutableListOf<LiveTvTextTrack>()
        val seen = mutableSetOf<String>()
        for (group in player.currentTracks.groups) {
            if (group.type != C.TRACK_TYPE_TEXT) continue
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                val format = group.getTrackFormat(i)
                val key = keyOf(format)
                if (seen.add(key)) out += LiveTvTextTrack(key, labelOf(format, out.size + 1))
            }
        }
        return out
    }

    /**
     * The exact track, or else one in the same language: every channel, and
     * every title on a DavyFlix Live channel, names its tracks differently.
     */
    private fun matcherFor(player: Player, key: String): (Format) -> Boolean {
        val language = key.substringBefore('|').takeIf { it.isNotBlank() && it != C.LANGUAGE_UNDETERMINED }
        if (language == null || list(player).any { it.key == key }) return { keyOf(it) == key }
        return { it.language == language }
    }

    /**
     * Applies [choice]: the matching text track on, or text off. Returns
     * false when the chosen track is not in the stream (yet).
     */
    fun apply(player: Player, choice: CaptionChoice): Boolean {
        val params = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT)
        if (choice is CaptionChoice.Track) {
            val matches = matcherFor(player, choice.key)
            for (group in player.currentTracks.groups) {
                if (group.type != C.TRACK_TYPE_TEXT) continue
                for (i in 0 until group.length) {
                    if (group.isTrackSupported(i) && matches(group.getTrackFormat(i))) {
                        player.trackSelectionParameters = params
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i))
                            .build()
                        return true
                    }
                }
            }
        }
        player.trackSelectionParameters = params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        return choice !is CaptionChoice.Track
    }
}

private fun parseColor(hex: String, opacity: Int = 100): Color {
    val clean = hex.removePrefix("#")
    val rgb = clean.toLongOrNull(16) ?: 0xFFFFFFL
    val alpha = (opacity.coerceIn(0, 100) * 255 / 100).toLong()
    return Color((alpha shl 24) or (rgb and 0xFFFFFFL))
}

/** Live Captions text over the video, in the subtitle appearance. */
@Composable
fun BoxScope.LiveCaptionText(text: String, appearance: SubtitleAppearance, isTv: Boolean) {
    if (text.isBlank()) return
    val size = when (appearance.fontSize) {
        SubtitleFontSizePreset.Small -> if (isTv) 20 else 15
        SubtitleFontSizePreset.Medium -> if (isTv) 24 else 18
        SubtitleFontSizePreset.Large -> if (isTv) 30 else 21
        SubtitleFontSizePreset.XLarge -> if (isTv) 36 else 25
        SubtitleFontSizePreset.XXLarge -> if (isTv) 44 else 30
    }
    val boxed = appearance.backgroundStyle == SubtitleBackgroundStylePreset.Box
    val shadow = when (appearance.backgroundStyle) {
        SubtitleBackgroundStylePreset.Shadow -> Shadow(Color.Black, blurRadius = 6f)
        SubtitleBackgroundStylePreset.Outline -> Shadow(parseColor(appearance.textOutlineColor), blurRadius = 3f)
        else -> null
    }
    Text(
        text = text,
        style = TextStyle(
            color = parseColor(appearance.fontColor, appearance.textOpacity),
            fontSize = size.sp,
            lineHeight = (size * 1.3f).sp,
            textAlign = TextAlign.Center,
            shadow = shadow,
        ),
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 48.dp, vertical = if (isTv) 48.dp else 28.dp)
            .then(
                if (boxed) {
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(parseColor(appearance.backgroundColor, appearance.backgroundOpacity))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                } else {
                    Modifier
                },
            ),
    )
}

private val COLOR_SWATCHES = listOf(
    "#ffffff" to "Wit",
    "#ffff00" to "Geel",
    "#00ff00" to "Groen",
    "#00ffff" to "Cyaan",
    "#ff00ff" to "Magenta",
    "#ff4d4d" to "Rood",
    "#9ec5ff" to "Lichtblauw",
)

private val SIZE_OPTIONS = listOf(
    SubtitleFontSizePreset.Small to "Klein",
    SubtitleFontSizePreset.Medium to "Middel",
    SubtitleFontSizePreset.Large to "Groot",
    SubtitleFontSizePreset.XLarge to "Extra groot",
    SubtitleFontSizePreset.XXLarge to "Maximaal",
)

private val BACKGROUND_OPTIONS = listOf(
    SubtitleBackgroundStylePreset.Box to "Vlak",
    SubtitleBackgroundStylePreset.Shadow to "Schaduw",
    SubtitleBackgroundStylePreset.Outline to "Rand",
    SubtitleBackgroundStylePreset.None to "Geen",
)

/**
 * The CC panel: stream tracks, Live Captions with its language, and the text
 * style. Works with the D-pad on TV and by touch on a phone.
 */
@Composable
fun CaptionsPanel(
    isTv: Boolean,
    tracks: List<LiveTvTextTrack>,
    choice: CaptionChoice,
    liveMessage: String?,
    liveLanguage: String,
    appearance: SubtitleAppearance,
    matchSystem: Boolean,
    onChoice: (CaptionChoice) -> Unit,
    onLiveLanguage: (String) -> Unit,
    onAppearance: ((SubtitleAppearance) -> SubtitleAppearance) -> Unit,
    onMatchSystem: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }
    Box(
        Modifier
            .fillMaxHeight()
            .width(if (isTv) 440.dp else 340.dp)
            .background(Color(0xF0111217))
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item { Heading("Ondertiteling") }
            item {
                PanelRow("Uit", selected = choice == CaptionChoice.Off, modifier = Modifier.focusRequester(firstFocus)) {
                    onChoice(CaptionChoice.Off)
                }
            }
            if (tracks.isEmpty()) {
                item { Note("Deze stream heeft nu geen ondertitelingssporen.") }
            }
            items(tracks, key = { it.key }) { track ->
                PanelRow(track.label, selected = choice == CaptionChoice.Track(track.key)) {
                    onChoice(CaptionChoice.Track(track.key))
                }
            }
            item {
                PanelRow("Live Captions (spraak naar tekst)", selected = choice == CaptionChoice.Live) {
                    onChoice(CaptionChoice.Live)
                }
            }
            if (choice == CaptionChoice.Live) {
                item {
                    val next = LIVE_CAPTION_LANGUAGES[(LIVE_CAPTION_LANGUAGES.indexOf(liveLanguage) + 1) % LIVE_CAPTION_LANGUAGES.size]
                    PanelRow(
                        "Taal: ${Locale.forLanguageTag(liveLanguage).getDisplayName(Locale.forLanguageTag("nl"))}",
                        selected = null,
                    ) { onLiveLanguage(next) }
                }
                item {
                    Note(liveMessage ?: "Tekst van de spraakherkenning van het apparaat. Reken op wat vertraging en fouten.")
                }
            }

            item { Spacer(Modifier.size(8.dp)) }
            item { Heading("Tekststijl") }
            item {
                PanelRow(
                    "Systeeminstellingen gebruiken",
                    selected = null,
                    trailing = { Switch(checked = matchSystem, onCheckedChange = null) },
                ) { onMatchSystem(!matchSystem) }
            }
            if (matchSystem) {
                item { Note("Kleur en grootte komen uit Instellingen → Toegankelijkheid → Ondertiteling van het apparaat.") }
            } else {
                item { Label("Grootte") }
                item {
                    OptionRow(SIZE_OPTIONS, appearance.fontSize) { size -> onAppearance { it.copy(fontSize = size) } }
                }
                item { Label("Kleur") }
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(COLOR_SWATCHES) { (hex, name) ->
                            Swatch(hex, name, selected = appearance.fontColor.equals(hex, ignoreCase = true)) {
                                onAppearance { it.copy(fontColor = hex) }
                            }
                        }
                    }
                }
                item { Label("Achtergrond") }
                item {
                    OptionRow(BACKGROUND_OPTIONS, appearance.backgroundStyle) { style ->
                        onAppearance { it.copy(backgroundStyle = style) }
                    }
                }
                item { Note("Geldt voor dit profiel, ook op de website en in de andere spelers.") }
            }
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
}

@Composable
private fun Label(text: String) {
    Text(text, color = Color(0xFFB8BCC8), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun Note(text: String) {
    Text(text, color = Color(0xFF9DA2AE), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 4.dp))
}

@Composable
private fun PanelRow(
    label: String,
    selected: Boolean?,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        shape = RoundedCornerShape(10.dp),
        color = if (focused) LiveTvSurfaceHigh else Color.Transparent,
        border = if (focused) BorderStroke(2.dp, LiveTvAccent) else null,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Color.White, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            if (selected == true) Icon(Icons.Filled.Check, contentDescription = "Gekozen", tint = LiveTvAccent)
            trailing?.invoke()
        }
    }
}

@Composable
private fun <T> OptionRow(options: List<Pair<T, String>>, current: T, onPick: (T) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(options) { (value, label) ->
            val interaction = remember { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()
            val selected = value == current
            Surface(
                onClick = { onPick(value) },
                interactionSource = interaction,
                shape = RoundedCornerShape(20.dp),
                color = when {
                    selected -> LiveTvAccent
                    focused -> LiveTvSurfaceHigh
                    else -> LiveTvSurface
                },
                contentColor = if (selected) Color(0xFF111217) else Color.White,
                border = if (focused) BorderStroke(2.dp, Color.White) else null,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
            }
        }
    }
}

@Composable
private fun Swatch(hex: String, name: String, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        shape = CircleShape,
        color = parseColor(hex),
        modifier = Modifier
            .size(40.dp)
            .border(
                width = if (focused || selected) 3.dp else 1.dp,
                color = if (focused) Color.White else if (selected) LiveTvAccent else Color(0x55FFFFFF),
                shape = CircleShape,
            ),
    ) {
        if (selected) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Check, contentDescription = name, tint = Color.Black)
            }
        }
    }
}
