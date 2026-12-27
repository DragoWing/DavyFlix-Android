package eu.dragowing.davyflix.wrapped

import java.time.LocalDate
import kotlin.math.ceil
import kotlin.math.roundToInt

// The rules and Dutch texts of the recap. They follow the website
// (web/src/components/wrapped/ and `web.wrapped.*` in web/src/locales/nl.json of
// DragoWing/DavyFlix), so a profile reads the same story everywhere.

internal const val WRAPPED_NAME = "DavyFlix Wrapped"

private val MONTHS = listOf(
    "januari", "februari", "maart", "april", "mei", "juni",
    "juli", "augustus", "september", "oktober", "november", "december",
)
private val SHORT_MONTHS = listOf("jan", "feb", "mrt", "apr", "mei", "jun", "jul", "aug", "sep", "okt", "nov", "dec")
private val WEEKDAYS = listOf("maandag", "dinsdag", "woensdag", "donderdag", "vrijdag", "zaterdag", "zondag")

internal fun monthName(index: Int) = MONTHS[index]
internal fun shortMonth(index: Int) = SHORT_MONTHS[index]
internal fun dateText(date: LocalDate) = "${date.dayOfMonth} ${SHORT_MONTHS[date.monthValue - 1]} ${date.year}"
internal fun count(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"
internal fun episodesText(n: Int) = count(n, "aflevering", "afleveringen")

internal fun durationText(seconds: Double): String {
    if (seconds < 60) return "${ceil(seconds).toInt()} s"
    val minutes = (seconds / 60).roundToInt()
    return if (minutes < 60) "$minutes min" else "${minutes / 60} u ${minutes % 60} min"
}

/**
 * The year whose recap is in season, or null: 17 December through 16 January
 * belong to one recap.
 */
internal fun wrappedSeason(today: LocalDate): Int? = when {
    today.monthValue == 12 && today.dayOfMonth >= 17 -> today.year
    today.monthValue == 1 && today.dayOfMonth <= 16 -> today.year - 1
    else -> null
}

/** Every title in the report once, most watched first. */
internal fun WrappedReport.allTitles(): List<WrappedTitle> =
    (topSeries + topMovies + monthlyWinners + listOfNotNull(episodeRun, rewatch, firstTitle, latestTitle))
        .sortedByDescending { it.watchSeconds }
        .distinctBy { Triple(it.kind, it.title, it.year) }

internal fun WrappedReport.wallTitles() = allTitles().filter { it.posterUrl != null }.take(6)

internal enum class WatchingStyle(val label: String, val tease: String) {
    Rewatcher("Favoriet op herhaling", "Je hebt een hele bibliotheek vol films die je nog nooit hebt gezien, en toch koos je weer deze."),
    Premiere("Als eerste op play", "Niemand krijgt de kans om een nieuwe aflevering voor je te verklappen."),
    Season("Een heel seizoen in één keer", "Staat er een heel seizoen klaar, dan zie je geen reden om het over maanden uit te smeren."),
    OldSoul("Nieuwe releases kunnen wachten", "Jij laat iedereen eerst de nieuwe releases testen en gaat zelf meteen naar de klassiekers."),
    Cinephile("Films eerst", "Vraagt een serie om meerdere seizoenen, dan kies je beleefd toch een film."),
    Loyalist("Het hele jaar één serie", "Je neuriet de herkenningsmelodie waarschijnlijk zonder het zelf te merken."),
    Sampler("Elke serie even proberen", "Je geeft heel wat series een kans voordat je beslist welke een tweede bezoek verdienen."),
    Binger("Nog één aflevering", "Niemand gelooft je nog als je zegt dat je maar één aflevering kijkt."),
    Ritual("Precies op schema", "Jij drukt elke dag trouwer op play dan de meeste treinen op tijd rijden."),
    Explorer("Van alles een beetje", "Wie je geschiedenis bekijkt, kan niet raden wat je hierna afspeelt."),
}

private const val HOUR = 3600.0

/**
 * Each habit scores 1 when it is strong enough to count and at most 2, so one
 * extreme habit does not win every year. On a tie the earlier, less common
 * habit wins. Same scores as `wrappedStyle.ts` on the website.
 */
internal fun watchingStyle(r: WrappedReport): WatchingStyle? {
    if (r.watchSeconds < 5 * HOUR) return null
    val topSeries = r.topSeries.firstOrNull()?.watchSeconds ?: 0.0
    val scores = listOf(
        WatchingStyle.Rewatcher to (r.rewatch?.watches ?: 0) / 3.0,
        WatchingStyle.Premiere to r.premiereEpisodes / 15.0,
        WatchingStyle.Season to (r.seasonTitle?.episodes ?: 0) / 8.0,
        WatchingStyle.OldSoul to if (r.decade in 1..1999 && r.movies + r.episodes >= 10) 1.5 else 0.0,
        WatchingStyle.Cinephile to if (r.movies > r.episodes) r.movies / 25.0 else 0.0,
        WatchingStyle.Loyalist to if (topSeries >= 10 * HOUR) topSeries / r.watchSeconds / 0.3 else 0.0,
        WatchingStyle.Sampler to if (r.series >= 10) r.seriesSampled.toDouble() / r.series / 0.4 else 0.0,
        WatchingStyle.Binger to (r.episodeRun?.episodes ?: 0) / 6.0,
        WatchingStyle.Ritual to r.longestStreak / 10.0,
    )
    return scores.map { it.first to it.second.coerceAtMost(2.0) }
        .filter { it.second >= 1.0 }
        .maxByOrNull { it.second }?.first ?: WatchingStyle.Explorer
}

internal fun styleTitle(style: WatchingStyle, r: WrappedReport): WrappedTitle? = when (style) {
    WatchingStyle.Rewatcher -> r.rewatch
    WatchingStyle.Premiere -> r.premiereTitle
    WatchingStyle.Season -> r.seasonTitle
    WatchingStyle.Binger -> r.episodeRun
    WatchingStyle.Loyalist -> r.topSeries.firstOrNull()
    WatchingStyle.OldSoul -> r.decadeTitle
    else -> null
}

internal fun styleProof(style: WatchingStyle, r: WrappedReport): String = when (style) {
    WatchingStyle.Rewatcher -> "Je keek ${r.rewatch?.title.orEmpty()} ${r.rewatch?.watches ?: 0} keer van begin tot eind."
    WatchingStyle.Premiere -> "Je keek ${episodesText(r.premiereEpisodes)} op de dag van uitzending."
    WatchingStyle.Season ->
        "Je keek een heel seizoen van ${r.seasonTitle?.title.orEmpty()} " +
            "(${episodesText(r.seasonTitle?.episodes ?: 0)}) uit in ${count(r.seasonDays, "dag", "dagen")}."
    WatchingStyle.OldSoul -> "Je keek meer naar titels uit de jaren ${r.decade} dan uit enig ander decennium."
    WatchingStyle.Cinephile -> "Je keek dit jaar ${count(r.movies, "film", "films")}."
    WatchingStyle.Loyalist -> {
        val top = r.topSeries.firstOrNull()
        "Je hebt dit jaar ${durationText(top?.watchSeconds ?: 0.0)} naar ${top?.title.orEmpty()} gekeken."
    }
    WatchingStyle.Sampler -> "Van ${r.seriesSampled} van de ${r.series} series keek je dit jaar telkens één aflevering."
    WatchingStyle.Binger -> "Je keek ${episodesText(r.episodeRun?.episodes ?: 0)} van ${r.episodeRun?.title.orEmpty()} op één dag."
    WatchingStyle.Ritual -> "Je langste reeks was ${r.longestStreak} dagen op rij."
    WatchingStyle.Explorer ->
        "Je keek ${r.movies + r.episodes} verschillende films en afleveringen, en geen enkel patroon sprong eruit."
}

internal data class Habit(val label: String, val line: String, val figure: String? = null, val item: WrappedTitle? = null)

internal fun viewingHabits(r: WrappedReport): List<Habit> = buildList {
    r.premiereTitle?.takeIf { it.episodes >= 2 }?.let {
        add(
            Habit(
                "Gekeken op de dag van uitzending",
                "Je keek ${episodesText(it.episodes)} van ${it.title} op de dag van uitzending.",
                item = it,
            ),
        )
    }
    r.seasonTitle?.let {
        add(
            Habit(
                "Heel seizoen achter elkaar",
                "Je keek ${it.title} seizoen ${r.seasonNumber} (${episodesText(it.episodes)}) uit in " +
                    "${count(r.seasonDays, "dag", "dagen")}.",
                item = it,
            ),
        )
    }
    WEEKDAYS.getOrNull(r.weekday - 1)?.let { day ->
        add(
            Habit(
                "Je grootste kijkdag",
                "${day.replaceFirstChar(Char::uppercase)} was je grootste kijkdag, met ${durationText(r.weekdaySeconds)} over het hele jaar.",
                figure = day,
            ),
        )
    }
    if (r.seriesSampled >= 5) {
        add(
            Habit(
                "Eén aflevering per serie",
                "Van ${r.seriesSampled} van de ${r.series} series keek je dit jaar telkens maar één aflevering.",
                figure = r.seriesSampled.toString(),
            ),
        )
    }
}

/** The scenes of the story, in order. A fact the year does not have is left out. */
internal enum class Scene {
    Time, Origins, FirstTitle, Mix, TopShows, TopMovies, EpisodeRun, Rewatch, Actor, Taste, Streak, Rhythm, LatestTitle,
    Habits, Style, Finale,
}

internal fun scenesOf(r: WrappedReport): List<Scene> = buildList {
    add(Scene.Time)
    if (r.firstWatchedOn != null || r.imports.isNotEmpty()) add(Scene.Origins)
    if (r.watchSeconds <= 0) return@buildList
    if (r.firstTitle != null) add(Scene.FirstTitle)
    if (r.movies > 0 || r.episodes > 0) add(Scene.Mix)
    if (r.topSeries.isNotEmpty()) add(Scene.TopShows)
    if (r.topMovies.isNotEmpty()) add(Scene.TopMovies)
    if ((r.episodeRun?.episodes ?: 0) > 0) add(Scene.EpisodeRun)
    if ((r.rewatch?.watches ?: 0) > 0) add(Scene.Rewatch)
    if (r.actor != null && r.actorTitles > 0) add(Scene.Actor)
    if (r.genre != null || r.decade > 0) add(Scene.Taste)
    if (r.longestStreak > 1) add(Scene.Streak)
    add(Scene.Rhythm)
    val first = r.firstTitle
    val latest = r.latestTitle
    if (latest != null &&
        (first == null || latest.day != first.day || latest.title != first.title || latest.year != first.year || latest.kind != first.kind)
    ) {
        add(Scene.LatestTitle)
    }
    if (viewingHabits(r).size >= 2) add(Scene.Habits)
    if (watchingStyle(r) != null) add(Scene.Style)
    add(Scene.Finale)
}

/** The still behind a scene always belongs to the fact on it. */
internal fun backdropOf(scene: Scene, r: WrappedReport): String? = when (scene) {
    Scene.Time -> r.allTitles().firstOrNull()
    Scene.Origins -> r.originTitle
    Scene.FirstTitle -> r.firstTitle
    Scene.Mix, Scene.TopMovies -> r.topMovies.firstOrNull()
    Scene.TopShows -> r.topSeries.firstOrNull()
    Scene.EpisodeRun -> r.episodeRun
    Scene.Rewatch -> r.rewatch
    Scene.Actor -> r.actorWorks.firstOrNull()
    Scene.Taste -> r.genreTitle ?: r.decadeTitle
    Scene.Streak -> r.streakTitle
    Scene.LatestTitle -> r.latestTitle
    Scene.Habits -> viewingHabits(r).firstNotNullOfOrNull { it.item }
    Scene.Style -> watchingStyle(r)?.let { styleTitle(it, r) } ?: r.wallTitles().lastOrNull()
    Scene.Rhythm, Scene.Finale -> null
}?.backdropUrl
