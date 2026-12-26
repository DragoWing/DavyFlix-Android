package eu.dragowing.davyflix.livetv

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.nio.ByteBuffer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The live preview of the Android TV app, like an IPTV box: one process-wide
 * player that shows the chosen channel in the corner of the Live TV screen
 * and keeps playing, as a mini player in the bottom-right corner, while the
 * viewer browses the rest of the app ([LiveTvMiniPlayer]).
 *
 * It stops when the full-screen Live TV player or the app's own video player
 * starts, when the app goes to the background, or on Play/Pause or Stop.
 */
@OptIn(markerClass = [UnstableApi::class])
object LiveTvPreview {
    /** The channel playing in the preview, or null when it is stopped. */
    var channel by mutableStateOf<IptvChannel?>(null)
        private set

    var buffering by mutableStateOf(false)
        private set

    var errorText by mutableStateOf<String?>(null)
        private set

    /** The list the preview zaps through with Channel Up/Down. */
    private var zapList: List<IptvChannel> = emptyList()

    private var player: ExoPlayer? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tuneJob: Job? = null
    private var stream: IptvStream? = null
    private var usingTs = false

    /** The other transport was tried after the first one failed. */
    private var swapped = false
    private var fromCache = false
    private var everPlayed = false
    private var retries = 0
    private var startedActivities = 0
    private var tracking = false

    /** True while the full-screen player drives the shared player. */
    private var fullscreenOwned = false

    /** Where the preview sits on screen (window pixels), for the zoom to full screen. */
    @Volatile
    internal var previewBounds: android.graphics.Rect? = null

    /**
     * Receives the decoded PCM (Live Captions in the full-screen player). The
     * last format is replayed to a sink that attaches later.
     */
    @Volatile
    internal var audioTap: TeeAudioProcessor.AudioBufferSink? = null
        set(value) {
            field = value
            val (rate, channels, encoding) = lastFormat
            if (value != null && rate > 0) value.flush(rate, channels, encoding)
        }

    @Volatile
    private var lastFormat = Triple(0, 0, C.ENCODING_INVALID)

    private val forwardingTap = object : TeeAudioProcessor.AudioBufferSink {
        override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
            lastFormat = Triple(sampleRateHz, channelCount, encoding)
            audioTap?.flush(sampleRateHz, channelCount, encoding)
        }

        override fun handleBuffer(buffer: ByteBuffer) {
            audioTap?.handleBuffer(buffer)
        }
    }

    val isActive: Boolean get() = channel != null

    /** The player, for a [PlayerView]; null while nothing plays. */
    internal fun player(): ExoPlayer? = player

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (fullscreenOwned) return
            buffering = playbackState == Player.STATE_BUFFERING
            when (playbackState) {
                Player.STATE_READY -> {
                    everPlayed = true
                    errorText = null
                    retries = 0
                }
                Player.STATE_ENDED -> if (!LiveTvFeed.onEnded()) retry()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (fullscreenOwned) return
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
            val s = stream
            if (!everPlayed && fromCache && s != null) {
                fromCache = false
                LiveTvSession.forgetStream(s.channelId)
                channel?.let { tune(it, fresh = true) }
                return
            }
            if (!everPlayed && !swapped && s?.url(!usingTs) != null) {
                swapped = true
                usingTs = !usingTs
                start(s)
                return
            }
            retry(error.message)
        }
    }

    /** Plays [channel] in the preview; [list] is what Channel Up/Down walks through. */
    fun play(context: Context, channel: IptvChannel, list: List<IptvChannel>) {
        track(context)
        zapList = list.ifEmpty { listOf(channel) }
        if (this.channel?.id == channel.id && player != null && errorText == null) return
        retries = 0
        tune(channel, fresh = false, context = context)
    }

    /** Zaps the preview [delta] channels through its list. */
    fun zap(context: Context, delta: Int) {
        val current = channel ?: return
        val list = zapList
        if (list.isEmpty()) return
        val index = list.indexOfFirst { it.id == current.id }.coerceAtLeast(0)
        val next = list[((index + delta) % list.size + list.size) % list.size]
        play(context, next, list)
    }

    /**
     * The full-screen player takes over the same player, so the picture goes
     * on without loading again. The preview stops handling errors meanwhile.
     */
    internal fun takeOver(context: Context): ExoPlayer {
        track(context)
        tuneJob?.cancel()
        fullscreenOwned = true
        return ensurePlayer(context)
    }

    /** The full-screen player tuned [channel]; the preview follows it. */
    internal fun follow(channel: IptvChannel, list: List<IptvChannel>, stream: IptvStream, ts: Boolean) {
        this.channel = channel
        zapList = list.ifEmpty { listOf(channel) }
        this.stream = stream
        usingTs = ts
        errorText = null
    }

    /** The stream the shared player plays, for a full-screen player that adopts it. */
    internal fun currentStream(): IptvStream? = stream

    /** The full-screen player let go: back to the preview, or stop. */
    internal fun release(handBack: Boolean) {
        if (!fullscreenOwned) return
        fullscreenOwned = false
        LiveTvFeed.onTrouble = ::retry
        val p = player
        if (!handBack || p == null || channel == null) {
            stop()
            return
        }
        buffering = p.playbackState == Player.STATE_BUFFERING
        everPlayed = true
        retries = 0
        if (p.playbackState == Player.STATE_IDLE || p.playbackState == Player.STATE_ENDED) {
            channel?.let { tune(it, fresh = true) }
        }
    }

    /** Stops the preview and frees the player. */
    fun stop() {
        fullscreenOwned = false
        tuneJob?.cancel()
        LiveTvFeed.leave()
        player?.removeListener(listener)
        player?.release()
        player = null
        channel = null
        stream = null
        buffering = false
        errorText = null
    }

    /** The list the preview was started from, for the full-screen player. */
    fun zapList(): List<IptvChannel> = zapList

    private var appContext: Context? = null

    private fun ensurePlayer(context: Context): ExoPlayer {
        appContext = context.applicationContext
        player?.let { return it }
        val extractors = DefaultExtractorsFactory().setTsSubtitleFormats(
            listOf(Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_CEA608).build()),
        )
        // Start after one second of buffer, like the full-screen player.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 50_000, 1_000, 2_000)
            .build()
        // The audio sink taps decoded PCM for Live Captions.
        // FFmpeg only takes the audio the device has no decoder for (AC-3, DTS).
        val renderers = object : DefaultRenderersFactory(context.applicationContext) {
            init {
                setExtensionRendererMode(EXTENSION_RENDERER_MODE_ON)
            }

            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioOutputPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
                .setAudioProcessors(arrayOf(TeeAudioProcessor(forwardingTap)))
                .build()
        }
        return ExoPlayer.Builder(context.applicationContext, renderers)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(context.applicationContext, extractors))
            .build()
            .also {
                it.playWhenReady = true
                it.addListener(listener)
                player = it
            }
    }

    private fun tune(target: IptvChannel, fresh: Boolean, context: Context? = null) {
        val ctx = context
        if (player == null && ctx == null) return
        if (ctx != null) ensurePlayer(ctx)
        channel = target
        everPlayed = false
        errorText = null
        buffering = true
        LiveTvFeed.onTrouble = ::retry
        tuneJob?.cancel()
        tuneJob = scope.launch {
            try {
                if (target.isLibrary) {
                    val p = player ?: return@launch
                    fromCache = false
                    stream = IptvStream(target.id, null, null, library = true)
                    LiveTvFeed.playLibrary(ctx ?: appContext ?: return@launch, p, target)
                    return@launch
                }
                val cached = if (fresh) null else LiveTvSession.cachedStream(target.id)
                if (fresh) LiveTvSession.forgetStream(target.id)
                val s = cached ?: IptvApi.stream(target.id).also { LiveTvSession.putStream(it) }
                fromCache = cached != null
                stream = s
                usingTs = s.prefersTs
                swapped = false
                start(s)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LiveTvFeed.leave()
                player?.stop()
                buffering = false
                errorText = e.message ?: "Deze zender afspelen lukt niet."
            }
        }
    }

    private fun start(s: IptvStream) {
        val p = player ?: return
        if (s.url(usingTs) == null) {
            LiveTvFeed.leave()
            p.stop()
            buffering = false
            errorText = "Deze zender heeft geen speelbare stream."
            return
        }
        LiveTvFeed.playStream(p, s, usingTs)
    }

    /** A dropped stream: tune again with a fresh link, a few times. */
    private fun retry(message: String? = null) {
        val target = channel ?: return
        if (retries >= 3) {
            buffering = false
            errorText = "Afspelen mislukt" + (message?.let { ": $it" } ?: ".")
            return
        }
        retries++
        buffering = true
        tuneJob?.cancel()
        tuneJob = scope.launch {
            delay(1_000L shl retries)
            tune(target, fresh = true)
        }
    }

    /** Stops the preview once no activity of the app is visible any more. */
    private fun track(context: Context) {
        if (tracking) return
        val app = context.applicationContext as? Application ?: return
        tracking = true
        // The caller's activity is already started.
        startedActivities = 1
        app.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityStarted(activity: Activity) {
                    startedActivities++
                }

                override fun onActivityStopped(activity: Activity) {
                    startedActivities = (startedActivities - 1).coerceAtLeast(0)
                    if (startedActivities == 0) stop()
                }

                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
                override fun onActivityResumed(activity: Activity) = Unit
                override fun onActivityPaused(activity: Activity) = Unit
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
                override fun onActivityDestroyed(activity: Activity) = Unit
            },
        )
    }

    /**
     * Remote keys for the mini player while the rest of the app has focus:
     * Play/Pause or Stop closes it, Channel Up/Down zaps, Guide or TV opens
     * Live TV. Every other key goes to the app.
     */
    internal fun handleAppKey(context: Context, keyCode: Int): Boolean {
        if (!isActive) return false
        return when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_MEDIA_STOP,
            -> {
                stop()
                true
            }
            KeyEvent.KEYCODE_CHANNEL_UP -> {
                zap(context, 1)
                true
            }
            KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                zap(context, -1)
                true
            }
            KeyEvent.KEYCODE_GUIDE, KeyEvent.KEYCODE_TV -> {
                LiveTv.open(context)
                true
            }
            else -> false
        }
    }
}

/**
 * Key handling for the mini player, applied to the TV app's root (see
 * [LiveTvMiniPlayer]).
 */
@Composable
fun liveTvMiniKeys(): Modifier {
    val context = LocalContext.current
    return Modifier.onPreviewKeyEvent { event ->
        event.type == KeyEventType.KeyDown && LiveTvPreview.handleAppKey(context, event.key.nativeKeyCode)
    }
}

/**
 * The preview's video, for the corner of the Live TV screen. The player moves
 * to whichever of these views is on the resumed screen.
 */
@OptIn(markerClass = [UnstableApi::class])
@Composable
internal fun LiveTvPreviewVideo(modifier: Modifier = Modifier) {
    var view by remember { mutableStateOf<PlayerView?>(null) }
    val channel = LiveTvPreview.channel
    LifecycleResumeEffect(view, channel != null) {
        view?.player = LiveTvPreview.player()
        // A channel in the preview or mini player keeps the TV awake, like
        // the full player; no channel lets the screensaver start as usual.
        view?.keepScreenOn = channel != null
        onPauseOrDispose {
            view?.player = null
            view?.keepScreenOn = false
        }
    }
    AndroidView(
        factory = { context ->
            PlayerView(context).apply {
                useController = false
                isFocusable = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                setKeepContentOnPlayerReset(true)
                view = this
            }
        },
        modifier = modifier,
    )
}

/**
 * The mini player in the bottom-right corner of the TV app while a Live TV
 * channel plays in the preview. Not focusable, so browsing works as before;
 * the remote's Play/Pause or Stop closes it (see [liveTvMiniKeys]).
 */
@Composable
fun LiveTvMiniPlayer(modifier: Modifier = Modifier) {
    val channel = LiveTvPreview.channel ?: return
    LiveTvTheme {
        Column(
            modifier = modifier
                .padding(24.dp)
                .width(320.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black)
                .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(12.dp)),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f),
            ) {
                LiveTvPreviewVideo(Modifier.fillMaxSize())
                if (LiveTvPreview.buffering && LiveTvPreview.errorText == null) {
                    CircularProgressIndicator(
                        color = LiveTvAccent,
                        strokeWidth = 3.dp,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(32.dp),
                    )
                }
                LiveTvPreview.errorText?.let {
                    Text(
                        it,
                        color = Color.White,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(12.dp),
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xFF16181F), Color(0xFF0B0C10))))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                LiveBadge()
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = buildString {
                            if (channel.number > 0) append(channel.number).append("  ")
                            append(channel.name)
                        },
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "⏯ stoppen  ·  Live-tab: groot beeld",
                        color = Color(0x99FFFFFF),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
