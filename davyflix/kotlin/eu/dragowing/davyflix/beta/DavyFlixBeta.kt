package eu.dragowing.davyflix.beta

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import eu.dragowing.davyflix.DavyFlixServer
import eu.dragowing.davyflix.updater.DavyFlixUpdater
import java.net.HttpURLConnection
import java.net.URL
import kotlin.system.exitProcess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.koin.core.context.GlobalContext
import org.siloserver.silo.network.AndroidServerRegistry
import org.siloserver.silo.network.DeviceMetadataProvider
import org.siloserver.silo.network.TokenManager
import org.siloserver.silo.repository.ProfileRepository

/**
 * DavyFlix fork: beta testers (see CLAUDE.md, "Beta voor testers").
 *
 * An administrator makes a profile a "Beta Tester". While that profile is active, the normal
 * app updates itself to the beta build ([DavyFlixUpdater] reads [isTester]) and
 * connects to the test server, which runs on the same accounts and data. The
 * sign-in, downloads and settings stay, because the server keeps its local id
 * and only its address changes. Turning it off brings the app back.
 *
 * The other profiles of the account stay on the normal server. This device has one app for all its
 * profiles, so the server answers "no" for a device somebody else watched on in the last two weeks.
 *
 * Only a tester whose test server answers uses it: while that server is down,
 * the app works on the normal server.
 */
object DavyFlixBeta {
    private const val TAG = "DavyFlixBeta"
    private const val PREFS = "davyflix_beta"
    private const val KEY_TESTER = "tester"
    private const val KEY_USE_TEST_SERVER = "use_test_server"
    private const val CHECK_INTERVAL_MS = 5 * 60_000L
    private const val TICK_MS = 30_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var appContext: Context
    private var liveUrl = ""
    private var betaUrl = ""
    private var lastCheckAt = 0L
    private var lastProfile: String? = null
    private var checking = false
    private var foreground: Activity? = null

    /** The last answer about the active profile on this device; decides which releases the updater offers. */
    val isTester: Boolean
        get() = ::appContext.isInitialized && prefs().getBoolean(KEY_TESTER, false)

    /** Call first in `Application.onCreate`, before anything reads the server address. */
    fun install(app: Application, defaultServerUrl: String, betaServerUrl: String) {
        appContext = app.applicationContext
        liveUrl = defaultServerUrl.trim().trimEnd('/')
        betaUrl = betaServerUrl.trim().trimEnd('/')
        val available = liveUrl.isNotEmpty() && betaUrl.isNotEmpty() && betaUrl != liveUrl
        val useBeta = available && prefs().getBoolean(KEY_USE_TEST_SERVER, false)
        DavyFlixServer.install(if (useBeta) betaUrl else liveUrl)
        if (!available) return
        val current = AndroidServerRegistry.normalizeUrl(DavyFlixServer.url)
        val other = AndroidServerRegistry.normalizeUrl(if (useBeta) liveUrl else betaUrl)
        AndroidServerRegistry.davyflixCurrentUrl = { url -> if (url == other) current else url }
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                foreground = activity
                check(activity)
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) {
                if (foreground === activity) foreground = null
            }
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        // Android TV keeps one screen open for days, and signing out resumes nothing.
        scope.launch {
            // Another profile, another answer: ask at once.
            try {
                GlobalContext.get().get<ProfileRepository>().profileSwitches.collect { foreground?.let(::check) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.i(TAG, "Profile switches unavailable: ${e.javaClass.simpleName}")
            }
        }
        scope.launch {
            while (true) {
                delay(TICK_MS)
                foreground?.let(::check)
            }
        }
    }

    /**
     * True when [url] and [serverId] name the same DavyFlix server, reached at its normal and its
     * test address. The id of a server is made from the address it was first added with.
     */
    fun isSameServer(url: String, serverId: String): Boolean {
        val addresses = listOf(liveUrl, betaUrl).filter { it.isNotEmpty() }.map(AndroidServerRegistry::normalizeUrl)
        return url in addresses && addresses.any { AndroidServerRegistry.idFor(it) == serverId }
    }

    private fun check(activity: Activity) {
        if (checking) return
        checking = true
        scope.launch {
            try {
                val tokens = GlobalContext.get().get<TokenManager>()
                val token = tokens.getAccessToken()
                if (token.isNullOrBlank()) {
                    // Signed out: anyone may sign in next, so do that on the normal server.
                    lastCheckAt = 0L
                    if (DavyFlixServer.url == betaUrl) {
                        prefs().edit().putBoolean(KEY_USE_TEST_SERVER, false).commit()
                        restartWhenIdle(activity)
                    }
                    return@launch
                }
                // On the profile picker nobody is active yet.
                val profile = tokens.getProfileIdentity()
                val profileId = profile.profileId?.takeIf(String::isNotBlank) ?: return@launch
                val now = SystemClock.elapsedRealtime()
                if (profileId == lastProfile && lastCheckAt != 0L && now - lastCheckAt < CHECK_INTERVAL_MS) return@launch
                lastCheckAt = now
                lastProfile = profileId
                val headers = buildMap {
                    put("Authorization", "Bearer $token")
                    put("X-Profile-Id", profileId)
                    profile.profileToken?.let { put("X-Profile-Token", it) }
                    GlobalContext.get().get<DeviceMetadataProvider>().current()?.let { put("X-Silo-Device-Id", it.id) }
                }
                val (tester, betaUp) = withContext(Dispatchers.IO) { readTester(headers) to isUp(betaUrl) }
                // The profile may have changed while the request ran; the next check asks for that one.
                if (tokens.getProfileId() == profileId) decide(activity, tester, betaUp) else lastCheckAt = 0L
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.i(TAG, "Beta check failed: ${e.javaClass.simpleName}")
            } finally {
                checking = false
            }
        }
    }

    private suspend fun decide(activity: Activity, answer: Boolean?, betaUp: Boolean) {
        val wasTester = isTester
        val tester = answer ?: wasTester
        val useBeta = tester && betaUp
        val usesBeta = DavyFlixServer.url == betaUrl
        // Off the test server only when the normal one works, so a lost connection changes nothing.
        if (usesBeta && !useBeta && answer == null && !withContext(Dispatchers.IO) { isUp(liveUrl) }) return
        prefs().edit().putBoolean(KEY_TESTER, tester).putBoolean(KEY_USE_TEST_SERVER, useBeta).commit()
        if (tester && !wasTester) DavyFlixUpdater.testerChanged()
        if (useBeta != usesBeta) restartWhenIdle(activity)
    }

    /** The new address applies from the next start; restart at once unless something plays or installs. */
    private fun restartWhenIdle(activity: Activity) {
        if (DavyFlixUpdater.isBusy() || activity.isFinishing || activity.isDestroyed) return
        val pm = appContext.packageManager
        val component = (
            pm.getLeanbackLaunchIntentForPackage(appContext.packageName)
                ?: pm.getLaunchIntentForPackage(appContext.packageName)
            )?.component ?: return
        activity.startActivity(Intent.makeRestartActivityTask(component))
        exitProcess(0)
    }

    /**
     * Asks the normal server, which knows it also while the test server is down. A normal server
     * without this endpoint (404) leaves the question to the test server. Null means unknown.
     */
    private fun readTester(headers: Map<String, String>): Boolean? {
        for (base in listOf(liveUrl, betaUrl)) {
            val connection = open("$base/api/v2/davyflix/beta") ?: return null
            try {
                headers.forEach(connection::setRequestProperty)
                when (connection.responseCode) {
                    HttpURLConnection.HTTP_OK -> {
                        val body = connection.inputStream.bufferedReader().use { it.readText() }
                        return JSONObject(body).getBoolean("tester")
                    }
                    HttpURLConnection.HTTP_FORBIDDEN -> return if (base == betaUrl) false else null
                    HttpURLConnection.HTTP_NOT_FOUND -> continue
                    else -> return null
                }
            } catch (_: Exception) {
                return null
            } finally {
                connection.disconnect()
            }
        }
        return null
    }

    private fun isUp(base: String): Boolean {
        val connection = open("$base/api/v1/health") ?: return false
        return try {
            connection.responseCode == HttpURLConnection.HTTP_OK
        } catch (_: Exception) {
            false
        } finally {
            connection.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection? = try {
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json")
        }
    } catch (_: Exception) {
        null
    }

    private fun prefs() = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
