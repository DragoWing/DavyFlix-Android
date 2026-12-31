package org.siloserver.silo.overlays

import java.util.Locale

/**
 * DavyFlix: the texts for a title no source has a stream of. The same as
 * `web/src/davyflix/overlays/unavailable.ts` in the server fork; change them together.
 */
object DavyFlixUnavailable {

    private fun isDutch(): Boolean = Locale.getDefault().language == "nl"

    fun label(): String = if (isDutch()) "Niet beschikbaar" else "Not available"

    /** The line on the title page. */
    fun note(type: String): String = if (isDutch()) {
        val title = when (type) {
            "series" -> "serie"
            "episode" -> "aflevering"
            else -> "film"
        }
        "Niet beschikbaar: er is geen stream van deze $title gevonden. DavyFlix blijft af en toe zoeken."
    } else {
        val title = when (type) {
            "series" -> "show"
            "episode" -> "episode"
            else -> "movie"
        }
        "Not available: no stream of this $title was found. DavyFlix keeps looking now and then."
    }
}
