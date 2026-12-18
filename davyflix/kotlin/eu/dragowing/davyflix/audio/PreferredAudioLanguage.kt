package eu.dragowing.davyflix.audio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import eu.dragowing.davyflix.aisubs.DutchAiSubtitles
import kotlinx.coroutines.delay

/**
 * The profile's preferred audio language in the player (see CLAUDE.md,
 * "Audiotaal bij AIOStreams-streams"). The server already starts a stream in
 * that language when one exists and asks for the matching track; this covers
 * the two client-side ends:
 *
 * - [PreferredAudioTrackEffect]: a multi-audio stream whose preferred track
 *   the server or Media3 did not pick (a track tagged `und` but titled
 *   "Deutsch", for example) is switched to that track once, at the start.
 * - [subtitleTarget]: no stream in that language plays, so the automatic
 *   subtitle chain runs in the preferred audio language when the profile sets
 *   no subtitle language of its own.
 */
object PreferredAudioLanguage {
    /** playback.audio_language's "original language" value. */
    private const val ORIGINAL = "x-silo-original"

    private val names = mapOf(
        "english" to "en", "englisch" to "en", "engels" to "en",
        "german" to "de", "deutsch" to "de", "duits" to "de", "ger" to "de", "deu" to "de",
        "dutch" to "nl", "nederlands" to "nl", "vlaams" to "nl", "flemish" to "nl", "dut" to "nl", "nld" to "nl",
        "french" to "fr", "français" to "fr", "francais" to "fr", "fre" to "fr", "fra" to "fr",
        "spanish" to "es", "español" to "es", "espanol" to "es", "castellano" to "es", "latino" to "es", "spa" to "es",
        "italian" to "it", "italiano" to "it", "ita" to "it",
        "portuguese" to "pt", "português" to "pt", "por" to "pt",
        "polish" to "pl", "polski" to "pl", "pol" to "pl",
        "russian" to "ru", "rus" to "ru", "japanese" to "ja", "jpn" to "ja", "korean" to "ko", "kor" to "ko",
        "turkish" to "tr", "tur" to "tr", "swedish" to "sv", "swe" to "sv", "danish" to "da", "dan" to "da",
        "norwegian" to "no", "nor" to "no", "finnish" to "fi", "fin" to "fi",
    )

    /** Base language ("de") of a tag, ISO 639 code or language name; null when unknown or original. */
    fun base(value: String?): String? {
        val raw = value?.trim()?.lowercase().orEmpty()
        if (raw.isEmpty() || raw == ORIGINAL || raw == "und" || raw == "mul" || raw == "original") return null
        names[raw]?.let { return it }
        return DutchAiSubtitles.normalize(raw).takeIf { it.length in 2..3 && it.all(Char::isLetter) && it != "und" }
    }

    /** Whether an audio track (its language tag and title) is in [preferred]. */
    fun trackMatches(language: String?, title: String?, preferred: String?): Boolean {
        val want = base(preferred) ?: return false
        if (base(language) == want) return true
        // A track without a usable tag: read the language from its title ("Deutsch DD 5.1").
        if (base(language) != null) return false
        return title.orEmpty().split(Regex("[^\\p{L}]+")).any { word -> word.length >= 3 && names[word.lowercase()] == want }
    }

    /**
     * The language the automatic subtitles should use: the profile's own
     * subtitle language, or, without one, the preferred audio language when
     * the playing audio is known to be another language (no dub available).
     */
    fun subtitleTarget(subtitleLanguage: String?, audioPreference: String?, playingAudioLanguage: String?): String? {
        subtitleLanguage?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val want = base(audioPreference) ?: return null
        val playing = base(playingAudioLanguage) ?: return null
        return want.takeIf { it != playing }
    }

    /** One audio track as the effect sees it. */
    data class Track(val language: String?, val title: String?)

    /**
     * The track to switch to, or null when the selected one already fits or none does.
     * [playingLanguage] is the language of the track the player really plays: on a
     * direct-played file the player can start the file's default track (a Turkish dub)
     * while the server's plan names the English one, so the plan alone is not proof.
     */
    fun betterTrack(tracks: List<Track>, selected: Int?, preferred: String?, playingLanguage: String? = null): Int? {
        val want = base(preferred)
        if (tracks.size < 2 || want == null) return null
        val playing = base(playingLanguage)
        val current = selected?.let(tracks::getOrNull)
        if ((playing == null || playing == want) && current != null && trackMatches(current.language, current.title, preferred)) {
            return null
        }
        if (playing != null && playing != want && current != null && trackMatches(current.language, current.title, preferred)) {
            return selected
        }
        return tracks.indexOfFirst { trackMatches(it.language, it.title, preferred) }.takeIf { it >= 0 }
    }
}

/**
 * Switches a multi-audio stream to the profile's preferred audio language
 * once per file, a moment after playback started, when the track that plays is
 * in another language and one in the preferred language exists. A track the
 * viewer picks afterwards is left alone.
 */
@Composable
fun PreferredAudioTrackEffect(
    mediaFileId: Int?,
    preferredLanguage: String?,
    tracks: List<PreferredAudioLanguage.Track>,
    selectedIndex: Int?,
    playerReady: Boolean,
    onSelect: (Int) -> Unit,
    playingLanguage: String? = null,
) {
    val latestTracks by rememberUpdatedState(tracks)
    val latestSelected by rememberUpdatedState(selectedIndex)
    val latestPlaying by rememberUpdatedState(playingLanguage)
    val latestSelect by rememberUpdatedState(onSelect)
    val handled = remember { mutableSetOf<Int>() }
    val active = mediaFileId != null && playerReady && PreferredAudioLanguage.base(preferredLanguage) != null
    // The player already plays a known other language (a default dub the file flags):
    // switch as soon as its tracks are known, before or right at the first frame,
    // instead of letting the dub play for the settle delay.
    val want = PreferredAudioLanguage.base(preferredLanguage)
    val playingBase = PreferredAudioLanguage.base(playingLanguage)
    val wrongNow = mediaFileId != null && want != null && playingBase != null && playingBase != want
    LaunchedEffect(mediaFileId, wrongNow) {
        val fileId = mediaFileId ?: return@LaunchedEffect
        if (!wrongNow || fileId in handled) return@LaunchedEffect
        val better = PreferredAudioLanguage.betterTrack(latestTracks, latestSelected, preferredLanguage, latestPlaying)
            ?: return@LaunchedEffect
        handled.add(fileId)
        latestSelect(better)
    }
    LaunchedEffect(mediaFileId, active) {
        val fileId = mediaFileId ?: return@LaunchedEffect
        if (!active || fileId in handled) return@LaunchedEffect
        // Let the server's and Media3's own choice land first.
        delay(SETTLE_MS)
        if (!handled.add(fileId)) return@LaunchedEffect
        PreferredAudioLanguage.betterTrack(latestTracks, latestSelected, preferredLanguage, latestPlaying)?.let(latestSelect)
    }
}

private const val SETTLE_MS = 1_500L
