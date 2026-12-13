package eu.dragowing.davyflix.streams

import org.siloserver.silo.model.catalog.AudioTrack
import org.siloserver.silo.model.catalog.FileVersion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StreamCardFormatterTest {

    private fun virtual(label: String, releaseName: String? = null, size: Long = 0) = FileVersion(
        fileId = 1,
        filePath = "virtual://movies/abc?result=1",
        container = "virtual",
        editionRaw = label,
        releaseName = releaseName,
        fileSize = size,
    )

    private fun texts(info: StreamCardInfo) = info.badges.map { it.text }

    @Test fun aioStreamsFormatterLabel() {
        val info = StreamCardFormatter.format(
            virtual(
                "[RD⚡] AIOStreams 4K\n" +
                    "🎥 BluRay REMUX 🎞️ HEVC\n" +
                    "📺 DV | HDR10 🎧 Atmos | TrueHD 🔊 7.1\n" +
                    "📦 58.3 GB\n" +
                    "🔍 Torrentio\n" +
                    "🌎 English | German\n" +
                    "💬 Dutch\n" +
                    "📄 Dune.Part.Two.2024.2160p.UHD.BluRay.REMUX.DV.HDR.HEVC.TrueHD.Atmos.7.1-FGT.mkv",
            ),
        )
        assertEquals(
            listOf("4K", "REMUX", "Dolby Vision", "HDR10", "HEVC", "Atmos", "TrueHD 7.1", "58.3 GB", "⚡ RD Instant"),
            texts(info),
        )
        assertEquals("Torrentio", info.addon)
        assertEquals("Dune Part Two 2024 2160p UHD BluRay REMUX DV HDR HEVC TrueHD Atmos 7.1-FGT", info.title)
        // The subtitle line (Dutch) is not an audio language.
        assertEquals(listOf("🇬🇧 Engels", "🇩🇪 Duits", "Multi / Dual Audio"), info.languages.map { it.label })
    }

    @Test fun torrentioStyleLabelWithFlagsAndUncached() {
        val info = StreamCardFormatter.format(
            virtual(
                "[RD download] Torrentio\n1080p\n" +
                    "Movie.2023.1080p.WEB-DL.DDP5.1.H.264-GRP\n👤 42 💾 4.2 GB ⚙️ ThePirateBay\n🇬🇧 / 🇮🇹",
            ),
            originalLanguage = "en",
        )
        assertTrue("⏳ RD download" in texts(info))
        assertFalse(info.badges.any { it.kind == StreamBadgeKind.Cached })
        assertTrue("1080p" in texts(info))
        assertTrue("WEB-DL" in texts(info))
        assertTrue("H.264" in texts(info))
        assertTrue("EAC3 5.1" in texts(info))
        assertTrue("4.2 GB" in texts(info))
        assertEquals("Torrentio", info.addon)
        assertEquals(listOf("🇬🇧 Engels", "🇮🇹 Italiaans Dub", "Multi / Dual Audio"), info.languages.map { it.label })
    }

    @Test fun structuredFieldsWinAndSizeFormats() {
        val version = virtual("⚡ TB 1080p\nStremThru Torz", releaseName = "Show.S01E01.German.DL.1080p.WEB.x265-GRP", size = 19_756_849_561)
            .copy(resolution = "2160p", codecVideo = "hevc", audioTracks = listOf(AudioTrack(language = "ger", channels = 6, codec = "eac3")))
        val info = StreamCardFormatter.format(version)
        assertEquals("4K", texts(info).first())
        assertTrue("18.4 GB" in texts(info))
        assertTrue("⚡ TB Instant" in texts(info))
        assertEquals("StremThru Torz", info.addon)
        assertEquals("🇩🇪 Duits", info.languages.first().label)
        assertTrue(info.languages.any { it.code == StreamLanguage.MULTI })
    }

    @Test fun localFileHasNoCacheBadge() {
        val info = StreamCardFormatter.format(
            FileVersion(fileId = 2, fileName = "Film.2020.1080p.BluRay.x264.mkv", resolution = "1080p", container = "mkv"),
        )
        assertFalse(info.badges.any { it.kind == StreamBadgeKind.Cached || it.kind == StreamBadgeKind.Uncached })
        assertEquals("Film 2020 1080p BluRay x264", info.title)
        assertNull(info.addon)
    }
}
