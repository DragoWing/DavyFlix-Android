package eu.dragowing.davyflix.presence

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavController
import io.ktor.client.HttpClient
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.content.TextContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.koin.core.context.GlobalContext
import org.siloserver.silo.network.TokenManager
import org.siloserver.silo.network.authScope

/**
 * DavyFlix fork: live online and browsing status (see CLAUDE.md, "Live online-
 * en bladerstatus"). While a DavyFlix screen is in the foreground the app sends
 * `PUT /api/v2/davyflix/presence` every 15 seconds and on every screen change,
 * with a readable Dutch status ("Op het startscherm", "Bekijkt details van: …",
 * "Kijkt nu: … S01E03"). Going to the background sends
 * `DELETE /api/v2/davyflix/presence`, so Admin shows the device offline at once.
 *
 * The status comes from, most specific first: a screen that reports itself
 * ([Report]: detail, player, search, person), the navigation route
 * ([TrackNavigation]), or the DavyFlix activity on top (Live TV, Admin).
 * The client name ("DavyFlix Android" / "DavyFlix Android TV") and the device
 * come from the X-Silo-* headers every request carries.
 */
object DavyFlixPresence {
    /** What the viewer is doing; [activity] is one of the server's kinds. */
    data class Status(
        val activity: String,
        val label: String,
        val title: String? = null,
        val itemId: String? = null,
        /** The version Play opens on this title, so the server prepares exactly that one. */
        val fileId: Int? = null,
    )

    private const val HEARTBEAT_MS = 15_000L
    private const val CHANGE_DEBOUNCE_MS = 700L
    private const val FOCUS_REST_MS = 600L
    private const val CARDS_IN_VIEW_MAX = 6
    private const val CARD_NAMED_AGAIN_MS = 10 * 60_000L
    private const val PATH = "/api/v2/davyflix/presence"

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var installed = false
    private var startedActivities = 0
    /** The visible activities, newest last. The phone's small video window stays visible while others stop. */
    private val started = LinkedHashSet<Activity>()
    private var resumed: Activity? = null
    private var loop: Job? = null
    private var lastSent: String? = null

    /** The card the TV focus rests on, so the server can prepare that title; the label stays the screen's. */
    private var focusedItemId: String? = null

    /** The phone has no focus: the cards that stay in view, in the order they came in, and when each was last named. */
    private val cardsInView = LinkedHashSet<String>()
    private val cardsNamed = HashMap<String, Long>()

    /** Navigation routes per nav controller, with whether it is the TV's outer graph. */
    private val routeStatuses = LinkedHashMap<Any, Pair<Boolean, Status?>>()
    /** Screens that reported themselves, newest last, with the activity they live in. */
    private val screenStatuses = LinkedHashMap<Any, Pair<Activity?, Status>>()

    private val changed = Runnable { sendNow() }

    fun install(app: Application) {
        if (installed) return
        installed = true
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                startedActivities += 1
                started.remove(activity)
                started.add(activity)
                if (startedActivities == 1) startLoop()
            }

            override fun onActivityResumed(activity: Activity) {
                resumed = activity
                onChanged()
            }

            override fun onActivityStopped(activity: Activity) {
                startedActivities = (startedActivities - 1).coerceAtLeast(0)
                started.remove(activity)
                if (startedActivities == 0) {
                    loop?.cancel()
                    loop = null
                    main.removeCallbacks(changed)
                    leave()
                } else {
                    onChanged()
                }
            }

            override fun onActivityDestroyed(activity: Activity) {
                if (resumed === activity) resumed = null
                screenStatuses.entries.removeAll { it.value.first === activity }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        })
    }

    /** Follows a navigation graph. [shell] marks the TV's outer graph, whose "main" defers to the tab graph. */
    @Composable
    fun TrackNavigation(navController: NavController, shell: Boolean = false) {
        DisposableEffect(navController) {
            val key = Any()
            val listener = NavController.OnDestinationChangedListener { _, destination, _ ->
                routeStatuses[key] = shell to routeStatus(destination.route)
                onChanged()
            }
            navController.addOnDestinationChangedListener(listener)
            onDispose {
                navController.removeOnDestinationChangedListener(listener)
                routeStatuses.remove(key)
                onChanged()
            }
        }
    }

    /** Reports this screen's status while it is shown; null reports nothing. */
    @Composable
    fun Report(status: Status?) {
        val context = LocalContext.current
        val activity = remember(context) { context.findActivity() }
        val key = remember { Any() }
        DisposableEffect(status) {
            if (status != null) {
                screenStatuses.remove(key)
                screenStatuses[key] = activity to status
                onChanged()
            }
            onDispose {
                if (screenStatuses.remove(key) != null) onChanged()
            }
        }
    }

    /**
     * Tells the server which card the focus rests on. It then prepares that title in the background, so it starts
     * quickly (see CLAUDE.md, "Titels vooraf klaarzetten"). Call it from an effect keyed on the focused card.
     */
    suspend fun focusRests(itemId: String?) {
        if (itemId.isNullOrBlank()) return
        delay(FOCUS_REST_MS)
        focusedItemId = itemId
        try {
            onChanged()
            awaitCancellation()
        } finally {
            if (focusedItemId == itemId) focusedItemId = null
        }
    }

    /**
     * The phone's counterpart of [focusRests]: a card that stays in view gets its title prepared. The cards are
     * named one at a time, at most [CARDS_IN_VIEW_MAX] of those in view; the server bounds the work itself.
     */
    @Composable
    fun preparesInView(itemId: String, type: String): Modifier {
        if (type.lowercase() !in setOf("movie", "series", "episode")) return Modifier
        DisposableEffect(itemId) { onDispose { cardsInView.remove(itemId) } }
        return Modifier.onVisibilityChanged(minDurationMs = FOCUS_REST_MS, minFractionVisible = 0.8f) { visible ->
            if (!visible) {
                cardsInView.remove(itemId)
            } else if (cardsInView.add(itemId)) {
                onChanged()
            }
        }
    }

    /** The next card in view the server has not heard of lately, or null. */
    private fun nextCardInView(now: Long): String? = cardsInView.take(CARDS_IN_VIEW_MAX)
        .firstOrNull { id -> cardsNamed[id]?.let { now - it >= CARD_NAMED_AGAIN_MS } ?: true }

    fun detail(title: String?, itemId: String? = null, fileId: Int? = null): Status =
        title?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { Status("detail", "Bekijkt details van: $it", it, itemId, fileId) }
            ?: Status("detail", "Bekijkt details", itemId = itemId, fileId = fileId)

    fun watching(title: String?, season: Int? = null, episode: Int? = null, itemId: String? = null): Status {
        val name = title?.trim().orEmpty()
        val code = if (season != null && episode != null) " S%02dE%02d".format(season, episode) else ""
        val shown = (name + code).trim()
        return if (shown.isEmpty()) Status("watching", "Kijkt nu een video", itemId = itemId)
        else Status("watching", "Kijkt nu: $shown", shown, itemId)
    }

    fun watchingLive(channel: String?): Status {
        val name = channel?.trim().orEmpty()
        return if (name.isEmpty()) Status("live_tv", "Kijkt Live")
        else Status("live_tv", "Kijkt nu live: $name", name)
    }

    fun search(query: String?): Status {
        val q = query?.trim().orEmpty()
        return if (q.isEmpty()) Status("search", "Zoekt") else Status("search", "Zoekt naar: \"$q\"", q)
    }

    /** The status for a phone or TV route; null when the route says nothing (the TV shell). */
    internal fun routeStatus(route: String?): Status? {
        val r = route ?: return null
        fun browse(label: String) = Status("browse", label)
        return when {
            r == "main" -> null
            r == "home" || r == "main/home" || r == "main/video" -> Status("home", "Op het startscherm")
            r == "libraries" || r == "main/libraries" -> browse("Bladert door Bibliotheken")
            r == "main/movies" -> browse("Bladert door Films")
            r == "main/series" -> browse("Bladert door Series")
            r == "main/music" || r == "main/audio" -> browse("Bladert door Muziek")
            r == "main/audiobooks" -> browse("Bladert door Luisterboeken")
            r == "recommendations" || r == "main/foryou" -> browse("Bladert door Voor jou")
            r == "calendar" || r == "main/calendar" -> browse("Bekijkt de agenda")
            r == "downloads" -> browse("Bekijkt downloads")
            r == "inbox" -> Status("other", "Bekijkt meldingen")
            r.startsWith("davyflix_live_tv") -> Status("live_tv", "Bladert door de Live-gids")
            r.startsWith("search") || r == "main/search" -> search(null)
            r.startsWith("item/") || r.startsWith("person/") || r.startsWith("main/request/") ||
                r.startsWith("requests/detail/") -> detail(null)
            r.startsWith("player/") -> watching(null)
            r.startsWith("audiobook/") -> Status("other", "Luistert naar een luisterboek")
            r.startsWith("reader/") -> Status("other", "Leest een boek")
            r.startsWith("browse") || r == "main/browse" || r.startsWith("collection") ||
                r.startsWith("section/") || r.startsWith("box_set/") || r == "main/collections" ->
                browse("Bladert door de bibliotheek")
            r == "favorites" || r == "main/favorites" -> browse("Bekijkt favorieten")
            r == "watchlist" || r == "main/watchlist" -> browse("Bekijkt de kijklijst")
            r == "history" || r == "main/history" -> browse("Bekijkt de kijkgeschiedenis")
            r == "personal_lists" -> browse("Bekijkt eigen lijsten")
            r.startsWith("requests") || r.startsWith("main/requests") -> browse("Bladert door Verzoeken")
            r.startsWith("settings") || r == "main/settings" || r.startsWith("diagnostics") ->
                Status("settings", "In de instellingen")
            r.startsWith("profiles") || r.startsWith("change_account") -> Status("profiles", "Kiest een profiel")
            r.startsWith("watch_party") -> Status("other", "In een Watch Party")
            r == "admin" -> Status("admin", "In Serverbeheer")
            r.startsWith("server_") || r.startsWith("login") || r == "setup" || r == "signup" ||
                r.startsWith("invite_claim") || r == "onboarding_tour" -> null
            else -> Status("other", "In de app")
        }
    }

    /** The DavyFlix activities that are a screen of their own. */
    private fun activityStatus(activity: Activity): Status? = when (activity.javaClass.simpleName) {
        "LiveTvActivity" -> Status("live_tv", "Bladert door de Live-gids")
        "LiveTvPlayerActivity", "LiveTvTvPlayerActivity" -> watchingLive(null)
        "AdminActivity" -> Status("admin", "In Serverbeheer")
        "IptvSettingsActivity" -> Status("settings", "In de IPTV-instellingen")
        "DavyFlixThemeActivity" -> Status("settings", "Kiest een thema")
        "DavyFlixAvatarActivity" -> Status("settings", "Kiest een avatar")
        "DavyFlixTourActivity" -> Status("other", "Volgt de rondleiding")
        "DavyFlixWrappedActivity" -> Status("browse", "Bekijkt DavyFlix Wrapped")
        "DavyFlixUpdateActivity" -> Status("other", "Werkt de app bij")
        else -> null
    }

    private fun current(): Status? {
        val top = resumed?.takeIf { it in started } ?: started.lastOrNull()
        screenStatuses.values.lastOrNull { it.first === top }?.let { return it.second }
        if (top != null) activityStatus(top)?.let { return it }
        val routes = routeStatuses.values
        // The TV's outer graph names detail and player pages; on its shell
        // route ("main") the tab graph inside it says where the viewer is.
        routes.firstOrNull { it.first }?.second?.let { return it }
        return routes.lastOrNull { !it.first && it.second != null }?.second
    }

    private fun onChanged() {
        if (!installed || startedActivities == 0) return
        main.removeCallbacks(changed)
        main.postDelayed(changed, CHANGE_DEBOUNCE_MS)
    }

    private fun startLoop() {
        loop?.cancel()
        lastSent = null
        loop = scope.launch {
            delay(CHANGE_DEBOUNCE_MS)
            while (true) {
                main.post { sendNow(force = true) }
                delay(HEARTBEAT_MS)
            }
        }
    }

    private fun sendNow(force: Boolean = false) {
        if (startedActivities == 0) return
        val now = SystemClock.elapsedRealtime()
        val status = current()?.let {
            if (it.itemId == null && it.activity in setOf("home", "browse")) {
                it.copy(itemId = focusedItemId ?: nextCardInView(now)?.also { card -> cardsNamed[card] = now })
            } else {
                it
            }
        } ?: return
        // The next card in view follows in a report of its own.
        if (status.itemId != null && status.itemId != focusedItemId && nextCardInView(now) != null) onChanged()
        val fingerprint = "${status.activity}|${status.label}|${status.itemId}|${status.fileId}"
        if (!force && fingerprint == lastSent) return
        lastSent = fingerprint
        val body = JSONObject().apply {
            put("activity", status.activity)
            put("label", status.label.take(300))
            status.title?.let { put("title", it.take(300)) }
            status.itemId?.let { put("item_id", it.take(200)) }
            status.fileId?.let { put("file_id", it.toString()) }
        }
        scope.launch { call(HttpMethod.Put, body) }
    }

    private fun leave() {
        lastSent = null
        scope.launch { call(HttpMethod.Delete, null) }
    }

    private suspend fun call(method: HttpMethod, body: JSONObject?) {
        try {
            val koin = GlobalContext.getOrNull() ?: return
            val snapshot = koin.get<TokenManager>().snapshotCurrentScope() ?: return
            koin.get<HttpClient>().request(snapshot.serverUrl.trimEnd('/') + PATH) {
                this.method = method
                authScope(snapshot)
                if (body != null) setBody(TextContent(body.toString(), ContentType.Application.Json))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Best effort: the next heartbeat tries again.
        }
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
