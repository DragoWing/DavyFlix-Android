package eu.dragowing.davyflix.aisubs

import org.siloserver.silo.model.playback.PlayerSubtitleInfo
import org.siloserver.silo.model.playback.SUBTITLE_DELIVERY_SIDECAR
import org.siloserver.silo.model.playback.SubtitleIdentity
import org.siloserver.silo.tv.ui.screens.player.PlayerTrackEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class TvInBandSubtitlesTest {
    private fun row(index: Int, language: String, label: String? = null) = PlayerSubtitleInfo(
        index = index,
        language = language,
        codec = "subrip",
        label = label,
        source = "embedded",
        url = "https://server.invalid/subtitles/$index.vtt",
        serverDelivery = SUBTITLE_DELIVERY_SIDECAR,
    )

    private fun track(index: Int, language: String, sdh: Boolean = false) = PlayerTrackEntry(
        index = index,
        label = "",
        language = language,
        isSelected = false,
        codecOrMime = "application/x-subrip",
        isHearingImpaired = sdh,
        trackId = "${index + 3}",
    )

    @Test
    fun `embedded sidecar rows pair with the stream's own tracks`() {
        val rows = listOf(row(0, "eng"), row(1, "eng", label = "English SDH"))
        val tracks = listOf(track(0, "en"), track(1, "en", sdh = true))
        val twins = TvInBandSubtitles.twins(rows, tracks)
        assertEquals(mapOf(0 to tracks[0], 1 to tracks[1]), twins)
        assertIs<SubtitleIdentity.LocalMedia3>(
            TvInBandSubtitles.preferInBand(SubtitleIdentity.ServerSidecar(1), rows, tracks),
        )
    }

    @Test
    fun `no pairing when the counts differ or the stream lists nothing`() {
        val rows = listOf(row(0, "eng"), row(1, "eng"))
        assertEquals(emptyMap(), TvInBandSubtitles.twins(rows, listOf(track(0, "en"))))
        val sidecar = SubtitleIdentity.ServerSidecar(0)
        assertEquals(sidecar, TvInBandSubtitles.preferInBand(sidecar, rows, emptyList()))
    }
}
