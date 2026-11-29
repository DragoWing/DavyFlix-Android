package eu.dragowing.davyflix.livetv

import android.content.Context
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.ui.PlayerView
import org.koin.core.context.GlobalContext
import org.siloserver.silo.common.player.SubtitleManager
import org.siloserver.silo.common.settings.PlayerSettingsStore
import org.siloserver.silo.model.settings.SubtitleAppearance
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Full-screen live player for one IPTV channel.
 *
 * - Plays the server's HLS URL and falls back to MPEG-TS when HLS fails
 *   before it ever played.
 * - Re-tunes by itself (fresh stream link, backoff, capped retries) when a
 *   playing stream ends or errors: a live stream never ends on its own, so
 *   that means the provider dropped the connection or the session expired.
 * - Zapping: Channel Up/Down and D-pad up/down on the remote, number keys to
 *   type a channel number, swipe up/down (or the arrows in the overlay) on a
 *   phone. It walks the list as filtered on the Live TV screen.
 * - A mini overlay with logo, name and now/next shows for a few seconds after
 *   every zap, and on OK, left/right or a tap.
 * - Subtitles: OK while the overlay shows, Menu or the Captions key (TV), or
 *   the CC button (phone) opens a panel with the stream's text tracks
 *   (DVB, CEA-608/708, WebVTT), Live Captions, and the text style. Cues are
 *   styled with the profile's subtitle appearance, or the system caption
 *   style (CaptioningManager) when the viewer picks that.
 */
@OptIn(markerClass = [UnstableApi::class])
class LiveTvPlayerActivity : ComponentActivity() {

    companion object {
        const val EXTRA_CHANNEL_ID = "eu.dragowing.davyflix.livetv.CHANNEL_ID"
        private const val OVERLAY_MILLIS = 4_000L
        private const val TUNE_DEBOUNCE_MILLIS = 250L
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

    private var channels by mutableStateOf<List<IptvChannel>>(emptyList())
    private var index by mutableIntStateOf(0)
    private var overlayToken by mutableIntStateOf(0)
    private var buffering by mutableStateOf(true)
    private var errorText by mutableStateOf<String?>(null)
    private var typedNumber by mutableStateOf("")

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
    private var tuneJob: Job? = null
    private var digitJob: Job? = null
    private var reconnectJob: Job? = null
    private var stableJob: Job? = null
    private var reconnects = 0
    private var everPlayed = false

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            buffering = playbackState == Player.STATE_BUFFERING
            when (playbackState) {
                Player.STATE_READY -> {
                    errorText = null
                    everPlayed = true
                    stableJob?.cancel()
                    stableJob = lifecycleScope.launch {
                        delay(STABLE_MILLIS)
                        reconnects = 0
                    }
                }
                // A live stream only ends when the provider closed it.
                Player.STATE_ENDED -> reconnect(null)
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
            val stream = currentStream
            if (!everPlayed && !usingTs && stream?.tsUrl != null) {
                // HLS did not work for this channel: try the raw MPEG-TS stream.
                usingTs = true
                start(stream)
                return
            }
            reconnect(error)
        }
    }

    /**
     * Tunes the same channel again with a fresh stream link after a drop,
     * waiting longer each time, and shows the error once the budget is spent.
     */
    private fun reconnect(error: PlaybackException?) {
        if (reconnectJob?.isActive == true) return
        stableJob?.cancel()
        if (reconnects >= MAX_RECONNECTS) {
            buffering = false
            errorText = "Afspelen mislukt" + (error?.message?.let { ": $it" } ?: ".")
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
        if (!isTv) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        // The audio sink taps decoded PCM for Live Captions; TS streams expose
        // CEA-608 captions even without a caption descriptor in the PMT.
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioOutputPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
                .setAudioProcessors(arrayOf(captions.processor))
                .build()
        }
        val extractors = DefaultExtractorsFactory().setTsSubtitleFormats(
            listOf(Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_CEA608).build()),
        )
        player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this, extractors))
            .build()
            .also {
                it.playWhenReady = true
                it.addListener(listener)
            }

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
        setContent { LiveTvTheme { PlayerScreen() } }

        if (channels.isEmpty()) {
            // The process was recreated: load the list again.
            lifecycleScope.launch {
                try {
                    val loaded = LiveTvSession.cachedChannels.ifEmpty { IptvApi.channels() }
                    LiveTvSession.zapList = loaded
                    channels = loaded
                    tune(loaded.indexOfFirst { it.id == channelId }.coerceAtLeast(0), debounce = false)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    buffering = false
                    errorText = e.message ?: "Zenders laden lukt niet."
                }
            }
        } else {
            tune(channels.indexOfFirst { it.id == channelId }.coerceAtLeast(0), debounce = false)
        }

        // Keep now/next in the overlay current.
        lifecycleScope.launch {
            while (true) {
                delay(GUIDE_REFRESH_MILLIS)
                try {
                    val fresh = IptvApi.channels().associateBy { it.id }
                    channels = channels.map { fresh[it.id] ?: it }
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
        if (wasStopped) {
            wasStopped = false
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
        player?.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        captions.stop()
        tuneJob?.cancel()
        digitJob?.cancel()
        reconnectJob?.cancel()
        stableJob?.cancel()
        player?.removeListener(listener)
        player?.release()
        player = null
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
    private fun handleKey(event: KeyEvent, overlayVisible: Boolean): Boolean {
        // The panel takes the D-pad while it is open.
        if (panelOpen) return false
        if (event.action != KeyEvent.ACTION_DOWN) return false
        when (event.keyCode) {
            KeyEvent.KEYCODE_CAPTIONS, KeyEvent.KEYCODE_MENU -> {
                panelOpen = true
                return true
            }
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_PAGE_UP -> {
                tune(index + 1)
                return true
            }
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> {
                tune(index - 1)
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (event.repeatCount == 0) {
                    when {
                        errorText != null -> tune(index, debounce = false)
                        // A second OK while the overlay shows opens subtitles.
                        overlayVisible -> panelOpen = true
                        else -> showOverlay()
                    }
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_GUIDE -> {
                showOverlay()
                return true
            }
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> {
                typeDigit(event.keyCode - KeyEvent.KEYCODE_0)
                return true
            }
        }
        return false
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
                val stream = IptvApi.stream(channel.id)
                currentStream = stream
                usingTs = stream.hlsUrl == null
                start(stream)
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
        val url = if (usingTs) stream.tsUrl else stream.hlsUrl ?: stream.tsUrl
        if (url == null) {
            p.stop()
            buffering = false
            errorText = "Deze zender heeft geen speelbare stream."
            return
        }
        val mime = if (url == stream.hlsUrl) MimeTypes.APPLICATION_M3U8 else MimeTypes.VIDEO_MP2T
        p.setMediaItem(MediaItem.Builder().setUri(url).setMimeType(mime).build())
        p.prepare()
        p.play()
    }

    @Composable
    private fun PlayerScreen() {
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
        LaunchedEffect(Unit) { runCatching { rootFocus.requestFocus() } }
        var dragTotal by remember { mutableFloatStateOf(0f) }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .focusRequester(rootFocus)
                .focusable()
                .onPreviewKeyEvent { handleKey(it.nativeKeyEvent, overlayVisible) }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            if (overlayVisible) overlayVisible = false else showOverlay()
                        },
                    )
                }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragStart = { dragTotal = 0f },
                        onDragEnd = {
                            when {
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
                        player = this@LiveTvPlayerActivity.player
                        playerView = this
                        subtitleManager.applyAppearance(this, appearance)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )

            if (buffering && errorText == null) {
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
                visible = overlayVisible && channel != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (channel != null) {
                    ChannelOverlay(channel = channel, nowMs = nowMs)
                }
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

            LiveCaptionText(liveText, appearance, isTv)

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
                        Text(
                            text = "LIVE",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(LiveTvLive)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.ClosedCaption, contentDescription = null, tint = Color(0xFF9DA2AE))
                            Spacer(Modifier.width(6.dp))
                            Text("OK: ondertiteling", color = Color(0xFF9DA2AE), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }
}
