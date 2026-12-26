package eu.dragowing.davyflix.livetv

import android.content.Context
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay30
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.IntentCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext
import org.siloserver.silo.common.player.ActivePlayerHolder
import org.siloserver.silo.common.player.SubtitleManager
import org.siloserver.silo.common.settings.PlayerSettingsStore
import org.siloserver.silo.model.settings.SubtitleAppearance

/**
 * Full-screen live player for one IPTV channel.
 *
 * - Plays the server's MPEG-TS stream when the server keeps a recording of it
 *   to rewind in, else HLS, and the other one when that fails before it ever
 *   played. A DavyFlix Live channel plays a title from the library. All of
 *   that, and pausing and rewinding, is in [LiveTvFeed].
 * - Re-tunes by itself (fresh stream link, backoff, capped retries) when a
 *   playing stream ends or errors: a live stream never ends on its own, so
 *   that means the provider dropped the connection or the session expired.
 * - Remote, like an IPTV set-top box: D-pad up/down zaps to the previous or
 *   next channel (Channel Up/Down to the next or previous number), left or
 *   Back opens the channel and group list on the left while the stream keeps
 *   playing, OK or Guide opens the TV guide with the stream as a live preview
 *   in the top-right corner, right or Info shows the info bar. Back three
 *   times in a row (list, close, exit) leaves the player. Number keys type a
 *   channel number. Play/Pause, rewind and fast-forward work on every channel
 *   the server can rewind; the info bar has buttons for it. On a phone: swipe up/down, or the buttons in the overlay.
 * - Fast zapping: the stream links of the channels next to the playing one
 *   are fetched ahead, and playback starts after a second of buffer.
 * - A channel that plays for [WATCHED_MILLIS] goes to the front of the
 *   profile's "Recent bekeken" on the server (shared with the web app).
 * - The info bar (logo, number, name, now with progress, next) shows for a
 *   few seconds after every zap.
 * - Subtitles: Menu or the Captions key (TV), the row in the channel list,
 *   or the CC button (phone) opens a panel with the stream's text tracks
 *   (DVB, CEA-608/708, WebVTT), Live Captions, and the text style. Cues are
 *   styled with the profile's subtitle appearance, or the system caption
 *   style (CaptioningManager) when the viewer picks that.
 */
@OptIn(markerClass = [UnstableApi::class])
open class LiveTvPlayerActivity : ComponentActivity() {

    companion object {
        const val EXTRA_CHANNEL_ID = "eu.dragowing.davyflix.livetv.CHANNEL_ID"
        /** Opened from the TV's Live TV preview: zoom from [EXTRA_FROM_RECT] and back. */
        const val EXTRA_FROM_RECT = "eu.dragowing.davyflix.livetv.FROM_RECT"
        private const val ZOOM_IN_MILLIS = 320
        private const val ZOOM_OUT_MILLIS = 260
        private const val OVERLAY_MILLIS = 4_000L
        private const val TUNE_DEBOUNCE_MILLIS = 200L
        /** Playback this long counts as watched; zapping past a channel does not. */
        private const val WATCHED_MILLIS = 8_000L
        /** Fetch the neighbours' stream links once the tuned channel had a head start. */
        private const val PREFETCH_DELAY_MILLIS = 1_500L
        /** Back again within this time after closing the channel list leaves the player. */
        private const val EXIT_BACK_MILLIS = 2_500L
        private const val DIGIT_TIMEOUT_MILLIS = 1_500L
        private const val GUIDE_REFRESH_MILLIS = 120_000L
        /** Automatic re-tunes in a row before the error panel shows. */
        private const val MAX_RECONNECTS = 6
        /** Playback this long without trouble resets the reconnect budget. */
        private const val STABLE_MILLIS = 30_000L

        private fun backoffMillis(attempt: Int): Long = minOf(1_000L shl attempt, 15_000L)
    }

    private var player: ExoPlayer? = null
    private var isTv = false
    private var wasStopped = false
    /** The preview's place on screen when opened from it (TV), else null. */
    private var fromRect: android.graphics.Rect? = null
    private var exiting by mutableStateOf(false)
    /** TV: the info bar's buttons have the D-pad (Right or Info). */
    private var actionsOpen by mutableStateOf(false)

    private var channels by mutableStateOf<List<IptvChannel>>(emptyList())
    private var index by mutableIntStateOf(0)
    private var overlayToken by mutableIntStateOf(0)
    private var buffering by mutableStateOf(true)
    private var errorText by mutableStateOf<String?>(null)
    private var typedNumber by mutableStateOf("")

    // Set-top-box panels.
    private enum class Panel { None, List, Guide }
    private var panel by mutableStateOf(Panel.None)
    /** Every channel of the lineup, for the channel list's groups. */
    private var allChannels by mutableStateOf<List<IptvChannel>>(emptyList())
    private var categories by mutableStateOf(LiveTvSession.cachedCategories)
    private var recents by mutableStateOf(LiveTvSession.cachedRecents)
    private var listGroup by mutableStateOf<PlayerGroup>(PlayerGroup.All)
    private var lastBackMs = 0L
    private var handOverToPreview = false

    // Subtitles and Live Captions.
    private var playerView: PlayerView? = null
    private var panelOpen by mutableStateOf(false)
    private var captionChoice by mutableStateOf<CaptionChoice>(CaptionChoice.Off)
    private var textTracks by mutableStateOf<List<LiveTvTextTrack>>(emptyList())
    private var liveText by mutableStateOf("")
    private var liveMessage by mutableStateOf<String?>(null)
    private var liveLanguage by mutableStateOf("nl-NL")
    private var appearance by mutableStateOf(SubtitleAppearance.DEFAULT)
    private var customAppearance by mutableStateOf(SubtitleAppearance.DEFAULT)
    private var matchSystem by mutableStateOf(false)
    private val settings: PlayerSettingsStore? by lazy {
        runCatching { GlobalContext.get().get<PlayerSettingsStore>() }.getOrNull()
    }
    private val subtitleManager: SubtitleManager by lazy {
        runCatching { GlobalContext.get().get<SubtitleManager>() }.getOrElse { SubtitleManager() }
    }
    private val captions by lazy {
        LiveCaptionEngine(
            context = this,
            onText = { liveText = it },
            onState = { state, message ->
                liveMessage = when (state) {
                    LiveCaptionEngine.State.Listening -> null
                    LiveCaptionEngine.State.Starting -> "Live Captions starten…"
                    else -> message
                }
                if (message != null && !panelOpen &&
                    (state == LiveCaptionEngine.State.Failed || state == LiveCaptionEngine.State.Unavailable)
                ) {
                    android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show()
                }
            },
        )
    }

    private var currentStream: IptvStream? = null
    private var usingTs = false
    /** The other transport was tried after the first one failed. */
    private var swapped = false
    private var tuneJob: Job? = null
    private var digitJob: Job? = null
    private var reconnectJob: Job? = null
    private var stableJob: Job? = null
    private var reconnects = 0
    private var everPlayed = false
    private var streamFromCache = false
    private var watchJob: Job? = null
    private var watchedId: String? = null
    private var prefetchJob: Job? = null

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            buffering = playbackState == Player.STATE_BUFFERING
            when (playbackState) {
                Player.STATE_READY -> {
                    errorText = null
                    everPlayed = true
                    startWatchTimer()
                    stableJob?.cancel()
                    stableJob = lifecycleScope.launch {
                        delay(STABLE_MILLIS)
                        reconnects = 0
                    }
                }
                // A live stream only ends when the provider closed it.
                Player.STATE_ENDED -> if (!LiveTvFeed.onEnded()) reconnect(null)
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            val p = player ?: return
            textTracks = LiveTvTextTracks.list(p)
            // A re-tune or zap brings new tracks: pick the chosen one again.
            if (captionChoice is CaptionChoice.Track) LiveTvTextTracks.apply(p, captionChoice)
        }

        override fun onPlayerError(error: PlaybackException) {
            val p = player ?: return
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                p.seekToDefaultPosition()
                p.prepare()
                return
            }
            if (LiveTvFeed.onError(error)) {
                buffering = true
                return
            }
            val stream = currentStream
            if (!everPlayed && streamFromCache && stream != null) {
                // A link fetched ahead may have gone stale: get a fresh one.
                streamFromCache = false
                LiveTvSession.forgetStream(stream.channelId)
                tune(index, debounce = false, keepRetries = true)
                return
            }
            if (!everPlayed && !swapped && stream?.url(!usingTs) != null) {
                // HLS or MPEG-TS did not work for this channel: try the other one.
                swapped = true
                usingTs = !usingTs
                start(stream)
                return
            }
            reconnect(error.message)
        }
    }

    /**
     * Tunes the same channel again with a fresh stream link after a drop,
     * waiting longer each time, and shows the error once the budget is spent.
     */
    private fun reconnect(message: String?) {
        if (reconnectJob?.isActive == true) return
        stableJob?.cancel()
        if (reconnects >= MAX_RECONNECTS) {
            buffering = false
            errorText = "Afspelen mislukt" + (message?.let { ": $it" } ?: ".")
            return
        }
        val wait = backoffMillis(reconnects)
        reconnects++
        buffering = true
        reconnectJob = lifecycleScope.launch {
            delay(wait)
            tune(index, debounce = false, keepRetries = true)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isTv = LiveTv.isTv(this)
        fromRect = if (isTv) intent.getParcelableExtraCompat(EXTRA_FROM_RECT) else null
        if (!isTv) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        // The same player as the Live TV preview: what plays there goes on
        // here without loading again (and back again after Back).
        bindPlayer()
        LiveTvPreview.audioTap = captions.tap

        captionChoice = LiveTvCaptionPrefs.choice(this)
        liveLanguage = LiveTvCaptionPrefs.liveLanguage(this)
        player?.let { LiveTvTextTracks.apply(it, captionChoice) }
        if (captionChoice == CaptionChoice.Live) captions.start(liveLanguage)
        settings?.let { store ->
            lifecycleScope.launch {
                store.effectiveSubtitleAppearanceFlow.collect { value ->
                    appearance = value
                    playerView?.let { view -> subtitleManager.applyAppearance(view, value) }
                }
            }
            lifecycleScope.launch { store.subtitleAppearanceFlow.collect { customAppearance = it } }
            lifecycleScope.launch { store.subtitleMatchesDeviceFlow.collect { matchSystem = it } }
        }

        val channelId = intent.getStringExtra(EXTRA_CHANNEL_ID)
        channels = LiveTvSession.zapList
        allChannels = LiveTvSession.cachedChannels.ifEmpty { channels }
        setContent { LiveTvTheme { PlayerScreen() } }
        loadPanelData()

        if (channels.isEmpty()) {
            // The process was recreated: load the list again.
            lifecycleScope.launch {
                try {
                    val loaded = LiveTvSession.cachedChannels.ifEmpty { IptvApi.channels() }
                    LiveTvSession.zapList = loaded
                    channels = loaded
                    if (allChannels.isEmpty()) allChannels = loaded
                    tune(loaded.indexOfFirst { it.id == channelId }.coerceAtLeast(0), debounce = false)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    buffering = false
                    errorText = e.message ?: "Zenders laden lukt niet."
                }
            }
        } else {
            val target = channels.indexOfFirst { it.id == channelId }.coerceAtLeast(0)
            val adopted = LiveTvPreview.currentStream()
            if (fromRect != null && adopted != null && adopted.channelId == channelId &&
                LiveTvPreview.channel?.id == channelId && player?.playbackState != Player.STATE_IDLE
            ) {
                adopt(target, adopted)
            } else {
                tune(target, debounce = false)
            }
        }

        // Keep now/next in the overlay current.
        lifecycleScope.launch {
            while (true) {
                delay(GUIDE_REFRESH_MILLIS)
                try {
                    val freshList = IptvApi.channels()
                    val fresh = freshList.associateBy { it.id }
                    channels = channels.map { fresh[it.id] ?: it }
                    allChannels = freshList
                    LiveTvSession.cachedChannels = freshList
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Keep what we have.
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // On the phone a film can go on in its small window beside the app: one sound at a time.
        GlobalContext.getOrNull()?.get<ActivePlayerHolder>()?.player?.value?.pause()
        if (wasStopped) {
            wasStopped = false
            bindPlayer()
            if (captionChoice == CaptionChoice.Live) captions.start(liveLanguage)
            // Fresh token and back to the live edge.
            tune(index, debounce = false)
        }
    }

    override fun onStop() {
        super.onStop()
        wasStopped = true
        captions.stop()
        tuneJob?.cancel()
        reconnectJob?.cancel()
        stableJob?.cancel()
        watchJob?.cancel()
        prefetchJob?.cancel()
        // Handed back to the preview: the picture goes on there.
        if (!handOverToPreview) {
            LiveTvFeed.leave()
            player?.stop()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        captions.stop()
        tuneJob?.cancel()
        digitJob?.cancel()
        reconnectJob?.cancel()
        stableJob?.cancel()
        player?.removeListener(listener)
        player = null
        if (LiveTvPreview.audioTap === captions.tap) LiveTvPreview.audioTap = null
        // The shared player goes back to the preview, or stops.
        LiveTvPreview.release(handBack = handOverToPreview)
    }

    /** Takes the shared player (again, after the app was in the background). */
    private fun bindPlayer() {
        player?.removeListener(listener)
        player = LiveTvPreview.takeOver(this).also {
            it.playWhenReady = true
            it.addListener(listener)
        }
        playerView?.player = player
        LiveTvFeed.onTrouble = { message -> reconnect(message) }
    }

    /** The preview already plays [stream] for channel [target]: go on with it. */
    private fun adopt(target: Int, stream: IptvStream) {
        index = target
        currentStream = stream
        usingTs = stream.prefersTs
        // The preview knows which one works; it plays already.
        swapped = true
        streamFromCache = false
        everPlayed = player?.playbackState == Player.STATE_READY
        buffering = player?.playbackState == Player.STATE_BUFFERING
        errorText = null
        showOverlay()
        if (everPlayed) startWatchTimer()
        prefetchNeighbours()
    }

    private fun android.content.Intent.getParcelableExtraCompat(name: String): android.graphics.Rect? =
        IntentCompat.getParcelableExtra(this, name, android.graphics.Rect::class.java)

    /**
     * Back to the Live TV screen: the picture shrinks into the preview and
     * keeps playing there.
     */
    private fun zoomBackToGuide() {
        if (exiting) return
        handOverToPreview = true
        exiting = true
    }

    private fun chooseCaptions(choice: CaptionChoice) {
        captionChoice = choice
        LiveTvCaptionPrefs.setChoice(this, choice)
        player?.let { LiveTvTextTracks.apply(it, choice) }
        if (choice == CaptionChoice.Live) captions.start(liveLanguage) else captions.stop()
    }

    private fun changeLiveLanguage(tag: String) {
        liveLanguage = tag
        LiveTvCaptionPrefs.setLiveLanguage(this, tag)
        if (captionChoice == CaptionChoice.Live) captions.start(tag)
    }

    private fun editAppearance(transform: (SubtitleAppearance) -> SubtitleAppearance) {
        val store = settings ?: return
        lifecycleScope.launch {
            store.updateSubtitleAppearance(transform)
            // Saved for the profile, so the web app and other devices use it too.
            store.flushProjectedSubtitleAppearance()
        }
    }

    private fun updateMatchSystem(enabled: Boolean) {
        val store = settings ?: return
        lifecycleScope.launch { store.setSubtitleMatchesDevice(enabled) }
    }

    /** Remote keys, read by the root of [PlayerScreen]; true when handled. */
    private fun handleKey(event: KeyEvent): Boolean {
        // An open panel or the action row takes the D-pad.
        if (panelOpen || panel != Panel.None || actionsOpen || exiting) return false
        if (event.action != KeyEvent.ACTION_DOWN) return false
        if (handleShiftKey(event.keyCode)) return true
        when (event.keyCode) {
            KeyEvent.KEYCODE_CAPTIONS, KeyEvent.KEYCODE_MENU -> {
                panelOpen = true
                return true
            }
            // Up is the channel above in the list, as on a set-top box;
            // Channel Up goes to the next number.
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> {
                tune(index - 1)
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> {
                tune(index + 1)
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (event.repeatCount == 0) {
                    when {
                        errorText != null -> tune(index, debounce = false)
                        // Opened from the Live TV preview: OK zooms back into it.
                        fromRect != null -> zoomBackToGuide()
                        else -> openGuide()
                    }
                }
                return true
            }
            KeyEvent.KEYCODE_GUIDE, KeyEvent.KEYCODE_TV_INPUT -> {
                openGuide()
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                openList()
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_INFO -> {
                // The info bar with buttons the D-pad reaches: subtitles, list, guide.
                if (isTv) actionsOpen = true else showOverlay()
                return true
            }
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> {
                typeDigit(event.keyCode - KeyEvent.KEYCODE_0)
                return true
            }
        }
        return false
    }

    /** Pause, rewind and fast-forward; true when handled. */
    private fun handleShiftKey(keyCode: Int): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE -> LiveTvFeed.togglePause()
            KeyEvent.KEYCODE_MEDIA_PLAY -> LiveTvFeed.resume()
            KeyEvent.KEYCODE_MEDIA_PAUSE -> LiveTvFeed.pause()
            KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD ->
                LiveTvFeed.rewind(LiveTvFeed.STEP_SECONDS)
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD ->
                LiveTvFeed.rewind(-LiveTvFeed.STEP_SECONDS)
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> if (LiveTvFeed.canRestart) LiveTvFeed.restart()
            KeyEvent.KEYCODE_MEDIA_NEXT -> if (!LiveTvFeed.isLive) LiveTvFeed.goLive()
            else -> return false
        }
        showOverlay()
        return true
    }

    private fun openList() {
        // Open on the group the playing channel was chosen from when it is in it.
        val playingId = channels.getOrNull(index)?.id
        if (playingId != null && channelsOf(listGroup, allChannels, recents).none { it.id == playingId }) {
            listGroup = PlayerGroup.All
        }
        panel = Panel.List
    }

    private fun openGuide() {
        panel = Panel.Guide
    }

    /**
     * Back on the remote with no panel open. Opened from the Live TV preview:
     * zoom back into it. Otherwise the list, or leave after closing it.
     */
    private fun onTvBack() {
        if (fromRect != null) {
            zoomBackToGuide()
        } else if (System.currentTimeMillis() - lastBackMs < EXIT_BACK_MILLIS) {
            // Back on the Live TV screen, the channel keeps playing in the
            // preview, once this player let go of the stream (onDestroy).
            handOverToPreview = isTv
            finish()
        } else {
            openList()
        }
    }

    private fun closePanel(byBack: Boolean) {
        if (byBack && panel == Panel.List && fromRect == null) {
            lastBackMs = System.currentTimeMillis()
            android.widget.Toast.makeText(this, "Druk nog een keer op Terug om Live te sluiten", android.widget.Toast.LENGTH_SHORT).show()
        }
        panel = Panel.None
    }

    /** Zaps to [channel] from the channel list; its group becomes the zap list. */
    private fun pickFromList(channel: IptvChannel) {
        val list = channelsOf(listGroup, allChannels, recents).ifEmpty { listOf(channel) }
        channels = list
        LiveTvSession.zapList = list
        panel = Panel.None
        tune(list.indexOfFirst { it.id == channel.id }.coerceAtLeast(0), debounce = false)
    }

    /** Tunes to [channel] from the guide, which shows the zap list. */
    private fun pickFromGuide(channel: IptvChannel) {
        panel = Panel.None
        val at = channels.indexOfFirst { it.id == channel.id }
        if (at >= 0) {
            if (at != index || errorText != null) tune(at, debounce = false)
        } else {
            pickFromList(channel)
        }
    }

    private fun toggleFavorite(channel: IptvChannel) {
        val next = !channel.isFavorite
        fun apply(list: List<IptvChannel>, value: Boolean) =
            list.map { if (it.id == channel.id) it.copy(isFavorite = value) else it }
        allChannels = apply(allChannels, next)
        channels = apply(channels, next)
        LiveTvSession.cachedChannels = apply(LiveTvSession.cachedChannels, next)
        lifecycleScope.launch {
            try {
                IptvApi.setFavorite(channel.id, next)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                allChannels = apply(allChannels, !next)
                channels = apply(channels, !next)
                LiveTvSession.cachedChannels = apply(LiveTvSession.cachedChannels, !next)
                android.widget.Toast.makeText(
                    this@LiveTvPlayerActivity,
                    "Favoriet opslaan lukt niet: ${e.message ?: "onbekende fout"}",
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    /** Lineup, groups and recents for the channel list, loaded in the background. */
    private fun loadPanelData() {
        lifecycleScope.launch {
            try {
                if (categories == null) {
                    categories = IptvApi.categories().also { LiveTvSession.cachedCategories = it }
                }
                if (LiveTvSession.cachedChannels.isEmpty()) {
                    allChannels = IptvApi.channels().also { LiveTvSession.cachedChannels = it }
                }
                recents = IptvApi.recents().also { LiveTvSession.cachedRecents = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The list still works with what is cached.
            }
        }
    }

    /** Records the playing channel as watched once it played [WATCHED_MILLIS]. */
    private fun startWatchTimer() {
        val channel = channels.getOrNull(index) ?: return
        if (watchedId == channel.id || watchJob?.isActive == true) return
        watchJob = lifecycleScope.launch {
            delay(WATCHED_MILLIS)
            watchedId = channel.id
            LiveTvSession.noteWatched(channel.id)
            recents = LiveTvSession.cachedRecents
            try {
                IptvApi.markWatched(channel.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Only history; an older server has no such endpoint.
            }
        }
    }

    /** Fetches the stream links of the channels above and below ahead of a zap. */
    private fun prefetchNeighbours() {
        prefetchJob?.cancel()
        val list = channels
        if (list.size < 2) return
        val ids = listOf(index + 1, index - 1)
            .map { list[((it % list.size) + list.size) % list.size] }
            // A DavyFlix Live channel has no link: tuning it starts a session.
            .filterNot { it.isLibrary }
            .map { it.id }
            .distinct()
        prefetchJob = lifecycleScope.launch {
            delay(PREFETCH_DELAY_MILLIS)
            for (id in ids) {
                if (LiveTvSession.cachedStream(id) != null) continue
                try {
                    LiveTvSession.putStream(IptvApi.stream(id))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // The zap fetches it then.
                }
            }
        }
    }

    private fun showOverlay() {
        overlayToken++
    }

    private fun typeDigit(digit: Int) {
        if (typedNumber.length >= 5) typedNumber = ""
        typedNumber += digit.toString()
        showOverlay()
        digitJob?.cancel()
        digitJob = lifecycleScope.launch {
            delay(DIGIT_TIMEOUT_MILLIS)
            val number = typedNumber.toIntOrNull()
            typedNumber = ""
            val target = channels.indexOfFirst { it.number == number }
            if (number != null && target >= 0) tune(target, debounce = false)
        }
    }

    private fun tune(target: Int, debounce: Boolean = true, keepRetries: Boolean = false) {
        val list = channels
        if (list.isEmpty()) return
        index = ((target % list.size) + list.size) % list.size
        val channel = list[index]
        if (watchedId != channel.id) {
            watchJob?.cancel()
            watchedId = null
        }
        prefetchJob?.cancel()
        if (!keepRetries) {
            // A zap or a manual retry starts with a full budget.
            reconnectJob?.cancel()
            reconnects = 0
            showOverlay()
        }
        stableJob?.cancel()
        everPlayed = false
        errorText = null
        buffering = true
        tuneJob?.cancel()
        tuneJob = lifecycleScope.launch {
            // Holding Channel Up only tunes where it stops.
            if (debounce) delay(TUNE_DEBOUNCE_MILLIS)
            try {
                if (channel.isLibrary) {
                    val p = player ?: return@launch
                    streamFromCache = false
                    val stream = IptvStream(channel.id, null, null, library = true)
                    currentStream = stream
                    LiveTvPreview.follow(channel, channels, stream, ts = false)
                    LiveTvFeed.playLibrary(this@LiveTvPlayerActivity, p, channel)
                    prefetchNeighbours()
                    return@launch
                }
                // A reconnect always takes a fresh link; a zap may use one fetched ahead.
                val cached = if (keepRetries) null else LiveTvSession.cachedStream(channel.id)
                if (keepRetries) LiveTvSession.forgetStream(channel.id)
                val stream = cached ?: IptvApi.stream(channel.id).also { LiveTvSession.putStream(it) }
                streamFromCache = cached != null
                currentStream = stream
                usingTs = stream.prefersTs
                swapped = false
                start(stream)
                prefetchNeighbours()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                player?.stop()
                if (keepRetries && reconnects < MAX_RECONNECTS) {
                    // Still reconnecting: the server or network may be back soon.
                    reconnectJob = null
                    reconnect(null)
                } else {
                    buffering = false
                    errorText = e.message ?: "Deze zender afspelen lukt niet."
                }
            }
        }
    }

    private fun start(stream: IptvStream) {
        val p = player ?: return
        if (stream.url(usingTs) == null) {
            LiveTvFeed.leave()
            p.stop()
            buffering = false
            errorText = "Deze zender heeft geen speelbare stream."
            return
        }
        channels.getOrNull(index)?.let { LiveTvPreview.follow(it, channels, stream, usingTs) }
        LiveTvFeed.playStream(p, stream, usingTs)
    }

    @Composable
    private fun PlayerScreen() {
        // Admin shows "Kijkt nu live: <zender>" (presence/DavyFlixPresence.kt).
        eu.dragowing.davyflix.presence.DavyFlixPresence.Report(
            eu.dragowing.davyflix.presence.DavyFlixPresence.watchingLive(channels.getOrNull(index)?.name),
        )
        var overlayVisible by remember { mutableStateOf(true) }
        var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(overlayToken) {
            overlayVisible = true
            nowMs = System.currentTimeMillis()
            delay(OVERLAY_MILLIS)
            overlayVisible = false
        }
        val swipeThreshold = with(LocalDensity.current) { 80.dp.toPx() }
        val rootFocus = remember { FocusRequester() }
        // Back to the picture: the root takes the remote again.
        LaunchedEffect(panel, panelOpen) {
            if (panel == Panel.None && !panelOpen) runCatching { rootFocus.requestFocus() }
        }
        var dragTotal by remember { mutableFloatStateOf(0f) }
        var clockMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(Unit) {
            while (true) {
                delay(30_000L)
                clockMs = System.currentTimeMillis()
            }
        }
        // TV remote: Back opens the channel list; see onTvBack.
        BackHandler(enabled = isTv && panel == Panel.None && !panelOpen && !actionsOpen) { onTvBack() }
        BackHandler(enabled = actionsOpen) {
            actionsOpen = false
            runCatching { rootFocus.requestFocus() }
        }

        // Opened from the Live TV preview: the picture grows out of the
        // preview's corner, and shrinks back into it on the way out.
        val zoom = remember { Animatable(if (fromRect != null) 0f else 1f) }
        var zoomRect by remember { mutableStateOf(fromRect) }
        LaunchedEffect(Unit) {
            if (fromRect != null) zoom.animateTo(1f, tween(ZOOM_IN_MILLIS, easing = FastOutSlowInEasing))
        }
        LaunchedEffect(exiting) {
            if (!exiting) return@LaunchedEffect
            panel = Panel.None
            panelOpen = false
            actionsOpen = false
            val target = LiveTvPreview.previewBounds ?: fromRect
            if (target != null) {
                zoomRect = target
                zoom.animateTo(0f, tween(ZOOM_OUT_MILLIS, easing = FastOutSlowInEasing))
            }
            finish()
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
        val zoomed = zoom.value >= 1f

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                // Behind a zooming picture the Live TV screen shows through.
                .drawBehind { drawRect(Color.Black.copy(alpha = zoom.value)) }
                .focusRequester(rootFocus)
                .focusable()
                .onPreviewKeyEvent { handleKey(it.nativeKeyEvent) }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            when {
                                panel != Panel.None -> panel = Panel.None
                                overlayVisible -> overlayVisible = false
                                else -> showOverlay()
                            }
                        },
                    )
                }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragStart = { dragTotal = 0f },
                        onDragEnd = {
                            when {
                                panel != Panel.None -> Unit
                                dragTotal < -swipeThreshold -> tune(index + 1)
                                dragTotal > swipeThreshold -> tune(index - 1)
                            }
                            dragTotal = 0f
                        },
                        onDragCancel = { dragTotal = 0f },
                        onVerticalDrag = { _, amount -> dragTotal += amount },
                    )
                },
        ) {
            AndroidView(
                factory = { context ->
                    PlayerView(context).apply {
                        useController = false
                        isFocusable = false
                        // Backs up FLAG_KEEP_SCREEN_ON: no screensaver while live TV plays.
                        keepScreenOn = true
                        // Pausing or rewinding loads another source: keep the last picture meanwhile.
                        setKeepContentOnPlayerReset(true)
                        player = this@LiveTvPlayerActivity.player
                        playerView = this
                        subtitleManager.applyAppearance(this, appearance)
                    }
                },
                // With the guide open the same player shrinks into its
                // top-right corner as a live preview; it never stops.
                modifier = when {
                    panel == Panel.Guide -> {
                        val (previewWidth, previewHeight) = guidePreviewSize(maxWidth)
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(GuidePreviewMargin)
                            .size(previewWidth, previewHeight)
                    }
                    zoomRect != null -> Modifier.layout { measurable, constraints ->
                        // Between the preview's rectangle (0) and full screen (1).
                        val r = zoomRect!!
                        val z = zoom.value
                        fun lerp(a: Int, b: Int) = (a + (b - a) * z).toInt()
                        val w = lerp(r.width(), constraints.maxWidth).coerceAtLeast(1)
                        val h = lerp(r.height(), constraints.maxHeight).coerceAtLeast(1)
                        val placeable = measurable.measure(Constraints.fixed(w, h))
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            placeable.place(lerp(r.left, 0), lerp(r.top, 0))
                        }
                    }
                    else -> Modifier.fillMaxSize()
                },
            )

            if (LiveTvFeed.waiting && errorText == null && zoomed) {
                val next = LiveTvFeed.waitingFor
                Text(
                    text = if (next != null) "Straks om ${LiveTv.time(next.startMs)}: ${next.title}" else "Het volgende programma begint zo",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(32.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xCC111217))
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                )
            } else if (buffering && errorText == null && zoomed) {
                CircularProgressIndicator(color = LiveTvAccent, modifier = Modifier.align(Alignment.Center))
            }

            errorText?.let { message ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(32.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xCC111217))
                        .padding(24.dp),
                ) {
                    Text(message, color = Color.White, style = MaterialTheme.typography.bodyLarge)
                    if (isTv) {
                        Text(
                            "Druk op OK om het opnieuw te proberen, of zap naar een andere zender.",
                            color = Color(0xFFB8BCC8),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else {
                        Button(onClick = { tune(index, debounce = false) }) { Text("Opnieuw proberen") }
                    }
                }
            }

            val channel = channels.getOrNull(index)
            AnimatedVisibility(
                visible = (overlayVisible || actionsOpen || LiveTvFeed.paused) && zoomed && !exiting && channel != null && panel == Panel.None,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (channel != null) {
                    ChannelOverlay(channel = channel, nowMs = nowMs)
                }
            }
            if (isTv && actionsOpen && zoomed && panel == Panel.None && channel != null) {
                TvActionRow(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 48.dp, bottom = 168.dp),
                    onCaptions = {
                        actionsOpen = false
                        panelOpen = true
                    },
                    onList = {
                        actionsOpen = false
                        openList()
                    },
                    onGuide = {
                        actionsOpen = false
                        openGuide()
                    },
                    onBackToGuide = if (fromRect != null) ({ zoomBackToGuide() }) else null,
                )
            }

            if (typedNumber.isNotEmpty()) {
                Text(
                    text = typedNumber,
                    color = Color.White,
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(32.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xCC111217))
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }

            if (panel == Panel.None) LiveCaptionText(liveText, appearance, isTv)

            when (panel) {
                Panel.List -> Box(Modifier.align(Alignment.CenterStart).fillMaxHeight()) {
                    val groups = remember(categories) {
                        listOf(PlayerGroup.Favorites, PlayerGroup.Recent, PlayerGroup.All) +
                            categories?.items.orEmpty()
                                .filter { it.channelCount > 0 }
                                .map { PlayerGroup.Category(it.id, it.name) }
                    }
                    ChannelListPanel(
                        isTv = isTv,
                        groups = groups,
                        group = listGroup,
                        channels = remember(listGroup, allChannels, recents) {
                            channelsOf(listGroup, allChannels, recents)
                        },
                        playingId = channels.getOrNull(index)?.id,
                        nowMs = clockMs,
                        onGroup = { listGroup = it },
                        onPick = ::pickFromList,
                        onToggleFavorite = ::toggleFavorite,
                        onCaptions = {
                            panel = Panel.None
                            panelOpen = true
                        },
                        onClose = { closePanel(byBack = true) },
                    )
                }
                Panel.Guide -> GuideOverlay(
                    isTv = isTv,
                    screenWidth = maxWidth,
                    channels = channels,
                    playing = channels.getOrNull(index),
                    nowMs = clockMs,
                    onPlay = ::pickFromGuide,
                    onToggleFavorite = ::toggleFavorite,
                    onClose = { closePanel(byBack = true) },
                )
                Panel.None -> Unit
            }

            if (panelOpen) {
                Box(Modifier.align(Alignment.CenterEnd)) {
                    CaptionsPanel(
                        isTv = isTv,
                        tracks = textTracks,
                        choice = captionChoice,
                        liveMessage = liveMessage,
                        liveLanguage = liveLanguage,
                        appearance = customAppearance,
                        matchSystem = matchSystem,
                        onChoice = ::chooseCaptions,
                        onLiveLanguage = ::changeLiveLanguage,
                        onAppearance = ::editAppearance,
                        onMatchSystem = ::updateMatchSystem,
                        onClose = {
                            panelOpen = false
                            runCatching { rootFocus.requestFocus() }
                        },
                    )
                }
            }
        }
    }

    @Composable
    private fun ChannelOverlay(channel: IptvChannel, nowMs: Long) {
        Box(Modifier.fillMaxSize()) {
            if (!isTv) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color(0xAA000000), Color.Transparent)))
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { finish() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Terug", tint = Color.White)
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { openList() }) {
                        Icon(Icons.AutoMirrored.Filled.List, contentDescription = "Zenderlijst", tint = Color.White)
                    }
                    IconButton(onClick = { openGuide() }) {
                        Icon(Icons.Filled.DateRange, contentDescription = "Tv-gids", tint = Color.White)
                    }
                    IconButton(onClick = { panelOpen = true }) {
                        Icon(Icons.Outlined.ClosedCaption, contentDescription = "Ondertiteling", tint = Color.White)
                    }
                    IconButton(onClick = { tune(index - 1) }) {
                        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Vorige zender", tint = Color.White)
                    }
                    IconButton(onClick = { tune(index + 1) }) {
                        Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Volgende zender", tint = Color.White)
                    }
                }
            }

            if (!isTv && LiveTvFeed.canShift) {
                PhoneShiftRow(
                    modifier = Modifier.align(Alignment.Center),
                    onUsed = { showOverlay() },
                )
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000))))
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = if (isTv) 48.dp else 20.dp, vertical = if (isTv) 32.dp else 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChannelLogo(channel, size = if (isTv) 96.dp else 64.dp)
                Spacer(Modifier.width(20.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LiveBadge(behindSeconds = LiveTvFeed.behindSeconds, live = LiveTvFeed.isLive)
                        Spacer(Modifier.width(10.dp))
                        if (channel.number > 0) {
                            Text(
                                text = channel.number.toString(),
                                color = LiveTvAccent,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.width(10.dp))
                        }
                        Text(
                            text = channel.name,
                            color = Color.White,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val (now, next) = channel.nowAndNext(nowMs)
                    if (now != null) {
                        Text(
                            text = "Nu: ${now.title}  ·  ${LiveTv.timeRange(now)}",
                            color = Color.White,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        LinearProgressIndicator(
                            progress = { now.progress(nowMs) },
                            color = LiveTvAccent,
                            trackColor = Color(0x55FFFFFF),
                            modifier = Modifier
                                .fillMaxWidth(0.6f)
                                .height(3.dp),
                        )
                    } else {
                        Text("Geen programma-info", color = Color(0xFFB8BCC8), style = MaterialTheme.typography.bodyMedium)
                    }
                    if (next != null) {
                        Text(
                            text = "Straks ${LiveTv.time(next.startMs)}: ${next.title}",
                            color = Color(0xFFB8BCC8),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (isTv) {
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (channels.size > 1) {
                            Text(
                                text = "${index + 1} / ${channels.size}",
                                color = Color(0xFF9DA2AE),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                        Text(
                            "OK: gids  ·  ◀ zenderlijst  ·  ▲▼ zappen",
                            color = Color(0xFF9DA2AE),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
    }
}

/**
 * TV: the buttons on the info bar (Right or Info), so subtitles, the channel
 * list and the guide are a D-pad press away. The first button takes focus.
 */
@Composable
private fun TvActionRow(
    modifier: Modifier,
    onCaptions: () -> Unit,
    onList: () -> Unit,
    onGuide: () -> Unit,
    onBackToGuide: (() -> Unit)?,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(50)
        runCatching { first.requestFocus() }
    }
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (LiveTvFeed.canShift) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                TvActionButton(
                    if (LiveTvFeed.paused) "Afspelen" else "Pauze",
                    if (LiveTvFeed.paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                    { LiveTvFeed.togglePause() },
                )
                TvActionButton("30 s terug", Icons.Filled.Replay30, { LiveTvFeed.rewind(LiveTvFeed.STEP_SECONDS) })
                TvActionButton("30 s vooruit", Icons.Filled.Forward30, { LiveTvFeed.rewind(-LiveTvFeed.STEP_SECONDS) })
                if (LiveTvFeed.canRestart) {
                    TvActionButton("Vanaf het begin", Icons.Filled.SkipPrevious, { LiveTvFeed.restart() })
                }
                // Always there: a button that goes away under the D-pad takes the focus along.
                TvActionButton("Naar live", Icons.Filled.LiveTv, { LiveTvFeed.goLive() })
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TvActionButton("Ondertiteling (CC)", Icons.Outlined.ClosedCaption, onCaptions, Modifier.focusRequester(first))
            TvActionButton("Zenderlijst", Icons.AutoMirrored.Filled.List, onList)
            TvActionButton("Tv-gids", Icons.Filled.DateRange, onGuide)
            if (onBackToGuide != null) {
                TvActionButton("Klein beeld", Icons.Filled.KeyboardArrowDown, onBackToGuide)
            }
        }
    }
}

/** Phone: pause, 30 seconds back and on, from the start and back to live, in the middle of the picture. */
@Composable
private fun PhoneShiftRow(modifier: Modifier, onUsed: () -> Unit) {
    @Composable
    fun ShiftButton(
        label: String,
        icon: androidx.compose.ui.graphics.vector.ImageVector,
        enabled: Boolean = true,
        size: androidx.compose.ui.unit.Dp = 48.dp,
        onClick: () -> Unit,
    ) {
        IconButton(
            onClick = {
                onClick()
                onUsed()
            },
            enabled = enabled,
            modifier = Modifier
                .size(size)
                .background(Color(0x80000000), CircleShape),
        ) {
            Icon(icon, contentDescription = label, tint = if (enabled) Color.White else Color(0x66FFFFFF))
        }
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
        if (LiveTvFeed.canRestart) {
            ShiftButton("Vanaf het begin", Icons.Filled.SkipPrevious) { LiveTvFeed.restart() }
        }
        ShiftButton("30 seconden terug", Icons.Filled.Replay30) { LiveTvFeed.rewind(LiveTvFeed.STEP_SECONDS) }
        ShiftButton(
            if (LiveTvFeed.paused) "Afspelen" else "Pauze",
            if (LiveTvFeed.paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
            size = 64.dp,
        ) { LiveTvFeed.togglePause() }
        ShiftButton("30 seconden vooruit", Icons.Filled.Forward30, enabled = !LiveTvFeed.isLive) {
            LiveTvFeed.rewind(-LiveTvFeed.STEP_SECONDS)
        }
        ShiftButton("Naar live", Icons.Filled.LiveTv, enabled = !LiveTvFeed.isLive) { LiveTvFeed.goLive() }
    }
}

@Composable
private fun TvActionButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    androidx.compose.material3.Surface(
        onClick = onClick,
        interactionSource = interaction,
        shape = RoundedCornerShape(24.dp),
        color = if (focused) Color.White else Color(0xCC16181F),
        contentColor = if (focused) Color(0xFF111217) else Color.White,
        border = if (focused) null else androidx.compose.foundation.BorderStroke(1.dp, Color(0x33FFFFFF)),
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}
