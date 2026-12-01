package eu.dragowing.davyflix.aisubs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.siloserver.silo.common.ui.LanguageNames

/**
 * One-press Dutch AI subtitles (see CLAUDE.md, "AI-ondertiteling (Nederlands)").
 *
 * The server (DragoWing/DavyFlix) already generates subtitles with Whisper
 * (speech to text) and an LLM such as Google Gemini (translation) through
 * `POST /api/v2/subtitles/ai/translate`. The upstream player menus offer that
 * as a form; this picks the request for "Dutch, now" so the subtitle menu can
 * show a single button. The upstream view models still send the request, poll
 * the job and select the finished track, so nothing here talks to the server.
 */
object DutchAiSubtitles {
    const val LANGUAGE = "nl"
    const val BUTTON_LABEL = "AI-ondertiteling genereren (Nederlands)"
    const val STARTING_LABEL = "AI-ondertiteling wordt gestart…"
    const val READY_LABEL = "Nederlandse AI-ondertiteling staat aan"

    /** An audio track or subtitle track the server can use as source. */
    data class Source(val index: Int, val language: String?)

    /** The request for the server's AI job (`kind`, `source_index`, `source_language`, `target_language`). */
    data class Plan(val kind: String, val sourceIndex: Int, val sourceLanguage: String, val targetLanguage: String)

    fun isDutch(code: String?): Boolean =
        !code.isNullOrBlank() && LanguageNames.searchCode(code) == LANGUAGE

    /**
     * What to ask the server for, or null when it can't make Dutch subtitles
     * for this file.
     *
     * 1. Speech first, as the web does with Whisper: Dutch audio is only
     *    transcribed; other audio is transcribed and translated to Dutch.
     * 2. Without transcription (or translation of a transcript), translate an
     *    existing text subtitle, English first.
     */
    fun plan(
        translateEnabled: Boolean,
        transcribeEnabled: Boolean,
        audio: Source?,
        subtitleSources: List<Source>,
    ): Plan? {
        if (transcribeEnabled && audio != null) {
            val language = audio.language.orEmpty()
            if (isDutch(language)) return Plan("transcribe", audio.index, language, "")
            if (translateEnabled) return Plan("transcribe_translate", audio.index, language, LANGUAGE)
        }
        if (translateEnabled) {
            val candidates = subtitleSources.filterNot { isDutch(it.language) }
            val source = candidates.firstOrNull { LanguageNames.searchCode(it.language) == "en" && !it.language.isNullOrBlank() }
                ?: candidates.firstOrNull()
            if (source != null) return Plan("translate", source.index, source.language.orEmpty(), LANGUAGE)
        }
        return null
    }

    /** "AI-ondertiteling wordt gemaakt… 42%" plus the server's step, if any. */
    fun progressLabel(progress: Double, message: String?): String {
        val percent = (progress.coerceIn(0.0, 1.0) * 100).toInt()
        val step = message?.trim()?.takeIf { it.isNotEmpty() }
        return "AI-ondertiteling wordt gemaakt… $percent%" + (step?.let { " · $it" } ?: "")
    }
}

/**
 * Small status card on the player while a Dutch AI subtitle is being made, so
 * the progress stays visible after the subtitle menu closes. [progress] is
 * null while the request is starting; [error] replaces the bar; [done] shows
 * that the Dutch track is on.
 */
@Composable
fun DutchAiSubtitleProgressCard(
    progress: Double?,
    message: String?,
    error: String? = null,
    done: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = Color(0xE6141519),
        contentColor = Color.White,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.widthIn(max = 420.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (error == null && !done) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                }
                Text(
                    text = when {
                        error != null -> "AI-ondertiteling mislukt"
                        done -> DutchAiSubtitles.READY_LABEL
                        progress == null -> DutchAiSubtitles.STARTING_LABEL
                        else -> DutchAiSubtitles.progressLabel(progress, null)
                    },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (done) {
                // The label says it all.
            } else if (error != null) {
                Text(error, fontSize = 13.sp, color = Color(0xFFFFB4AB), maxLines = 3, overflow = TextOverflow.Ellipsis)
            } else {
                LinearProgressIndicator(
                    progress = { (progress ?: 0.0).coerceIn(0.0, 1.0).toFloat() },
                    color = Color.White,
                    trackColor = Color.White.copy(alpha = 0.2f),
                    modifier = Modifier.width(280.dp),
                )
                message?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    Text(it, fontSize = 12.sp, color = Color.White.copy(alpha = 0.7f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    "De Nederlandse ondertiteling gaat vanzelf aan zodra hij klaar is.",
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.7f),
                )
            }
        }
    }
}
