package eu.dragowing.davyflix.aisubs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONObject
import org.koin.compose.koinInject
import org.koin.core.context.GlobalContext
import org.siloserver.silo.common.player.ActivePlayerHolder
import org.siloserver.silo.common.player.subtitle.SubtitleOffsetHolder
import org.siloserver.silo.network.TokenManager
import org.siloserver.silo.network.authScope

/**
 * DavyFlix: the lines of an AI subtitle job while it runs.
 *
 * The server translates (or transcribes and translates) from the playhead in
 * small steps and keeps each step's cues for the job (DragoWing/DavyFlix,
 * `live_cues.go`). The web player gets them over its realtime channel; the
 * apps read them with the job status (`?cues_since=N`) and draw them here,
 * synced to the player's position, until the finished track is stored and the
 * upstream view model turns it on. A server without this returns no cues and
 * nothing is drawn.
 */
data class AiLiveCue(val startMs: Long, val endMs: Long, val text: String)

object AiLiveCues {
    private const val POLL_MS = 1_000L

    private val client: HttpClient get() = GlobalContext.get().get<HttpClient>()
    private val tokens: TokenManager get() = GlobalContext.get().get<TokenManager>()

    /** New cues of [jobId] from position [since], and the next position; null when the read failed. */
    suspend fun fetch(jobId: Long, since: Int): Pair<List<AiLiveCue>, Int>? {
        return try {
            val scope = tokens.snapshotCurrentScope() ?: return null
            val response = client.get(scope.serverUrl.trimEnd('/') + "/api/v2/subtitles/ai/jobs/$jobId") {
                authScope(scope)
                parameter("cues_since", since.toString())
            }
            if (!response.status.isSuccess()) return null
            parse(response.bodyAsText(), since)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    internal fun parse(body: String, since: Int): Pair<List<AiLiveCue>, Int>? {
        val job = JSONObject(body).optJSONObject("job") ?: return null
        val list = job.optJSONArray("live_cues") ?: return emptyList<AiLiveCue>() to since
        val cues = (0 until list.length()).mapNotNull { i ->
            val cue = list.optJSONObject(i) ?: return@mapNotNull null
            val text = cue.optString("text").trim()
            if (text.isEmpty()) null else AiLiveCue(cue.optLong("start_ms"), cue.optLong("end_ms"), text)
        }
        return cues to job.optInt("live_cue_next", since + list.length())
    }

    /** The text on screen at media position [positionMs]; a line that arrived twice shows once. */
    fun textAt(cues: List<AiLiveCue>, positionMs: Long): String? =
        cues.filter { positionMs >= it.startMs && positionMs < it.endMs }
            .sortedBy { it.startMs }
            .map { it.text }
            .distinct()
            .joinToString("\n")
            .ifEmpty { null }

    /**
     * Media position for the player's position. The cues carry media times;
     * the player's clock is shifted by the server's playback timeline (a
     * transcode that starts mid-file) and the viewer's subtitle delay, which
     * [SubtitleOffsetHolder] applies to every other subtitle the same way.
     */
    fun mediaPositionMs(playerPositionMs: Long, offsets: SubtitleOffsetHolder): Long =
        playerPositionMs - offsets.getOffsetUs() / 1_000L

    internal suspend fun poll(jobId: Long, onCues: (List<AiLiveCue>) -> Unit) {
        var since = 0
        while (true) {
            fetch(jobId, since)?.let { (cues, next) ->
                if (cues.isNotEmpty()) onCues(cues)
                since = next
            }
            delay(POLL_MS)
        }
    }
}

/**
 * Draws the running job's lines at the bottom of the video. [jobId] is the
 * running AI job, or null when none runs (then nothing is drawn).
 */
@Composable
fun AiLiveCueOverlay(
    jobId: Long?,
    visible: Boolean,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = TextUnit.Unspecified,
) {
    val holder: ActivePlayerHolder = koinInject()
    val offsets: SubtitleOffsetHolder = koinInject()
    val cues = remember(jobId) { mutableStateListOf<AiLiveCue>() }
    var text by remember(jobId) { mutableStateOf<String?>(null) }
    if (jobId == null) return
    LaunchedEffect(jobId) { AiLiveCues.poll(jobId) { cues.addAll(it) } }
    LaunchedEffect(jobId) {
        while (true) {
            val position = holder.player.value?.currentPosition
            text = if (position == null) null else AiLiveCues.textAt(cues, AiLiveCues.mediaPositionMs(position, offsets))
            delay(150)
        }
    }
    val line = text
    if (!visible || line == null) return
    Box(modifier) {
        Text(
            text = line,
            textAlign = TextAlign.Center,
            style = TextStyle(
                color = Color.White,
                fontSize = fontSize,
                fontWeight = FontWeight.Medium,
                shadow = Shadow(Color.Black, Offset(2f, 2f), 4f),
            ),
            modifier = Modifier
                .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}
