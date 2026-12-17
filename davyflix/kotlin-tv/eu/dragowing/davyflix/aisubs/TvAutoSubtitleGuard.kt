package eu.dragowing.davyflix.aisubs

import org.siloserver.silo.model.playback.PlayerSubtitleInfo
import org.siloserver.silo.model.playback.SubtitleIdentity
import org.siloserver.silo.tv.ui.screens.player.PlayerTrackEntry
import org.siloserver.silo.tv.ui.screens.player.tvMountedSubtitleIdentity
import org.siloserver.silo.tv.ui.screens.player.tvSubtitleIdentity

/**
 * The TV player never switches on a subtitle by itself that has no real
 * language (an unnamed "Subtitle 2", `und`, no code at all).
 *
 * Media3 turns on a track the file flags as default as soon as the stream
 * loads. On a first start that was often such an unnamed track: the player
 * adopted it, it showed nothing useful, and the right subtitle only came on
 * after closing and starting the episode again. Subtitles now stay off for a
 * moment instead, until a track in the profile's language is there.
 * A viewer can still pick any track by hand.
 */
object TvAutoSubtitleGuard {
    /** Language of the subtitle [identity] names: "" when it has none, null when nothing carries it. */
    fun language(
        identity: SubtitleIdentity,
        rows: List<PlayerSubtitleInfo>,
        tracks: List<PlayerTrackEntry>,
    ): String? {
        if (identity == SubtitleIdentity.Off) return null
        rows.firstOrNull { tvSubtitleIdentity(it) == identity }?.let { return it.language.orEmpty() }
        tracks.firstOrNull { tvMountedSubtitleIdentity(it, tracks, rows) == identity }
            ?.let { return it.language.orEmpty() }
        return (identity as? SubtitleIdentity.LocalMedia3)?.media?.language.orEmpty()
    }

    /** True when [identity] is a subtitle without a real language: the player must not choose it itself. */
    fun unnamed(
        identity: SubtitleIdentity,
        rows: List<PlayerSubtitleInfo>,
        tracks: List<PlayerTrackEntry>,
    ): Boolean {
        val language = language(identity, rows, tracks) ?: return false
        return !DutchAutoSubtitles.hasLanguage(language)
    }

    /**
     * True when a track Media3 switched on by itself ([track]) must not be
     * adopted: it has no real language, or it is a full track in another
     * language than the profile's [preferredLanguage].
     */
    fun refusesAdoption(
        track: PlayerTrackEntry,
        rows: List<PlayerSubtitleInfo>,
        tracks: List<PlayerTrackEntry>,
        preferredLanguage: String?,
    ): Boolean {
        val identity = tvMountedSubtitleIdentity(track, tracks, rows)
        val language = language(identity, rows, tracks)?.takeIf { it.isNotBlank() } ?: track.language
        if (!DutchAutoSubtitles.hasLanguage(language)) return true
        val wanted = DutchAutoSubtitles.targetLanguage(preferredLanguage) ?: return false
        return !track.isForced && DutchAiSubtitles.normalize(language) != wanted
    }
}
