package eu.dragowing.davyflix.tour

import org.siloserver.silo.model.onboarding.OnboardingStep
import java.util.Locale

/**
 * Dutch copy for the tour. The server sends the steps in English only
 * (`internal/onboarding/steps.go` in DragoWing/DavyFlix); a device in Dutch
 * shows these instead, and a step without a text here keeps the server's.
 */
object DavyFlixTourTexts {
    private class Copy(val title: String, val body: String, val options: Map<String, String> = emptyMap())

    private val dutch = mapOf(
        "welcome" to Copy(
            "DavyFlix is net even anders",
            "Het meeste voelt vertrouwd als je Netflix, Plex of Jellyfin kent. Een paar dingen werken hier anders, en die laten we je in twee minuten zien.",
        ),
        "playback-quality" to Copy(
            "Kies je beeldkwaliteit",
            "Stel een maximum in en DavyFlix houdt zich eraan, ook op mobiele data. Je kunt het later per apparaat, bibliotheek of serie aanpassen.",
            mapOf("auto" to "Automatisch"),
        ),
        "subtitles" to Copy(
            "Ondertitels: één keer instellen",
            "Je taal en stijl gelden voor dit profiel op al je apparaten. De stijl pas je aan via Instellingen → Ondertitels.",
            mapOf(
                "auto" to "Alleen bij een andere taal",
                "always" to "Altijd aan",
                "off" to "Uit, tot ik ze aanzet",
            ),
        ),
        "favorites-watchlist" to Copy(
            "Favorieten en je kijklijst",
            "Van je favorieten leert DavyFlix wat je leuk vindt. Je kijklijst bewaart titels voor later en laat weten wanneer ze er zijn. Open een film of serie om hem toe te voegen.",
        ),
        "watch-together" to Copy(
            "Watch Party: samen kijken, ieder op de eigen bank",
            "Open een film, start een Watch Party en deel de link. Iedereen kijkt precies gelijk.",
        ),
        "audiobooks" to Copy(
            "Luisterboeken: verder waar je was",
            "Luister met hoofdstukken en bladwijzers. Je voortgang loopt gelijk op al je apparaten.",
        ),
        "requests" to Copy(
            "Mis je iets? Vraag het aan",
            "Bij Verzoeken blader je door alles, ook door wat nog niet op DavyFlix staat, en vraag je aan wat je wilt zien.",
        ),
        "recommendations" to Copy(
            "Aanbevelingen op jouw smaak",
            "DavyFlix leert van wat je hier kijkt en als favoriet kiest, niet van een algemene hitlijst. Hoe meer je kijkt, hoe beter je startscherm wordt.",
        ),
        "calendar-notifications" to Copy(
            "Agenda en meldingen",
            "De agenda toont wat eraan komt. Je krijgt een melding bij een nieuwe aflevering van een serie die je volgt, een titel van je kijklijst of nieuws over je aanvraag.",
        ),
        "handoff-taste" to Copy(
            "Kies wat je leuk vindt",
            "Kies minstens drie films of series waar je van houdt. Daarmee maakt DavyFlix aanbevelingen die bij jou passen.",
        ),
    )

    fun isDutch(locale: Locale = Locale.getDefault()): Boolean = locale.language == "nl"

    fun localize(step: OnboardingStep, locale: Locale = Locale.getDefault()): OnboardingStep {
        val copy = dutch[step.id]?.takeIf { isDutch(locale) } ?: return step
        return step.copy(
            title = copy.title,
            body = copy.body,
            setting = step.setting?.let { spec ->
                spec.copy(options = spec.options.map { it.copy(label = copy.options[it.value] ?: it.label) })
            },
        )
    }
}

/** The picker's and tour screen's own labels, Dutch on a Dutch device and English elsewhere. */
internal class TourLabels(private val nl: Boolean) {
    private fun t(dutch: String, english: String) = if (nl) dutch else english

    val tasteTitle = t("Wat vind je leuk?", "What do you like?")
    val tasteBody = t(
        "Kies films en series waar je van houdt. Daarmee maakt DavyFlix aanbevelingen die bij jou passen.",
        "Pick movies and shows you love. DavyFlix uses them to recommend titles that suit you.",
    )
    val done = t("Klaar", "Done")
    val close = t("Sluiten", "Close")
    val later = t("Later", "Later")
    val retry = t("Opnieuw proberen", "Try again")
    val saving = t("Aanbevelingen maken…", "Making recommendations…")
    val loadFailed = t("De titels konden niet worden geladen.", "The titles could not be loaded.")
    val saveFailed = t("Opslaan is niet gelukt. Probeer het opnieuw.", "Saving failed. Try again.")
    val empty = t("Er zijn nog geen titels om uit te kiezen.", "There are no titles to pick from yet.")
    val saved = t("Je aanbevelingen zijn bijgewerkt.", "Your recommendations are updated.")
    val skipTour = t("Tour overslaan", "Skip tour")
    val showMe = t("Laat zien", "Show me")
    val next = t("Volgende", "Next")
    val back = t("Terug", "Back")
    val pickTitles = t("Films en series kiezen", "Pick movies and shows")

    fun status(picked: Int, remaining: Int): String = when {
        remaining > 0 && picked == 0 -> t("Kies er minstens $remaining", "Pick at least $remaining")
        remaining > 0 -> t("$picked gekozen, nog $remaining", "$picked picked, $remaining to go")
        else -> t("$picked gekozen", "$picked picked")
    }
}
