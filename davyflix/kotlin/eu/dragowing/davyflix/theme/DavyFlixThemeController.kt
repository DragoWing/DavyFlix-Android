package eu.dragowing.davyflix.theme

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.koin.core.context.GlobalContext
import org.siloserver.silo.network.ApiResult
import org.siloserver.silo.network.TokenManager
import org.siloserver.silo.repository.ProfileRepository
import org.siloserver.silo.repository.SettingsRepository

/**
 * DavyFlix fork: loads and saves the profile's colour theme (see CLAUDE.md,
 * "Thema's"). The choice is the server setting `ui.davyflix_theme` at profile
 * scope, so it is the same on the website, the phone and the TV.
 *
 * [install] (from `SiloApplication` / `SiloTvApplication`) paints the last
 * theme of this device at once, then asks the server whenever the app comes
 * to the foreground (at most once a minute) and right after a profile switch.
 * Each server + profile pair keeps its own cached value, so a switch paints
 * the new profile's theme before the server answers.
 */
object DavyFlixThemeController {
    const val SETTING_KEY = "ui.davyflix_theme"

    private const val PREFS = "davyflix_theme"
    private const val LAST = "last"
    private const val REFRESH_INTERVAL_MS = 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var appContext: Context

    @Volatile
    private var lastRefreshAt = 0L

    fun install(app: Application) {
        appContext = app.applicationContext
        DavyFlixThemeState.current = DavyFlixThemeId.fromId(prefs().getString(LAST, null))
        DavyFlixHolidayController.install(app)
        DavyFlixHolidayMotionSettings.install(app)
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                if (SystemClock.elapsedRealtime() - lastRefreshAt > REFRESH_INTERVAL_MS) refresh()
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        scope.launch {
            try {
                GlobalContext.get().get<ProfileRepository>().profileSwitches.collect { refresh(force = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // No Koin or no profiles: the cached theme stays.
            }
        }
    }

    /** Asks the server for the active profile's theme and paints it. */
    fun refresh(force: Boolean = false) {
        if (!force && SystemClock.elapsedRealtime() - lastRefreshAt < 2_000L) return
        lastRefreshAt = SystemClock.elapsedRealtime()
        scope.launch {
            val key = scopeKey() ?: return@launch
            prefs().getString(key, null)?.let { apply(DavyFlixThemeId.fromId(it), key) }
            val result = try {
                withContext(Dispatchers.IO) {
                    GlobalContext.get().get<SettingsRepository>().getEffectiveValues(keys = listOf(SETTING_KEY))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return@launch
            }
            if (result !is ApiResult.Success) return@launch
            // A server without the setting answers without the key: keep what we have.
            val setting = result.data[SETTING_KEY] ?: return@launch
            val id = (setting.value as? JsonPrimitive)?.contentOrNull
            // The profile may have changed while the request ran.
            if (scopeKey() != key) return@launch
            apply(DavyFlixThemeId.fromId(id), key)
        }
    }

    /**
     * Shows [theme] at once and saves it for the active profile. Returns false
     * (and puts the previous theme back) when the server did not accept it.
     */
    suspend fun select(theme: DavyFlixThemeId): Boolean {
        val previous = DavyFlixThemeState.current
        val key = scopeKey()
        apply(theme, key)
        if (key == null) return true
        val saved = try {
            withContext(Dispatchers.IO) {
                GlobalContext.get().get<SettingsRepository>()
                    .setProfileValue(SETTING_KEY, JsonPrimitive(theme.id)) is ApiResult.Success
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        if (!saved) apply(previous, key)
        return saved
    }

    private fun apply(theme: DavyFlixThemeId, key: String?) {
        DavyFlixThemeState.current = theme
        prefs().edit().apply {
            putString(LAST, theme.id)
            if (key != null) putString(key, theme.id)
        }.apply()
    }

    private suspend fun scopeKey(): String? = try {
        val tokens = GlobalContext.get().get<TokenManager>()
        val serverUrl = tokens.snapshotCurrentScope()?.serverUrl
        val profile = tokens.getProfileId()
        if (serverUrl == null || profile.isNullOrBlank()) null else "$serverUrl|$profile"
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun prefs() = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
