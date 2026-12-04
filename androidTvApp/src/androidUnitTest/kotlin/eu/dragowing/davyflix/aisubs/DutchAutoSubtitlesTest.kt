package eu.dragowing.davyflix.aisubs

import org.siloserver.silo.model.subtitles.SubtitleResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DutchAutoSubtitlesTest {
    @Test
    fun `only a real language code starts the search`() {
        assertEquals("en", DutchAutoSubtitles.targetLanguage("eng"))
        assertEquals("nl", DutchAutoSubtitles.targetLanguage("nl-NL"))
        assertNull(DutchAutoSubtitles.targetLanguage(""))
        assertNull(DutchAutoSubtitles.targetLanguage("und"))
        assertNull(DutchAutoSubtitles.targetLanguage(null))
    }

    @Test
    fun `best picks a result in the asked language`() {
        fun result(id: String, language: String, score: Double) =
            SubtitleResult(id = id, provider = "opensubtitles", language = language, releaseName = id, format = "srt", score = score)
        val results = listOf(result("nl", "nl", 90.0), result("en-low", "en", 10.0), result("en-high", "eng", 80.0))
        assertEquals("en-high", DutchAutoSubtitles.best(results, "en")?.id)
        assertEquals("nl", DutchAutoSubtitles.best(results)?.id)
        assertNull(DutchAutoSubtitles.best(results, "de"))
    }
}
