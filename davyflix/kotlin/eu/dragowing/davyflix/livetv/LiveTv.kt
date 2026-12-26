package eu.dragowing.davyflix.livetv

import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import eu.dragowing.davyflix.theme.DavyFlixThemeState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Entry points, labels and shared state for DavyFlix Live (see CLAUDE.md,
 * "Live TV / IPTV"). The upstream screens only call [open], [openSettings] and
 * read the labels, so their DavyFlix lines stay one-liners.
 */
object LiveTv {
    const val MENU_LABEL = "Live"
    const val SETTINGS_LABEL = "IPTV / Live-instellingen"

    /** Opens the Live TV screen as its own activity (Android TV, or any caller without a tab). */
    fun open(context: Context) {
        context.startActivity(
            Intent(context, LiveTvActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK.takeIf { context !is android.app.Activity } ?: 0),
        )
    }

    fun openSettings(context: Context) {
        context.startActivity(
            Intent(context, IptvSettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK.takeIf { context !is android.app.Activity } ?: 0),
        )
    }

    /** Plays [channel]; [zapList] is the list Channel Up/Down walks through. */
    fun play(context: Context, channel: IptvChannel, zapList: List<IptvChannel>) {
        LiveTvSession.zapList = zapList.ifEmpty { listOf(channel) }
        context.startActivity(
            Intent(context, LiveTvPlayerActivity::class.java)
                .putExtra(LiveTvPlayerActivity.EXTRA_CHANNEL_ID, channel.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK.takeIf { context !is android.app.Activity } ?: 0),
        )
    }

    /**
     * TV: [channel] already plays in the Live TV preview; the same player
     * zooms from the preview to full screen, without loading again.
     */
    internal fun playFromPreview(context: Context, channel: IptvChannel, zapList: List<IptvChannel>) {
        val bounds = LiveTvPreview.previewBounds
        if (bounds == null) {
            play(context, channel, zapList)
            return
        }
        LiveTvSession.zapList = zapList.ifEmpty { listOf(channel) }
        val intent = Intent(context, LiveTvTvPlayerActivity::class.java)
            .putExtra(LiveTvPlayerActivity.EXTRA_CHANNEL_ID, channel.id)
            .putExtra(LiveTvPlayerActivity.EXTRA_FROM_RECT, android.graphics.Rect(bounds))
        // No window animation: the picture itself zooms.
        val options = android.app.ActivityOptions.makeCustomAnimation(context, 0, 0).toBundle()
        context.startActivity(intent, options)
    }

    fun isTv(context: Context): Boolean {
        val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        return uiMode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }

    private val timeFormat = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue() = SimpleDateFormat("HH:mm", Locale.getDefault())
    }

    /** "-3:20": how far behind live the picture is. */
    fun behind(seconds: Long): String = "-%d:%02d".format(seconds / 60, seconds % 60)

    fun time(ms: Long): String = timeFormat.get()!!.format(Date(ms))

    fun timeRange(programme: IptvProgramme): String = "${time(programme.startMs)} – ${time(programme.endMs)}"
}

/** Process-wide state shared between the Live TV screen and the player. */
internal object LiveTvSession {
    /** The channels the player zaps through, in list order. */
    @Volatile
    var zapList: List<IptvChannel> = emptyList()

    /** The last channel list loaded, so reopening Live TV shows it instantly. */
    @Volatile
    var cachedChannels: List<IptvChannel> = emptyList()

    @Volatile
    var cachedCategories: IptvCategories? = null

    /** Recently watched channel ids, newest first, as last loaded or recorded. */
    @Volatile
    var cachedRecents: List<String> = emptyList()

    /** The group last chosen on the TV's Live TV screen. */
    @Volatile
    var lastGroupKey: String? = null

    /** Moves [channelId] to the front of [cachedRecents]. */
    fun noteWatched(channelId: String) {
        cachedRecents = listOf(channelId) + cachedRecents.filter { it != channelId }.take(49)
    }

    /**
     * Stream links fetched ahead for the channels next to the playing one, so a
     * zap skips the server round trip. Links stay valid for hours; entries older
     * than [STREAM_CACHE_MILLIS] are fetched again.
     */
    private val streams = java.util.concurrent.ConcurrentHashMap<String, Pair<IptvStream, Long>>()
    private const val STREAM_CACHE_MILLIS = 20 * 60_000L

    fun cachedStream(channelId: String): IptvStream? {
        val (stream, at) = streams[channelId] ?: return null
        return stream.takeIf { System.currentTimeMillis() - at < STREAM_CACHE_MILLIS }
    }

    fun putStream(stream: IptvStream) {
        if (streams.size > 64) streams.clear()
        streams[stream.channelId] = stream to System.currentTimeMillis()
    }

    fun forgetStream(channelId: String) {
        streams.remove(channelId)
    }

    fun clear() {
        zapList = emptyList()
        cachedChannels = emptyList()
        cachedCategories = null
        cachedRecents = emptyList()
        streams.clear()
    }
}

// The profile's DavyFlix theme (davyflix/kotlin-shared/.../theme/DavyFlixPalette.kt):
// accent for focus, progress and the playing channel; the video itself stays black.
internal val LiveTvAccent: Color get() = DavyFlixThemeState.palette.accent
internal val LiveTvOnAccent: Color get() = DavyFlixThemeState.palette.onAccent
internal val LiveTvBackground: Color get() = DavyFlixThemeState.palette.background
internal val LiveTvSurface: Color get() = DavyFlixThemeState.palette.surfaceElevated
internal val LiveTvSurfaceHigh: Color get() = DavyFlixThemeState.palette.containerHighest
internal val LiveTvLive = Color(0xFFE5484D)

/** Dark theme for the Live TV activities, in the profile's DavyFlix theme. */
@Composable
internal fun LiveTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = LiveTvAccent,
            onPrimary = LiveTvOnAccent,
            secondary = LiveTvAccent,
            onSecondary = LiveTvOnAccent,
            secondaryContainer = LiveTvSurfaceHigh,
            onSecondaryContainer = Color.White,
            background = LiveTvBackground,
            onBackground = Color.White,
            surface = LiveTvSurface,
            onSurface = Color.White,
            surfaceVariant = LiveTvSurfaceHigh,
            onSurfaceVariant = Color(0xFFB8BCC8),
            error = Color(0xFFFF6B6B),
        ),
        content = content,
    )
}
