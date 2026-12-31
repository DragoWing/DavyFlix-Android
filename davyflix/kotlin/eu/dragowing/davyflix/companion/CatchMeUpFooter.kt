package eu.dragowing.davyflix.companion

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import eu.dragowing.davyflix.tour.DavyFlixTourTexts
import org.siloserver.silo.common.R
import org.siloserver.silo.companion.CatchMeUpState

/**
 * The line under Catch Me Up that says what the recap was written from. An
 * AIOStreams episode can have no subtitles anywhere; the server then recaps its
 * description, and the panel says so. Same rule and words as the website
 * (`web/src/davyflix/companion.ts` in the server fork).
 */
@Composable
fun catchMeUpFooter(state: CatchMeUpState): String = when {
    !state.readsOnlyDescriptions() -> stringResource(R.string.watchCompanion_footer_plain)
    DavyFlixTourTexts.isDutch() -> "AI-samenvatting van de afleveringsbeschrijvingen; er zijn geen ondertitels gevonden."
    else -> "AI summary of the episode descriptions; no subtitles were found."
}

private fun CatchMeUpState.readsOnlyDescriptions(): Boolean {
    val sentences = stops.flatMap { it.sentences }
    return sentences.isNotEmpty() && sentences.none { it.line != null } && soFar.bullets.isEmpty()
}
