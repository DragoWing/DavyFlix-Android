package eu.dragowing.davyflix.theme

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import eu.dragowing.davyflix.DavyFlixServer
import io.ktor.client.HttpClient
import io.ktor.client.plugins.ResponseException
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.koin.core.context.GlobalContext
import org.siloserver.silo.network.TokenManager

/**
 * DavyFlix fork: keeps the holiday theme (see [DavyFlixHoliday]) in step with
 * the server. The administrator's mode comes from the public
 * `GET /api/v2/davyflix/holiday-theme`; `auto` is resolved on the device's own
 * date, so a holiday starts and ends at local midnight even without a new
 * request. The last mode is cached, so a cold start paints the holiday at once.
 *
 * Installed by [DavyFlixThemeController.install]. Asks the server when the app
 * comes to the foreground (at most every 15 minutes, or at once after an
 * administrator changes the mode with [refresh]) and checks the date every
 * minute.
 */
object DavyFlixHolidayController {
    private const val PREFS = "davyflix_holiday"
    private const val MODE = "mode"
    private const val REFRESH_INTERVAL_MS = 15 * 60_000L
    private const val PATH = "/api/v2/davyflix/holiday-theme"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var appContext: Context
    private var mode = DavyFlixHoliday.MODE_AUTO

    @Volatile
    private var lastRefreshAt = 0L

    fun install(app: Application) {
        appContext = app.applicationContext
        mode = DavyFlixHoliday.parseMode(prefs().getString(MODE, null))
        reapply()
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                reapply()
                if (lastRefreshAt == 0L || SystemClock.elapsedRealtime() - lastRefreshAt > REFRESH_INTERVAL_MS) refresh()
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        // The date can change while the app stays open.
        scope.launch {
            while (true) {
                delay(60_000L)
                reapply()
            }
        }
    }

    /** Reads the administrator's mode from the server and applies it. */
    fun refresh(force: Boolean = false) {
        if (!::appContext.isInitialized) return
        if (!force && SystemClock.elapsedRealtime() - lastRefreshAt < 2_000L) return
        lastRefreshAt = SystemClock.elapsedRealtime()
        scope.launch {
            val fetched = try {
                withContext(Dispatchers.IO) { fetchMode() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: return@launch
            mode = fetched
            prefs().edit().putString(MODE, fetched).apply()
            reapply()
        }
    }

    private suspend fun fetchMode(): String? {
        val koin = GlobalContext.get()
        val serverUrl = runCatching { koin.get<TokenManager>().snapshotCurrentScope()?.serverUrl }.getOrNull()
            ?: DavyFlixServer.url.takeIf { DavyFlixServer.isFixed }
            ?: return null
        val response = try {
            koin.get<HttpClient>().get(serverUrl.trimEnd('/') + PATH)
        } catch (e: ResponseException) {
            e.response
        }
        // A server without holiday themes answers 404: no holiday.
        if (response.status.value == 404) return DavyFlixHoliday.MODE_OFF
        if (!response.status.isSuccess()) return null
        return DavyFlixHoliday.parseMode(JSONObject(response.bodyAsText()).optString("mode"))
    }

    private fun reapply() {
        val holiday = DavyFlixHoliday.resolveToday(mode)
        if (DavyFlixThemeState.holiday != holiday) DavyFlixThemeState.holiday = holiday
    }

    private fun prefs() = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
