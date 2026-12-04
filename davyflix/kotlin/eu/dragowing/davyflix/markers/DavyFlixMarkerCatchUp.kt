package eu.dragowing.davyflix.markers

import kotlinx.coroutines.delay

/**
 * DavyFlix: the server looks an episode's intro up on TheIntroDB when playback
 * starts, and for AIOStreams (`virtual://`) streams that answer only lands after
 * the stream has been probed. The player normally hears about it through the
 * `markers_updated` event, or reads it again when the control socket opens. When
 * that socket is late or keeps reconnecting, the "Intro overslaan" button never
 * shows. This re-reads the playing file's markers a few times during the first
 * minutes of an episode, and stops as soon as an intro is known.
 */
object DavyFlixMarkerCatchUp {
    private val READ_AT_MS = longArrayOf(15_000L, 40_000L, 90_000L)

    suspend fun run(
        isEpisode: () -> Boolean,
        hasIntro: () -> Boolean,
        reconcile: () -> Unit,
    ) {
        var waited = 0L
        for (at in READ_AT_MS) {
            delay(at - waited)
            waited = at
            if (!isEpisode() || hasIntro()) return
            reconcile()
        }
    }
}
