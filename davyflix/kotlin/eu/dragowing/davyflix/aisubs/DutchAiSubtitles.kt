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
import org.siloserver.silo.model.playback.PlayerSubtitleInfo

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
    /** The website's label (`AI_DUTCH_SYNC_LABEL` in davyflixAiSubtitles.ts). */
    const val BUTTON_LABEL = "AI Nederlands maken (synchroon)"
    const val STARTING_LABEL = "AI-ondertiteling wordt gestart…"
    const val READY_LABEL = "Nederlandse AI-ondertiteling staat aan"

    /** Shown while the automatic safety net (no Dutch subtitle found) makes one. */
    const val PREPARING_LABEL = "Nederlandse ondertitel wordt klaargezet…"

    const val SELECT_LABEL = "Nederlandse ondertiteling aanzetten"

    /** The button's text when no job is running. */
    fun buttonLabel(plan: Plan): String = if (plan.kind == KIND_EXISTING) SELECT_LABEL else BUTTON_LABEL

    /**
     * `source_index` -1 on a `translate` request: the server picks the text
     * subtitle itself (embedded first, English first, never Dutch; DragoWing/DavyFlix
     * `prefer_text_source.go`). Servers without that answer with an error.
     */
    const val SERVER_PICKS_SOURCE = -1

    /**
     * "AI Nederlands maken (synchroon)" as the server documents it for the
     * Android apps: `{"kind":"translate","source_index":-1,"target_language":"nl"}`
     * plus the session. [plan] stays the fallback when the server refuses it.
     */
    fun serverPickPlan(): Plan = Plan("translate", SERVER_PICKS_SOURCE, "", LANGUAGE)

    /** Plan kind for a Dutch track that already exists: select it, no job. */
    const val KIND_EXISTING = "existing"

    /** An audio or subtitle track. [index] is what the server and player know it by. */
    data class Source(
        val index: Int,
        val language: String?,
        val forced: Boolean = false,
        val isDefault: Boolean = false,
        /** Muxed with the video, so a translation of it is in sync. */
        val embedded: Boolean = false,
    )

    /**
     * What to do: [KIND_EXISTING] selects subtitle [sourceIndex]; otherwise the
     * request for the server's AI job (`kind`, `source_index`, `source_language`,
     * `target_language`).
     */
    data class Plan(val kind: String, val sourceIndex: Int, val sourceLanguage: String, val targetLanguage: String)

    private val english = setOf("en", "eng")

    /**
     * A 2-letter code where one is known ("dut" → "nl", "nl-NL" → "nl"), the
     * bare code otherwise, "" when blank. Mirrors the web's normalizeLanguageCode;
     * unlike [LanguageNames.searchCode] an unknown code never becomes "en".
     */
    fun normalize(code: String?): String {
        val base = code?.trim()?.lowercase()?.substringBefore('-')?.substringBefore('_').orEmpty()
        if (base.isEmpty()) return ""
        val mapped = LanguageNames.searchCode(base)
        return if (mapped == "en" && base !in english) base else mapped
    }

    fun isDutch(code: String?): Boolean = normalize(code) == LANGUAGE

    // The website's lists (web/src/player/components/subtitleTranslateRequest.ts and
    // web/src/player/utils/subtitleCodecs.ts). The upstream app lists miss
    // pgssub, vobsub and dvb_teletext, so an image track could be sent as text.
    private val textCodecs = setOf("srt", "subrip", "vtt", "webvtt")
    private val bitmapCodecs = setOf(
        "pgs", "pgssub", "hdmv_pgs_subtitle", "dvd_subtitle", "dvdsub", "vobsub",
        "dvb_subtitle", "dvbsub", "dvb_teletext",
    )

    /**
     * Whether the server can read [track] as text, exactly as the website
     * decides: an embedded track unless it is an image format, an external or
     * downloaded track only as SRT or WebVTT.
     */
    fun isTextSource(track: PlayerSubtitleInfo): Boolean {
        if (track.unplayable) return false
        val codec = track.codec?.trim()?.lowercase().orEmpty()
        return if (track.source == "embedded") codec !in bitmapCodecs else codec in textCodecs
    }

    /** A subtitle track as a plan source. */
    fun source(track: PlayerSubtitleInfo): Source =
        Source(track.index, track.language, forced = track.forced == true, embedded = track.source == "embedded")

    /**
     * The same route as the website (DragoWing/DavyFlix,
     * `web/src/player/components/davyflixAiSubtitles.ts`), fastest first:
     *
     * 1. A Dutch track already exists (also one the server made earlier and
     *    stored): select it.
     * 2. Translate a text subtitle with the text model (Gemini): English
     *    first, full tracks before forced ones, and an embedded track before a
     *    sidecar or download (it is muxed with the video, so the translation
     *    is in sync; an OpenSubtitles file can be timed for another release).
     *    Never a track that is already Dutch. This takes seconds.
     * 3. Only without any usable subtitle: transcribe the audio (Whisper),
     *    English audio first, then the default track, and translate the
     *    transcript to Dutch.
     *
     * [subtitles] is every playable track; [translatable] the ones the server
     * can read as text. [replaceExisting] skips step 1: "AI Nederlands maken
     * (synchroon)" makes a fresh track even when a Dutch one (for example an
     * OpenSubtitles file that runs out of sync) exists. Returns null when the
     * server can't make Dutch subtitles.
     */
    fun plan(
        translateEnabled: Boolean,
        transcribeEnabled: Boolean,
        subtitles: List<Source>,
        translatable: List<Source>,
        audio: List<Source>,
        replaceExisting: Boolean = false,
    ): Plan? {
        if (!replaceExisting) {
            subtitles.firstOrNull { isDutch(it.language) && !it.forced }?.let {
                return Plan(KIND_EXISTING, it.index, LANGUAGE, LANGUAGE)
            }
        }
        if (translateEnabled) {
            val full = translatable
                .filterNot { it.forced || isDutch(it.language) }
                .sortedBy { !it.embedded }
            val source = full.firstOrNull { normalize(it.language) == "en" }
                ?: full.firstOrNull { normalize(it.language).isNotEmpty() }
                ?: full.firstOrNull()
            if (source != null) return Plan("translate", source.index, normalize(source.language), LANGUAGE)
        }
        if (transcribeEnabled && audio.isNotEmpty()) {
            val track = audio.firstOrNull { normalize(it.language) == "en" }
                ?: audio.firstOrNull { it.isDefault }
                ?: audio.first()
            val language = normalize(track.language)
            val plain = !translateEnabled || language == LANGUAGE
            return Plan(
                if (plain) "transcribe" else "transcribe_translate",
                track.index,
                language,
                if (plain) "" else LANGUAGE,
            )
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
    /** Started by itself because no Dutch subtitle was found: a calmer title. */
    preparing: Boolean = false,
    /** Size of the small translucent progress label (TV reads from further away). */
    quietFontSize: androidx.compose.ui.unit.TextUnit = 12.sp,
) {
    // DavyFlix: while it runs (or once done) only a small translucent label with the
    // percentage; the full card is kept for an error.
    if (error == null) {
        val label = when {
            done -> DutchAiSubtitles.READY_LABEL
            progress == null -> "Nederlandse ondertitel…"
            else -> "Nederlandse ondertitel ${(progress.coerceIn(0.0, 1.0) * 100).toInt()}%"
        }
        QuietProgressChip(label, modifier, quietFontSize)
        return
    }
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
                        preparing -> DutchAiSubtitles.PREPARING_LABEL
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
