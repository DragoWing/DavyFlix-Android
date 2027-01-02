package eu.dragowing.davyflix.livetv

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.context.GlobalContext
import org.siloserver.silo.common.di.PLAYER_HTTP_DATA_SOURCE_FACTORY_QUALIFIER
import org.siloserver.silo.common.player.AuthenticatedDataSourceFactory
import org.siloserver.silo.common.player.PlaybackCapabilityDetector
import org.siloserver.silo.common.player.resolvePlaybackStreamUrl
import org.siloserver.silo.model.playback.ClientCodecCapabilities
import org.siloserver.silo.model.playback.ClientPlaybackContext
import org.siloserver.silo.model.playback.DeliverySubtitleCapabilities
import org.siloserver.silo.model.playback.LAYOUT_AWARE_PASSTHROUGH_FEATURE
import org.siloserver.silo.model.playback.PLAYBACK_PLAN_V3_FEATURE
import org.siloserver.silo.model.playback.PlaybackDecisionResponseV3
import org.siloserver.silo.model.playback.PlaybackDelivery
import org.siloserver.silo.model.playback.PlaybackFailureV3
import org.siloserver.silo.model.playback.PlaybackPlanV3
import org.siloserver.silo.model.playback.PlaybackReplanRequestV3
import org.siloserver.silo.model.playback.PlaybackStartRequestV3
import org.siloserver.silo.model.playback.PlaybackStreamProtocol
import org.siloserver.silo.model.playback.PlaybackV3Validation
import org.siloserver.silo.model.playback.ProgressPersistenceV3
import org.siloserver.silo.model.playback.QUALITY_ORIGINAL_V3
import org.siloserver.silo.model.playback.SubtitleFidelityPreference
import org.siloserver.silo.model.playback.validateForMedia3
import org.siloserver.silo.network.ApiResult
import org.siloserver.silo.network.TokenManager
import org.siloserver.silo.repository.PlaybackRepository

/**
 * What the shared Live player ([LiveTvPreview], [LiveTvPlayerActivity]) plays,
 * and where the viewer is in it. Two kinds of channel:
 *
 * - An IPTV channel plays the server's stream. While its MPEG-TS stream runs,
 *   the server keeps the last half hour; pausing and rewinding switch to that
 *   recording ([IptvStream.timeshiftUrl]) and "live" switches back.
 * - A DavyFlix Live channel (built from the library) asks the server what is
 *   on and how far in it is, and plays that title from there with an ordinary
 *   playback session, so AIOStreams versions and transcoding work as on a
 *   title's page. Progress is client-owned: a channel never changes the
 *   profile's history or resume points. At the end of a programme the next one
 *   starts. Same rules as `web/src/livetv/libraryChannel.ts` in the server fork.
 *
 * Main thread only.
 */
@OptIn(markerClass = [UnstableApi::class])
internal object LiveTvFeed {
    /** Rewind and fast-forward step. */
    const val STEP_SECONDS = 30L

    /** Closer to live than this shows as live. */
    private const val LIVE_MARGIN_SECONDS = 6L
    private const val HEARTBEAT_MILLIS = 10_000L

    /** A title that runs a little past its slot may finish. */
    private const val OVERRUN_SECONDS = 90.0

    /** A programme that follows on within this time starts at its beginning. */
    private const val FOLLOW_ON_SECONDS = 120.0

    /** The next programme gets its session this long before the current one ends. */
    private const val PREPARE_SECONDS = 30.0
    private const val PREPARE_WAIT_MILLIS = 15_000L

    /** Other ways to play the same title before it is started afresh. */
    private const val MAX_REPLANS = 2
    private const val SIDECAR_ID = "davyflix-sidecar-"

    /** The channel can pause and rewind now. */
    var canShift by mutableStateOf(false)
        private set
    var paused by mutableStateOf(false)
        private set

    /** Seconds behind live; 0 is live. */
    var behindSeconds by mutableLongStateOf(0L)
        private set

    /** How far back the viewer can go, in seconds behind live. */
    var maxBehindSeconds by mutableLongStateOf(0L)
        private set

    /** The title on a DavyFlix Live channel can start over. */
    var canRestart by mutableStateOf(false)
        private set

    /** The title ended before its slot: the next one starts later. */
    var waiting by mutableStateOf(false)
        private set
    var waitingFor by mutableStateOf<IptvProgramme?>(null)
        private set

    val isLive: Boolean get() = behindSeconds < LIVE_MARGIN_SECONDS && !paused

    /** Tunes the channel again after this feed could not go on by itself. */
    var onTrouble: ((String?) -> Unit)? = null

    private class Running(
        val plan: PlaybackPlanV3,
        val sessionId: String,
        val attemptId: String,
        val attemptedKeys: List<String>,
        val capabilities: ClientCodecCapabilities,
        val context: ClientPlaybackContext,
        val profileId: String,
    )

    private class Airing(val info: LiveOnAir, val askedAt: Long) {
        val livePosition: Double
            get() = info.startPosition + (SystemClock.elapsedRealtime() - askedAt) / 1000.0
        val slotSeconds: Double
            get() = info.programme?.let { (it.endMs - it.startMs) / 1000.0 } ?: Double.MAX_VALUE
    }

    /** The next programme's session, started while the current one still plays. */
    private class Prepared(val startMs: Long, val fileId: Int, val session: Running)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var player: ExoPlayer? = null
    private var appContext: Context? = null
    private var ticker: Job? = null
    private var job: Job? = null
    private var stopping: Job? = null

    // DavyFlix Live channel.
    private var channelId: String? = null
    private var airing: Airing? = null
    private var running: Running? = null
    private var replans = 0
    private var lastBeat = 0L
    private var audioPicked = false
    private var prepared: Prepared? = null
    private var preparing: Job? = null

    /** The programme that ran when the next one was asked for; asked once. */
    private var preparedAfter: Long? = null
    private var lastPreparedBeat = 0L

    // IPTV channel.
    private var stream: IptvStream? = null
    private var shifted = false
    private var pendingBehind: Long? = null

    private val repository: PlaybackRepository get() = GlobalContext.get().get()
    private val detector: PlaybackCapabilityDetector get() = GlobalContext.get().get()
    private val tokens: TokenManager get() = GlobalContext.get().get()

    private val listener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            paused = !playWhenReady
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            seekToPendingBehind()
        }

        override fun onTracksChanged(tracks: Tracks) {
            pickAudio(tracks)
        }
    }

    // --- loading -------------------------------------------------------------

    /** Plays [stream] live from the provider. */
    fun playStream(player: ExoPlayer, stream: IptvStream, ts: Boolean) {
        reset()
        bind(player)
        this.stream = stream
        loadLive(stream, ts)
    }

    private fun loadLive(stream: IptvStream, ts: Boolean) {
        val p = player ?: return
        shifted = false
        pendingBehind = null
        behindSeconds = 0
        val timeshift = ts && stream.timeshiftUrl != null
        canShift = timeshift
        // The recording fills from the moment the channel is tuned.
        maxBehindSeconds = if (timeshift) max(maxBehindSeconds, STEP_SECONDS) else 0
        val url = stream.url(ts) ?: return
        val mime = if (ts) MimeTypes.VIDEO_MP2T else MimeTypes.APPLICATION_M3U8
        p.setMediaItem(MediaItem.Builder().setUri(url).setMimeType(mime).build())
        p.prepare()
        p.play()
    }

    /** Switches the IPTV channel to the server's recording, [behind] seconds back. */
    private fun loadTimeshift(behind: Long, play: Boolean) {
        val p = player ?: return
        val s = stream ?: return
        val url = s.timeshiftUrl ?: return
        shifted = true
        pendingBehind = behind
        behindSeconds = behind
        val live = MediaItem.LiveConfiguration.Builder()
            .setTargetOffsetMs(behind * 1000)
            // The viewer chose to be behind: never catch up by playing faster.
            .setMinPlaybackSpeed(1f)
            .setMaxPlaybackSpeed(1f)
            .build()
        p.setMediaItem(
            MediaItem.Builder()
                .setUri(url)
                .setMimeType(MimeTypes.APPLICATION_M3U8)
                .setLiveConfiguration(live)
                .build(),
        )
        p.playWhenReady = play
        p.prepare()
    }

    /**
     * The recording's end is "now", so the place is counted from there. That
     * does not depend on the clock of the device.
     */
    private fun seekToPendingBehind() {
        val behind = pendingBehind ?: return
        val p = player ?: return
        if (!shifted || p.currentTimeline.isEmpty) return
        val duration = p.duration
        if (duration == C.TIME_UNSET || p.isPlayingAd) return
        pendingBehind = null
        val target = (duration - behind * 1000).coerceAtLeast(0L)
        if (kotlin.math.abs(p.currentPosition - target) > 2_000) p.seekTo(target)
    }

    /**
     * Tunes the DavyFlix Live channel [channel] and returns once its title
     * loads (or the channel waits for the next one). Throws when that fails.
     */
    suspend fun playLibrary(context: Context, player: ExoPlayer, channel: IptvChannel) {
        // A re-tune of the same channel keeps the viewer's place.
        val behind = if (channelId == channel.id) behindNow() else 0.0
        reset()
        bind(player)
        appContext = context.applicationContext
        channelId = channel.id
        player.stop()
        player.playWhenReady = true
        tuneLibrary(behind, null)
    }

    /**
     * Asks what is on and plays it. [after] is the programme that just ended:
     * the next one then starts at its beginning, also when the same one is
     * still on (its file is shorter than its slot).
     */
    private suspend fun tuneLibrary(behind: Double, after: IptvProgramme?) {
        val id = channelId ?: return
        var last = after
        var back = behind
        // Almost ready is still sooner than starting over.
        if (last != null) withTimeoutOrNull(PREPARE_WAIT_MILLIS) { preparing?.join() }
        while (true) {
            var info = IptvApi.onAir(id)
            if (info.onAir && stillOn(info.programme, last)) {
                // DavyFlix: the title ended before its slot. The next programme
                // starts now rather than at its slot, so the viewer does not
                // wait; the viewer is then a little ahead of the channel. More
                // than a slot ahead, the channel waits as before.
                val next = IptvApi.onAir(id, upcoming = true)
                if (next.onAir && next.programme != null && !stillOn(next.programme, last)) info = next
            }
            val ready = prepared
            if (ready != null && info.programme?.startMs == ready.startMs) info = info.copy(fileId = ready.fileId)
            val current = Airing(info, SystemClock.elapsedRealtime())
            airing = current
            val ended = stillOn(info.programme, last)
            if (info.onAir && info.programme != null && !ended) {
                waiting = false
                waitingFor = null
                val position = startPositionFor(info.startPosition, back, last != null)
                if (ready != null && ready.startMs == info.programme.startMs && last != null && position == 0.0) {
                    prepared = null
                    preparedAfter = null
                    stopSession()
                    replans = 0
                    running = ready.session
                    load(ready.session)
                    return
                }
                dropPrepared()
                startTitle(min(position, current.slotSeconds))
                return
            }
            stopSession()
            player?.stop()
            player?.clearMediaItems()
            canShift = false
            canRestart = false
            waitingFor = info.next
            waiting = true
            delay(info.untilInMs.coerceIn(2_000L, 60_000L))
            back = 0.0
            last = last ?: info.programme
        }
    }

    /** Whether [programme] is the one that [ended], or one before it. */
    private fun stillOn(programme: IptvProgramme?, ended: IptvProgramme?): Boolean =
        programme != null && ended != null && programme.startMs <= ended.startMs

    /** Where in the live programme to start, given how far behind the viewer is. */
    fun startPositionFor(livePosition: Double, behind: Double, followsProgramme: Boolean): Double {
        val position = max(0.0, livePosition - behind)
        return if (followsProgramme && position < FOLLOW_ON_SECONDS) 0.0 else position
    }

    /** Starts the running programme's file [position] seconds into it. */
    private suspend fun startTitle(position: Double) {
        val fileId = airing?.info?.fileId ?: 0
        stopSession()
        // A profile may be limited to one stream: let the previous one end first.
        withTimeoutOrNull(1_500L) { stopping?.join() }
        val session = openTitle(fileId, position)
        replans = 0
        running = session
        load(session)
    }

    /**
     * Starts the session of what follows while the current programme still
     * plays: finding a working stream is what takes the time at a change. When
     * the server refuses (a limit of one stream), the change just takes longer.
     */
    private fun prepareNext() {
        val id = channelId ?: return
        val current = airing ?: return
        val programme = current.info.programme ?: return
        if (preparedAfter == programme.startMs) return
        preparedAfter = programme.startMs
        // A viewer who is behind goes on with what is on the channel by then.
        val upcoming = current.livePosition < current.slotSeconds
        preparing = scope.launch {
            try {
                val info = IptvApi.onAir(id, upcoming)
                val next = info.programme ?: return@launch
                if (!info.onAir || info.fileId <= 0) return@launch
                prepared = Prepared(next.startMs, info.fileId, openTitle(info.fileId, 0.0))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The change starts the session itself then.
            }
        }
    }

    private fun dropPrepared() {
        preparing?.cancel()
        preparedAfter = null
        val session = prepared?.session ?: return
        prepared = null
        scope.launch { repository.stopPlayback(session.sessionId) }
    }

    /** Starts a playback session of a file on the server; nothing loads yet. */
    private suspend fun openTitle(fileId: Int, position: Double): Running {
        val profileId = tokens.snapshotCurrentScope()?.profileId
        if (fileId <= 0 || profileId.isNullOrBlank()) {
            throw IptvException(0, "Dit programma afspelen lukt niet.")
        }
        val (capabilities, playbackContext) = withContext(Dispatchers.Default) { clientEvidence() }
        val attemptId = UUID.randomUUID().toString()
        val request = PlaybackStartRequestV3(
            clientFeatures = features(playbackContext),
            fileId = fileId,
            profileId = profileId,
            playbackAttemptId = attemptId,
            qualityPreference = QUALITY_ORIGINAL_V3,
            // Live draws every subtitle itself, as plain text.
            subtitleFidelityPreference = SubtitleFidelityPreference.COMPATIBLE,
            startPosition = position,
            progressPersistence = ProgressPersistenceV3.CLIENT,
            capabilities = capabilities,
            clientPlaybackContext = playbackContext,
        )
        return decide(attemptId, emptyList(), capabilities, playbackContext, profileId) {
            repository.startPlaybackV3(request)
        }
    }

    /**
     * Runs [ask] to its end, also when the viewer zaps away meanwhile, so the
     * session the server made is known and can be stopped.
     */
    private suspend fun decide(
        attemptId: String,
        attemptedKeys: List<String>,
        capabilities: ClientCodecCapabilities,
        context: ClientPlaybackContext,
        profileId: String,
        ask: suspend () -> ApiResult<PlaybackDecisionResponseV3>,
    ): Running {
        val caller = currentCoroutineContext()
        val result = withContext(NonCancellable) {
            ask().also { if (it is ApiResult.Success && !caller.isActive) endSession(it.data) }
        }
        caller.ensureActive()
        val decision = when (result) {
            is ApiResult.Success -> result.data
            is ApiResult.Error -> throw IptvException(result.code, result.message.ifBlank { "Dit programma afspelen lukt niet." })
            is ApiResult.NetworkError -> throw IptvException(0, "Geen verbinding met de server.")
        }
        val playable = decision.validateForMedia3() as? PlaybackV3Validation.Playable
        if (playable == null) {
            endSession(decision)
            throw IptvException(0, "Dit programma afspelen lukt niet.")
        }
        return Running(playable.plan, playable.sessionId, attemptId, attemptedKeys, capabilities, context, profileId)
    }

    /** Loads what a plan points at and starts it at the plan's own position. */
    private suspend fun load(session: Running) {
        val p = player ?: return
        val context = appContext ?: return
        val serverUrl = tokens.snapshotCurrentScope()?.serverUrl.orEmpty()
        val plan = session.plan
        val hls = plan.stream.protocol == PlaybackStreamProtocol.HLS
        val offsetUs = (plan.timeline.timelineOffsetSeconds * 1_000_000).toLong()
        audioPicked = plan.delivery != PlaybackDelivery.ORIGINAL_HTTP
        val item = MediaItem.Builder()
            .setUri(resolvePlaybackStreamUrl(serverUrl, plan.stream.url))
            .apply { if (hls) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .setSubtitleConfigurations(sidecars(plan, serverUrl))
            .build()
        val http = GlobalContext.get().get<HttpDataSource.Factory>(PLAYER_HTTP_DATA_SOURCE_FACTORY_QUALIFIER)
        val source = DefaultMediaSourceFactory(
            AuthenticatedDataSourceFactory(
                context = context,
                httpDataSourceFactory = http,
                authSession = GlobalContext.get().get(),
                serverUrlProvider = { serverUrl },
            ),
        )
            .setSubtitleParserFactory(ShiftedSidecarParsers(offsetUs))
            .createMediaSource(item)
        p.setMediaSource(source, (plan.timeline.playerStartSeconds * 1000).toLong().coerceAtLeast(0L))
        p.prepare()
        p.play()
        canShift = true
        canRestart = true
        lastBeat = 0L
        updateClock()
    }

    /**
     * The text subtitles beside the file. The ones inside it come with an
     * untouched file by themselves; a stream the server makes has none, so
     * those are loaded beside it too.
     */
    private fun sidecars(plan: PlaybackPlanV3, serverUrl: String): List<MediaItem.SubtitleConfiguration> =
        plan.subtitle.inventory
            .filter { it.delivery == "sidecar" && !it.unplayable && !it.url.isNullOrBlank() }
            .filter { it.source != "embedded" || plan.delivery != PlaybackDelivery.ORIGINAL_HTTP }
            .mapNotNull { row ->
                val url = resolvePlaybackStreamUrl(serverUrl, row.url.orEmpty())
                val mime = when (Uri.parse(url).lastPathSegment.orEmpty().substringAfterLast('.', "").lowercase()) {
                    "vtt" -> MimeTypes.TEXT_VTT
                    "srt" -> MimeTypes.APPLICATION_SUBRIP
                    "ass", "ssa" -> MimeTypes.TEXT_SSA
                    else -> return@mapNotNull null
                }
                MediaItem.SubtitleConfiguration.Builder(Uri.parse(url))
                    .setId(SIDECAR_ID + row.combinedIndex)
                    .setMimeType(mime)
                    .setLanguage(row.language)
                    .setLabel(row.label)
                    .build()
            }

    /** Moves sidecar cues to the stream's own clock when it starts part-way through the title. */
    private class ShiftedSidecarParsers(private val offsetUs: Long) : SubtitleParser.Factory {
        private val delegate = DefaultSubtitleParserFactory()

        override fun supportsFormat(format: Format) = delegate.supportsFormat(format)

        override fun getCueReplacementBehavior(format: Format) = delegate.getCueReplacementBehavior(format)

        override fun create(format: Format): SubtitleParser {
            val parser = delegate.create(format)
            if (offsetUs == 0L || format.id?.contains(SIDECAR_ID) != true) return parser
            return object : SubtitleParser {
                override fun parse(
                    data: ByteArray,
                    offset: Int,
                    length: Int,
                    outputOptions: SubtitleParser.OutputOptions,
                    output: Consumer<CuesWithTiming>,
                ) {
                    parser.parse(data, offset, length, SubtitleParser.OutputOptions.allCues()) cues@{ cue ->
                        if (cue.startTimeUs == C.TIME_UNSET) return@cues
                        val start = cue.startTimeUs - offsetUs
                        val end = if (cue.durationUs == C.TIME_UNSET) Long.MAX_VALUE else start + cue.durationUs
                        if (end <= 0) return@cues
                        val from = max(0L, start)
                        output.accept(
                            CuesWithTiming(cue.cues, from, if (end == Long.MAX_VALUE) C.TIME_UNSET else end - from),
                        )
                    }
                }

                override fun reset() = parser.reset()

                override fun getCueReplacementBehavior() = parser.cueReplacementBehavior
            }
        }
    }

    /** An untouched file with several audio tracks plays the one the server chose for the profile. */
    private fun pickAudio(tracks: Tracks) {
        if (audioPicked) return
        val p = player ?: return
        val wanted = running?.plan?.selectedTracks?.audio?.index ?: return
        val groups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        if (groups.isEmpty()) return
        audioPicked = true
        val group = groups.getOrNull(wanted) ?: return
        if (groups.size < 2 || !group.isTrackSupported(0)) return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
            .build()
    }

    /**
     * What this player can do. It is a plain Media3 player, so the extras of
     * the app's film player (Dolby Vision rewrites, libass, runtime
     * corrections) are left out and the server never plans with them.
     */
    private fun clientEvidence(): Pair<ClientCodecCapabilities, ClientPlaybackContext> {
        val capabilities = detector.detect()
        val context = detector.detectPlaybackContext(capabilities = capabilities)
        val plain = context.copy(
            deliveries = context.deliveries.mapValues { (_, delivery) ->
                delivery.copy(
                    subtitles = DeliverySubtitleCapabilities(embeddedText = true, sidecarText = true),
                    features = delivery.features.filterNot { it.startsWith("client_") || it == "libass_subtitles" },
                    transformations = emptyList(),
                )
            },
        )
        return capabilities to plain
    }

    private fun features(context: ClientPlaybackContext): List<String> = buildList {
        add(PLAYBACK_PLAN_V3_FEATURE)
        if (!context.output.audioPassthrough?.entries.isNullOrEmpty()) add(LAYOUT_AWARE_PASSTHROUGH_FEATURE)
    }

    // --- the viewer's controls -----------------------------------------------

    fun togglePause() {
        if (paused) resume() else pause()
    }

    fun pause() {
        val p = player ?: return
        if (!canShift || paused) return
        if (running != null || shifted) {
            p.pause()
        } else {
            // A paused live stream would stall: stand still in the recording.
            loadTimeshift(behind = LIVE_MARGIN_SECONDS, play = false)
        }
    }

    fun resume() {
        player?.play()
    }

    /** Moves [seconds] back (negative: towards live). */
    fun rewind(seconds: Long) {
        if (canShift) goTo(behindSeconds + seconds)
    }

    fun goLive() = goTo(0)

    /** Starts the title on a DavyFlix Live channel at its beginning. */
    fun restart() {
        airing?.let { goTo(it.livePosition.toLong() + 1) }
    }

    /** Moves to [target] seconds behind live. */
    private fun goTo(target: Long) {
        val p = player ?: return
        if (channelId != null) {
            goToInTitle(target.coerceAtLeast(0L).toDouble())
            return
        }
        val s = stream ?: return
        val behind = target.coerceAtMost(maxBehindSeconds)
        if (behind < LIVE_MARGIN_SECONDS) {
            if (shifted) loadLive(s, ts = true) else p.play()
            return
        }
        if (!canShift) return
        if (shifted && pendingBehind == null && p.duration != C.TIME_UNSET) {
            p.seekTo((p.duration - behind * 1000).coerceAtLeast(0L))
            p.play()
            behindSeconds = behind
        } else {
            loadTimeshift(behind, play = true)
        }
    }

    private fun goToInTitle(behind: Double) {
        val p = player ?: return
        val session = running ?: return
        val now = airing ?: return
        val position = max(0.0, now.livePosition - behind)
        val local = position - session.plan.timeline.timelineOffsetSeconds
        val localMs = (local * 1000).toLong()
        val buffered = localMs >= p.currentPosition && localMs <= p.bufferedPosition
        when {
            // The channel moved on to another programme while the viewer was behind.
            position >= now.slotSeconds -> go { tuneLibrary(behind, null) }
            local >= 0 && (session.plan.timeline.canSeekAnywhere || buffered) -> {
                p.seekTo(localMs)
                p.play()
                behindSeconds = behind.toLong()
            }
            else -> go { startTitle(position) }
        }
    }

    // --- running -------------------------------------------------------------

    /** Runs a change of title by itself; a failure goes to [onTrouble]. */
    private fun go(block: suspend () -> Unit) {
        job?.cancel()
        job = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onTrouble?.invoke(e.message)
            }
        }
    }

    /** The player reached the end of what it plays; true when the feed goes on by itself. */
    fun onEnded(): Boolean {
        if (running != null) {
            advance()
            return true
        }
        if (waiting) return true
        val s = stream
        if (shifted && s != null) {
            // The recording stopped growing: back to the live stream.
            loadLive(s, ts = true)
            return true
        }
        return false
    }

    /** The player failed; true when the feed tries another way by itself. */
    fun onError(error: PlaybackException): Boolean {
        val s = stream
        if (shifted && s != null) {
            loadLive(s, ts = true)
            return true
        }
        val session = running ?: return false
        if (replans >= MAX_REPLANS) return false
        replans++
        val attempted = session.attemptedKeys + session.plan.planAttemptKey
        val request = PlaybackReplanRequestV3(
            clientFeatures = features(session.context),
            playbackAttemptId = session.attemptId,
            replanRequestId = UUID.randomUUID().toString(),
            failedPlanId = session.plan.planId,
            planAttemptId = UUID.randomUUID().toString(),
            planAttemptKey = session.plan.planAttemptKey,
            attemptedPlanKeys = attempted,
            attemptCount = attempted.size,
            qualityPreference = QUALITY_ORIGINAL_V3,
            positionSeconds = titlePosition(),
            selectedTracks = session.plan.selectedTracks,
            failure = PlaybackFailureV3(
                classification = if (error.errorCode in 2000..2999) "network_error" else "decoder_error",
                message = error.errorCodeName,
            ),
            capabilities = session.capabilities,
            clientPlaybackContext = session.context,
        )
        go {
            val next = decide(session.attemptId, attempted, session.capabilities, session.context, session.profileId) {
                repository.replanPlaybackV3(session.sessionId, request)
            }
            running = next
            load(next)
        }
        return true
    }

    private fun advance() {
        val ended = airing?.info?.programme
        val behind = behindNow()
        stopSession()
        go { tuneLibrary(behind, ended) }
    }

    /** Title time of the picture on screen. */
    private fun titlePosition(): Double {
        val offset = running?.plan?.timeline?.timelineOffsetSeconds ?: 0.0
        return max(0.0, (player?.currentPosition ?: 0L) / 1000.0 + offset)
    }

    private fun behindNow(): Double {
        val live = airing?.livePosition
        return if (running != null && live != null) max(0.0, live - titlePosition()) else behindSeconds.toDouble()
    }

    private fun updateClock() {
        val p = player ?: return
        if (running != null) {
            // Until the title is loaded the position says nothing.
            if (p.playbackState == Player.STATE_IDLE) return
            val behind = behindNow().toLong()
            behindSeconds = if (behind < LIVE_MARGIN_SECONDS) 0 else behind
            maxBehindSeconds = airing?.livePosition?.toLong() ?: 0
        } else if (shifted) {
            if (pendingBehind != null || p.duration == C.TIME_UNSET) return
            behindSeconds = ((p.duration - p.currentPosition) / 1000).coerceAtLeast(0)
            maxBehindSeconds = p.duration / 1000
        } else if (canShift) {
            val limit = (stream?.timeshiftSeconds ?: 0).toLong()
            // The recording started with the channel, or earlier: the server knows.
            maxBehindSeconds = min(limit, max(maxBehindSeconds, STEP_SECONDS) + 1)
        }
    }

    private fun tick() {
        val p = player ?: return
        updateClock()
        val now = SystemClock.elapsedRealtime()
        prepared?.let {
            if (now - lastPreparedBeat < HEARTBEAT_MILLIS) return@let
            lastPreparedBeat = now
            scope.launch { repository.updateProgress(it.session.sessionId, 0.0, true) }
        }
        val session = running ?: return
        if (now - lastBeat >= HEARTBEAT_MILLIS && p.playbackState != Player.STATE_IDLE) {
            lastBeat = now
            val position = titlePosition()
            val isPaused = !p.playWhenReady
            scope.launch { repository.updateProgress(session.sessionId, position, isPaused) }
        }
        if (!p.isPlaying) return
        val slot = airing?.slotSeconds ?: return
        val length = p.duration.takeIf { it != C.TIME_UNSET && !p.isCurrentMediaItemLive }
            ?.let { it / 1000.0 + session.plan.timeline.timelineOffsetSeconds }
        val mayFinish = length != null && length <= slot + OVERRUN_SECONDS
        if (titlePosition() >= slot && !mayFinish) {
            advance()
            return
        }
        val left = (if (mayFinish) length ?: slot else slot) - titlePosition()
        if (left <= PREPARE_SECONDS) {
            prepareNext()
        } else if (preparedAfter != null && left > PREPARE_SECONDS * 2) {
            // The viewer went back: do not keep a session open for later.
            dropPrepared()
        }
    }

    private fun bind(next: ExoPlayer) {
        if (player !== next) {
            player?.removeListener(listener)
            player = next
            next.addListener(listener)
        }
        paused = false
        if (ticker?.isActive != true) {
            ticker = scope.launch {
                while (isActive) {
                    delay(1_000L)
                    tick()
                }
            }
        }
    }

    /** Lets go of the channel: ends its playback session on the server. */
    fun leave() {
        reset()
        player?.removeListener(listener)
        player = null
        ticker?.cancel()
    }

    private fun reset() {
        job?.cancel()
        dropPrepared()
        stopSession()
        // The audio choice belongs to the title that just played.
        player?.let {
            it.trackSelectionParameters = it.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                .build()
        }
        channelId = null
        airing = null
        stream = null
        shifted = false
        pendingBehind = null
        paused = false
        canShift = false
        canRestart = false
        waiting = false
        waitingFor = null
        behindSeconds = 0
        maxBehindSeconds = 0
    }

    private fun stopSession() {
        val session = running ?: return
        running = null
        stopping = scope.launch { repository.stopPlayback(session.sessionId) }
    }

    private suspend fun endSession(decision: PlaybackDecisionResponseV3) {
        val id = decision.playbackPlan?.sessionId ?: decision.sessionId ?: return
        repository.stopPlayback(id)
    }
}
