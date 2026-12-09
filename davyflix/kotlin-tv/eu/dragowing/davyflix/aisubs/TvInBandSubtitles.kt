package eu.dragowing.davyflix.aisubs

import org.siloserver.silo.model.playback.PlayerSubtitleInfo
import org.siloserver.silo.model.playback.SubtitleIdentity
import org.siloserver.silo.playback.canonicalSubtitleCodecFamily
import org.siloserver.silo.playback.canonicalSubtitleLanguage
import org.siloserver.silo.playback.isTextSubtitleCodecFamily
import org.siloserver.silo.playback.playbackSubtitleIdentity
import org.siloserver.silo.playback.subtitleLabelIndicatesHearingImpaired
import org.siloserver.silo.tv.ui.screens.player.PlayerTrackEntry
import org.siloserver.silo.tv.ui.screens.player.resolvedMountedSubtitleTrackIndexes
import org.siloserver.silo.tv.ui.screens.player.tvSubtitleIdentity

/**
 * Embedded subtitles from the stream itself instead of the server's copy (TV).
 *
 * For a stream the server does not hand over as the original file (an
 * AIOStreams stream it relays or remuxes, say) an embedded subtitle comes as a
 * server sidecar: the server reads that track out of the remote file in time
 * windows. Those windows lag behind, so the subtitle vanished after a seek and
 * came back later. The same tracks are in the stream Media3 plays, where they
 * never drop out, but the menu listed them separately (in English, at the
 * bottom) and Auto picked the sidecar.
 *
 * [twins] pairs each embedded sidecar row with the stream's own track of the
 * same language, forced and SDH flags and format; within such a group the
 * n-th row pairs with the n-th track, and only when both sides count the same.
 */
object TvInBandSubtitles {
    private data class Key(val language: String?, val forced: Boolean, val sdh: Boolean, val codec: String?)

    private fun PlayerSubtitleInfo.isEmbeddedSidecar(): Boolean =
        playbackSubtitleIdentity(this) is SubtitleIdentity.ServerSidecar &&
            ((catalogSource ?: source)?.trim()?.lowercase() == "embedded") &&
            !unplayable

    private fun PlayerSubtitleInfo.key() = Key(
        language = canonicalSubtitleLanguage(language),
        forced = forced == true,
        sdh = hearingImpaired == true || subtitleLabelIndicatesHearingImpaired(catalogLabel ?: label),
        codec = codecKey(codec ?: url.substringBefore('?').substringAfterLast('.', "")),
    )

    private fun PlayerTrackEntry.key() = Key(
        language = canonicalSubtitleLanguage(language),
        forced = isForced,
        sdh = isHearingImpaired,
        codec = codecKey(codecOrMime),
    )

    /** Text formats count as one: the server may serve an SRT track as WebVTT. */
    private fun codecKey(codecOrMime: String?): String? {
        val family = canonicalSubtitleCodecFamily(codecOrMime) ?: return null
        return if (isTextSubtitleCodecFamily(family)) "text" else family
    }

    /** Server row index to the stream's own track that plays the same subtitle. */
    fun twins(rows: List<PlayerSubtitleInfo>, tracks: List<PlayerTrackEntry>): Map<Int, PlayerTrackEntry> {
        if (rows.isEmpty() || tracks.isEmpty()) return emptyMap()
        val embedded = rows.filter { it.isEmbeddedSidecar() }
        if (embedded.isEmpty()) return emptyMap()
        // Tracks the player loaded from a server URL are the sidecars themselves.
        val mounted = resolvedMountedSubtitleTrackIndexes(tracks, rows)
        val inBand = tracks.filter { it.index !in mounted }
        val result = mutableMapOf<Int, PlayerTrackEntry>()
        val tracksByKey = inBand.groupBy { it.key() }
        embedded.groupBy { it.key() }.forEach { (key, group) ->
            if (key.language == null) return@forEach
            val candidates = tracksByKey[key] ?: return@forEach
            if (candidates.size != group.size) return@forEach
            group.zip(candidates).forEach { (row, track) -> result[row.index] = track }
        }
        return result
    }

    /**
     * The stream's own text tracks that no server row stands for (a stream the
     * server did not list embedded subtitles for). The menu shows them as
     * plain player tracks; the automatic subtitles must count them too.
     */
    fun playerOnly(rows: List<PlayerSubtitleInfo>, tracks: List<PlayerTrackEntry>): List<PlayerTrackEntry> {
        if (tracks.isEmpty()) return emptyList()
        val mounted = resolvedMountedSubtitleTrackIndexes(tracks, rows)
        val twinned = twins(rows, tracks).values.map { it.index }.toSet()
        return tracks.filter { it.index !in mounted && it.index !in twinned }
    }

    /** [identity], or the stream's own track when it names an embedded sidecar that has one. */
    fun preferInBand(
        identity: SubtitleIdentity,
        rows: List<PlayerSubtitleInfo>,
        tracks: List<PlayerTrackEntry>,
    ): SubtitleIdentity {
        val serverIndex = (identity as? SubtitleIdentity.ServerSidecar)?.serverIndex ?: return identity
        val track = twins(rows, tracks)[serverIndex] ?: return identity
        return tvSubtitleIdentity(track)
    }
}
