package eu.dragowing.davyflix.updater

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import eu.dragowing.davyflix.DavyFlixDefaults
import eu.dragowing.davyflix.beta.DavyFlixBeta
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import org.json.JSONObject
import org.siloserver.silo.common.diagnostics.SiloLog
import org.siloserver.silo.model.diagnostics.DiagnosticsLogCategory

/**
 * Checks GitHub for a newer DavyFlix release once per app start and installs it
 * without asking: there is no "Later". A newer release opens the full-screen,
 * non-dismissable [DavyFlixUpdateActivity] ("DavyFlix wordt bijgewerkt… 0–100%").
 *
 * - Source: `GET /repos/DragoWing/DavyFlix-Android/releases/latest`, which only
 *   returns published, non-prerelease releases. A beta tester's
 *   app ([DavyFlixBeta.isTester]) reads `releases/tags/beta` instead: the
 *   rolling prerelease that every push to `dev` replaces. Nobody else is
 *   offered a test build.
 * - Comparison: build-davyflix-apk.yml writes the build's base versionCode
 *   into the release notes (`<!-- davyflix-version-code: 10042 -->`). The
 *   installed app's base is its versionCode / 2 (phone base*2, TV base*2+1),
 *   so a release is newer exactly when its base is higher. Releases without
 *   that line fall back to comparing the tag (`v1.2.3`) with versionName as
 *   semantic versions, where `1.2.4-dev` sorts below `1.2.4`.
 * - Asset: `DavyFlix-phone-<version>.apk` or `DavyFlix-tv-<version>.apk`,
 *   matching [Flavor]. Each app passes its own flavor, so the phone app always
 *   fetches the phone APK and the TV app the TV APK (they have different
 *   applicationIds and could not install over each other anyway).
 * - Permission: before installing, "Onbekende apps installeren"
 *   (canRequestPackageInstalls) must be on. If not, the update screen explains
 *   it and opens ACTION_MANAGE_UNKNOWN_APP_SOURCES; the install resumes as soon
 *   as the user comes back.
 * - Install: the APK is saved in filesDir/davyflix-updates (not cacheDir, which
 *   Android may empty at any moment) and checked against GitHub's SHA-256.
 *   Android 12+ uses a
 *   PackageInstaller session with USER_ACTION_NOT_REQUIRED (silent once
 *   DavyFlix is its own installer of record), older Android the system
 *   installer screen (ACTION_INSTALL_PACKAGE). Android installs it over the
 *   current app only when both are signed with the same key. A sideloaded app
 *   cannot skip Android's own confirmation when Android asks for one.
 * - Recovery: an install that breaks (not one the user cancelled) is retried once
 *   by itself, with the old install sessions removed and a fresh download. Only
 *   when that breaks too does the system installer screen open, and the update
 *   screen then shows Android's reason; see [onInstallBroken].
 * - Restart: [DavyFlixPackageReplacedReceiver] (MY_PACKAGE_REPLACED) and
 *   [DavyFlixInstallStatusReceiver] reopen the app after an update the updater
 *   started; see [relaunchAfterUpdate].
 *
 * Debuggable builds never check on launch, so local debug installs are left
 * alone; [checkNow] (Settings → Controleer op updates) works in every build.
 */
object DavyFlixUpdater {
    enum class Flavor(val assetPrefix: String, internal val label: String) {
        PHONE("DavyFlix-phone-", "telefoon"),
        TV("DavyFlix-tv-", "TV"),
    }

    private const val TAG = "DavyFlixUpdater"
    private const val APK_MIME = "application/vnd.android.package-archive"
    private const val UPDATE_DIR = "davyflix-updates"

    /** Label of the settings row that calls [checkNow] (phone and TV). */
    const val CHECK_LABEL = "Controleer op updates"

    private val VERSION_CODE_MARKER = Regex("""<!--\s*davyflix-version-code:\s*(\d+)\s*-->""")

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var checkedThisProcess = false

    internal data class Release(
        val version: String,
        /** Base versionCode of the build (before the phone/TV ×2), when the notes carry it. */
        val versionCode: Long?,
        val notes: String,
        val apkName: String,
        val apkUrl: String,
        /** Lowercase hex, when GitHub gives one. */
        val sha256: String?,
    )

    private data class Installed(val versionName: String, val versionCode: Long)

    private sealed interface CheckResult {
        data class Available(val release: Release) : CheckResult
        data class UpToDate(val release: Release) : CheckResult
        data object NoRelease : CheckResult
        data class Failed(val reason: String) : CheckResult
    }

    /**
     * Call from the launcher activity's onCreate. Checks right away on the
     * first call per process, and from then on keeps checking while the app
     * stays open (Android TV keeps apps alive for days): on every return to a
     * DavyFlix screen and every [PERIODIC_CHECK_MS] while a screen is visible.
     * A newer release never interrupts playback; see [isWatching].
     */
    fun checkOnLaunch(activity: Activity, flavor: Flavor) {
        if (checkedThisProcess) return
        checkedThisProcess = true
        autoFlavor = flavor
        trackForeground(activity.application)
        cancelUpdatedNotification(activity)
        if (activity.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) return
        autoChecks = true
        lastAutoCheckAt = SystemClock.elapsedRealtime()
        check(activity, flavor, manual = false)
    }

    // region Checks while the app stays open

    /** Periodic check while a DavyFlix screen is visible. */
    private const val PERIODIC_CHECK_MS = 15 * 60 * 1000L

    /** A return to the app checks GitHub again only when the last check is at least this old. */
    private const val RESUME_CHECK_MIN_MS = 2 * 60 * 1000L

    /** How often a found update looks whether playback has ended. */
    private const val PENDING_RETRY_MS = 15 * 1000L

    @Volatile
    private var autoFlavor: Flavor? = null

    /** False in debug builds: they never update on their own. */
    @Volatile
    private var autoChecks = false

    private var lastAutoCheckAt = 0L
    private var startedActivities = 0

    /** Player screens (film, episode, Live TV) that are open, also paused or in picture in picture. */
    private var playersOpen = 0

    /** A newer release found while something was playing; installed once playback ends. */
    @Volatile
    private var pendingRelease: Release? = null

    private val periodicCheck = object : Runnable {
        override fun run() {
            autoCheck(force = true)
            main.postDelayed(this, PERIODIC_CHECK_MS)
        }
    }

    private val pendingRetry = object : Runnable {
        override fun run() {
            if (pendingRelease == null) return
            if (!tryStartPending()) main.postDelayed(this, PENDING_RETRY_MS)
        }
    }

    /** A film, episode or Live TV player is open (also paused), or the Live TV guide preview plays. */
    private fun isWatching(): Boolean =
        playersOpen > 0 || eu.dragowing.davyflix.livetv.LiveTvPreview.channel != null

    /** From [DavyFlixBeta]: the active profile is a beta tester, so look for the beta build now. Main thread. */
    internal fun testerChanged() = autoCheck(force = true)

    /** Something plays or an update runs: not the moment to restart the app. Main thread. */
    internal fun isBusy(): Boolean = state != null || isWatching()

    /** From [UpdateWaitsForPlayback] and the Live TV player activities. Main thread. */
    internal fun playerOpened() {
        playersOpen += 1
    }

    /** Main thread. After the last player closes, a waiting update starts on the detail or home screen. */
    internal fun playerClosed() {
        playersOpen = (playersOpen - 1).coerceAtLeast(0)
        if (playersOpen == 0) {
            // Let the detail or home screen resume first; a rotation that recreates
            // the player opens it again before this runs.
            main.postDelayed({ if (pendingRelease != null) tryStartPending() else autoCheck(force = false) }, 1_500)
        }
    }

    private fun isPlayerActivity(activity: Activity): Boolean =
        activity is eu.dragowing.davyflix.livetv.LiveTvPlayerActivity ||
            activity is eu.dragowing.davyflix.livetv.LiveTvTvPlayerActivity

    /** Main thread. Checks GitHub unless a check ran less than [RESUME_CHECK_MIN_MS] ago (or [force]). */
    private fun autoCheck(force: Boolean) {
        if (!autoChecks || state != null) return
        if (pendingRelease != null) {
            tryStartPending()
            return
        }
        val flavor = autoFlavor ?: return
        val host = foreground ?: return
        if (host is DavyFlixUpdateActivity || isPlayerActivity(host)) return
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastAutoCheckAt < RESUME_CHECK_MIN_MS) return
        lastAutoCheckAt = now
        check(host, flavor, manual = false)
    }

    /** Starts a found update now, or keeps it waiting while something plays or the app is in the background. */
    private fun deliverAutomatic(release: Release) {
        val host = foreground
        if (state != null) return
        if (isWatching() || host == null || host.isFinishing || host.isDestroyed || isPlayerActivity(host)) {
            pendingRelease = release
            main.removeCallbacks(pendingRetry)
            main.postDelayed(pendingRetry, PENDING_RETRY_MS)
            return
        }
        pendingRelease = null
        startUpdate(host, release)
    }

    /** True when the waiting update started (or nothing waits any more). Main thread. */
    private fun tryStartPending(): Boolean {
        val release = pendingRelease ?: return true
        if (state != null) {
            pendingRelease = null
            return true
        }
        val host = foreground ?: return false
        if (isWatching() || isPlayerActivity(host) || host.isFinishing || host.isDestroyed) return false
        pendingRelease = null
        startUpdate(host, release)
        return true
    }

    // endregion

    /**
     * Settings → "Controleer op updates": checks right away and always reports
     * the outcome, also when there is nothing new. A newer release starts the
     * same forced update as on launch.
     */
    fun checkNow(context: Context, flavor: Flavor) {
        val activity = context.findActivity() ?: return
        trackForeground(activity.application)
        Toast.makeText(activity, "Zoeken naar updates…", Toast.LENGTH_SHORT).show()
        check(activity, flavor, manual = true)
    }

    private fun check(activity: Activity, flavor: Flavor, manual: Boolean) {
        val installed = installedVersion(activity) ?: return
        val beta = DavyFlixBeta.isTester
        io.execute {
            val result = try {
                val release = fetchLatest(flavor, beta)
                when {
                    release == null -> CheckResult.NoRelease
                    isNewer(release, installed) -> CheckResult.Available(release)
                    else -> {
                        if (state == null) clearDownloads(activity.applicationContext)
                        CheckResult.UpToDate(release)
                    }
                }
            } catch (e: Exception) {
                Log.i(TAG, "Update check failed: ${e.message}")
                CheckResult.Failed(e.message ?: e.javaClass.simpleName)
            }
            if (!manual && result !is CheckResult.Available) return@execute
            main.post {
                if (!manual && result is CheckResult.Available) {
                    deliverAutomatic(result.release)
                    return@post
                }
                val host = foreground ?: activity
                if (host.isFinishing || host.isDestroyed) return@post
                when (result) {
                    is CheckResult.Available -> startUpdate(host, result.release)
                    is CheckResult.UpToDate -> info(
                        host,
                        "Je hebt de nieuwste versie",
                        "DavyFlix ${installed.versionName} is up-to-date. " +
                            "Nieuwste release op GitHub: ${result.release.version.removePrefix("v")}.",
                    )
                    CheckResult.NoRelease -> info(
                        host,
                        "Geen update gevonden",
                        "Er staat nog geen DavyFlix-release met een ${flavor.label}-APK op GitHub " +
                            "(${DavyFlixDefaults.GITHUB_REPOSITORY}).",
                    )
                    is CheckResult.Failed -> info(
                        host,
                        "Controleren mislukt",
                        "Kon GitHub niet bereiken (${result.reason}). Controleer de internetverbinding " +
                            "en probeer het opnieuw.",
                    )
                }
            }
        }
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    // region GitHub

    private fun fetchLatest(flavor: Flavor, beta: Boolean): Release? {
        val channel = if (beta) "tags/beta" else "latest"
        val url = URL("https://api.github.com/repos/${DavyFlixDefaults.GITHUB_REPOSITORY}/releases/$channel")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "DavyFlix-Android-Updater")
        }
        try {
            // 404 means there is no published release yet.
            val status = connection.responseCode
            if (status == HttpURLConnection.HTTP_NOT_FOUND) return null
            if (status != HttpURLConnection.HTTP_OK) throw IOException("GitHub antwoordde met HTTP $status")
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            if (json.optBoolean("draft") || json.optBoolean("prerelease") != beta) return null
            val assets = json.optJSONArray("assets") ?: return null
            for (index in 0 until assets.length()) {
                val asset = assets.getJSONObject(index)
                val name = asset.optString("name")
                if (name.startsWith(flavor.assetPrefix) && name.endsWith(".apk")) {
                    val body = json.optString("body")
                    return Release(
                        // The beta tag never changes, so the file name says which build it is.
                        version = if (beta) {
                            name.removePrefix(flavor.assetPrefix).removeSuffix(".apk")
                        } else {
                            json.optString("tag_name").trim()
                        },
                        versionCode = VERSION_CODE_MARKER.find(body)?.groupValues?.get(1)?.toLongOrNull(),
                        notes = body.replace(VERSION_CODE_MARKER, "").trim(),
                        apkName = name,
                        apkUrl = asset.optString("browser_download_url"),
                        sha256 = asset.optString("digest").takeIf { it.startsWith("sha256:") }
                            ?.removePrefix("sha256:")?.lowercase(),
                    )
                }
            }
            return null
        } finally {
            connection.disconnect()
        }
    }

    // endregion

    // region Versions

    private fun installedVersion(context: Context): Installed? = try {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        Installed(info.versionName.orEmpty(), PackageInfoCompat.getLongVersionCode(info))
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    private fun isNewer(release: Release, installed: Installed): Boolean =
        isNewer(release.versionCode, release.version, installed.versionCode, installed.versionName)

    /**
     * True when the release is a later build than the installed app: by base
     * versionCode when the release carries one (the installed base is
     * versionCode / 2 for both flavors), otherwise by semantic version.
     */
    internal fun isNewer(
        releaseVersionCode: Long?,
        releaseVersion: String,
        installedVersionCode: Long,
        installedVersionName: String,
    ): Boolean = if (releaseVersionCode != null && installedVersionCode > 0) {
        releaseVersionCode > installedVersionCode / 2
    } else {
        compareVersions(releaseVersion, installedVersionName) > 0
    }

    /** Compares `v1.2.3`, `1.2.3` and `1.2.3-dev.4` style versions. */
    internal fun compareVersions(a: String, b: String): Int {
        val (coreA, preA) = splitVersion(a)
        val (coreB, preB) = splitVersion(b)
        for (i in 0 until maxOf(coreA.size, coreB.size)) {
            val diff = coreA.getOrElse(i) { 0 }.compareTo(coreB.getOrElse(i) { 0 })
            if (diff != 0) return diff
        }
        return when {
            preA == null && preB == null -> 0
            preA == null -> 1
            preB == null -> -1
            else -> comparePreRelease(preA, preB)
        }
    }

    private fun splitVersion(version: String): Pair<List<Int>, String?> {
        val clean = version.trim().removePrefix("v").removePrefix("V").substringBefore('+')
        val core = clean.substringBefore('-')
        val pre = clean.substringAfter('-', missingDelimiterValue = "").ifEmpty { null }
        return core.split('.').map { part -> part.takeWhile(Char::isDigit).toIntOrNull() ?: 0 } to pre
    }

    private fun comparePreRelease(a: String, b: String): Int {
        val partsA = a.split('.')
        val partsB = b.split('.')
        for (i in 0 until maxOf(partsA.size, partsB.size)) {
            val x = partsA.getOrNull(i) ?: return -1
            val y = partsB.getOrNull(i) ?: return 1
            val nx = x.toIntOrNull()
            val ny = y.toIntOrNull()
            val diff = if (nx != null && ny != null) nx.compareTo(ny) else x.compareTo(y)
            if (diff != 0) return diff
        }
        return 0
    }

    // endregion

    // region Forced update flow

    /** What the update screen ([DavyFlixUpdateActivity]) shows. */
    internal sealed interface UpdateState {
        val version: String

        /** [percent] is null while the size is unknown. */
        data class Downloading(override val version: String, val percent: Int?) : UpdateState
        data class NeedsPermission(override val version: String) : UpdateState
        data class Installing(override val version: String) : UpdateState
        data class Failed(
            override val version: String,
            val message: String,
            /** True when the APK is on disk and only the install has to be retried. */
            val canRetryInstall: Boolean,
        ) : UpdateState
    }

    @Volatile
    internal var state: UpdateState? = null
        private set

    private var listener: ((UpdateState?) -> Unit)? = null

    @Volatile
    private var currentRelease: Release? = null

    @Volatile
    private var downloadedApk: File? = null

    /** The running install already got its automatic second try. */
    private var recovered = false

    /** Why the last install broke, for the update screen. */
    private var lastInstallError: String? = null

    /** The system installer screen is open; it reports nothing back. */
    private var installerScreenOpened = false

    /** The session whose result counts; results of removed older sessions are ignored. */
    @Volatile
    private var installSessionId = -1

    internal fun observe(listener: ((UpdateState?) -> Unit)?) {
        this.listener = listener
        listener?.invoke(state)
    }

    private fun setState(next: UpdateState?) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { setState(next) }
            return
        }
        state = next
        listener?.invoke(next)
    }

    private fun dialogTheme() = android.R.style.Theme_DeviceDefault_Dialog_Alert

    private fun info(activity: Activity, title: String, message: String) {
        AlertDialog.Builder(activity, dialogTheme())
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok, null)
            .show()
            .getButton(AlertDialog.BUTTON_POSITIVE)
            ?.requestFocus() // D-pad focus on TV
    }

    /**
     * Starts the forced update: no choice dialog, straight to the full-screen,
     * non-dismissable [DavyFlixUpdateActivity] while the APK downloads.
     */
    internal fun startUpdate(activity: Activity, release: Release) {
        val running = state
        if (running != null && running !is UpdateState.Failed && currentRelease?.version == release.version) {
            openUpdateScreen(activity)
            return
        }
        recovered = false
        lastInstallError = null
        startDownload(activity.applicationContext, release)
        openUpdateScreen(activity)
    }

    private fun startDownload(appContext: Context, release: Release) {
        val version = release.version.removePrefix("v")
        currentRelease = release
        downloadedApk = null
        installerScreenOpened = false
        setState(UpdateState.Downloading(version, null))
        io.execute {
            val result = runCatching {
                downloadApk(appContext, release) { percent -> setState(UpdateState.Downloading(version, percent)) }
            }
            main.post {
                result.fold(
                    onSuccess = { apk ->
                        downloadedApk = apk
                        proceedToInstall(foreground ?: appContext)
                    },
                    onFailure = { error ->
                        report("download of $version failed", error)
                        setState(
                            UpdateState.Failed(
                                version,
                                "De update kon niet worden gedownload (${error.message ?: error.javaClass.simpleName}). " +
                                    "Controleer de internetverbinding en probeer het opnieuw.",
                                canRetryInstall = false,
                            ),
                        )
                    },
                )
            }
        }
    }

    private fun openUpdateScreen(activity: Activity) {
        if (activity is DavyFlixUpdateActivity) return
        activity.startActivity(
            Intent(activity, DavyFlixUpdateActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
        )
    }

    /** "Opnieuw proberen" / "Installatie opnieuw starten" on the update screen. */
    internal fun retry(activity: Activity) {
        val current = state
        val apk = downloadedApk
        val installAgain = when (current) {
            is UpdateState.Installing, is UpdateState.NeedsPermission -> true
            is UpdateState.Failed -> current.canRetryInstall
            else -> false
        }
        if (installAgain && apk != null && apk.isFile) {
            recovered = false
            lastInstallError = null
            proceedToInstall(activity)
            return
        }
        val release = currentRelease ?: run { setState(null); return }
        // startUpdate restarts the download because the state is not a running one.
        if (current !is UpdateState.Failed) setState(UpdateState.Failed(release.version.removePrefix("v"), "", false))
        startUpdate(activity, release)
    }

    /** "Sluiten" on the update screen, only offered when the update cannot go on. */
    internal fun dismiss() = setState(null)

    /** Called by [DavyFlixUpdateActivity.onResume]: resumes right after the permission or installer screen. */
    internal fun onUpdateScreenResumed(activity: Activity) {
        if (installerScreenOpened && state is UpdateState.Installing) {
            // A finished install replaces this process, so coming back here means it did not finish.
            installerScreenOpened = false
            val reason = lastInstallError
            if (reason == null) {
                onInstallFailed(
                    "De installatie is niet afgemaakt. DavyFlix moet bijgewerkt worden om verder te gaan.",
                    canRetry = true,
                )
            } else {
                failBrokenInstall(reason)
            }
            return
        }
        if (state is UpdateState.NeedsPermission && canInstall(activity)) proceedToInstall(activity)
    }

    private fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    /** Checks "Onbekende apps installeren" and starts the installer when it is on. */
    private fun proceedToInstall(context: Context) {
        val version = state?.version ?: currentRelease?.version?.removePrefix("v") ?: return
        val apk = downloadedApk
        if (apk == null || !apk.isFile) {
            setState(UpdateState.Failed(version, "Het updatebestand ontbreekt. Download het opnieuw.", canRetryInstall = false))
            return
        }
        if (!canInstall(context)) {
            setState(UpdateState.NeedsPermission(version))
            return
        }
        installerScreenOpened = false
        setState(UpdateState.Installing(version))
        markRestartAfterUpdate(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            installWithSession(context.applicationContext, apk, version)
        } else {
            launchInstallerIntent(context, apk)
        }
    }

    /** "Instellingen openen": the per-app "Onbekende apps installeren" switch. */
    internal fun openUnknownSourcesSettings(activity: Activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val perApp = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}"))
        val general = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
        for (intent in listOf(perApp, general)) {
            try {
                activity.startActivity(intent)
                return
            } catch (_: ActivityNotFoundException) {
                // Some Android TV builds lack the per-app screen; try the next one.
            }
        }
        // No settings screen at all: the system installer asks for the permission itself.
        val apk = downloadedApk ?: return
        setState(UpdateState.Installing(state?.version ?: ""))
        markRestartAfterUpdate(activity)
        launchInstallerIntent(activity, apk)
    }

    /**
     * Android 12+: installs through a [PackageInstaller] session that asks for
     * no user action. Android skips the confirmation when DavyFlix updates
     * itself and is its own installer of record (true after the first update
     * through this session); otherwise [DavyFlixInstallStatusReceiver] gets
     * STATUS_PENDING_USER_ACTION and shows the system confirmation. Sessions
     * left by earlier attempts are removed first: each holds a full copy of an APK.
     */
    private fun installWithSession(context: Context, apk: File, version: String) {
        io.execute {
            val installer = context.packageManager.packageInstaller
            installSessionId = -1
            runCatching { installer.mySessions }.getOrNull()?.forEach { old ->
                runCatching { installer.abandonSession(old.sessionId) }
            }
            var sessionId = -1
            try {
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(context.packageName)
                    setSize(apk.length())
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                    }
                }
                sessionId = installer.createSession(params)
                installSessionId = sessionId
                installer.openSession(sessionId).use { session ->
                    apk.inputStream().use { input ->
                        session.openWrite("base.apk", 0, apk.length()).use { output ->
                            input.copyTo(output, 64 * 1024)
                            session.fsync(output)
                        }
                    }
                    val status = Intent(context, DavyFlixInstallStatusReceiver::class.java)
                        .setAction(DavyFlixInstallStatusReceiver.ACTION)
                        .setPackage(context.packageName)
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                    val pending = PendingIntent.getBroadcast(context, sessionId, status, flags)
                    session.commit(pending.intentSender)
                }
            } catch (e: Exception) {
                installSessionId = -1
                if (sessionId >= 0) runCatching { installer.abandonSession(sessionId) }
                val freeMb = apk.parentFile?.usableSpace?.div(1024 * 1024)
                report("install session for $version failed, $freeMb MB free, apk present: ${apk.isFile}", e)
                main.post { onInstallBroken(context, e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    /**
     * The install broke on its own, so the user can do nothing about it. First
     * time: start over with a fresh download. Second time: open the system
     * installer screen, whose own error text says little, and show [reason] as
     * soon as the user comes back from it. Main thread.
     */
    private fun onInstallBroken(context: Context, reason: String) {
        if (state !is UpdateState.Installing) return
        lastInstallError = reason
        val release = currentRelease
        if (!recovered && release != null) {
            recovered = true
            val appContext = context.applicationContext
            io.execute { clearDownloads(appContext) }
            startDownload(appContext, release)
            return
        }
        val apk = downloadedApk
        if (apk != null && apk.isFile) launchInstallerIntent(foreground ?: context, apk) else failBrokenInstall(reason)
    }

    /** Main thread. "Opnieuw proberen" downloads the update again. */
    private fun failBrokenInstall(reason: String) {
        onInstallFailed(
            "Android kon de update niet installeren ($reason).\n\nLukt opnieuw proberen niet? Start het apparaat opnieuw op, " +
                "wacht een paar minuten en open DavyFlix weer.",
            canRetry = true,
        )
        val apk = downloadedApk ?: return
        downloadedApk = null
        io.execute { apk.delete() }
    }

    /** Logcat, and the breadcrumbs that go along with a diagnostics report. */
    private fun report(message: String, error: Throwable? = null) {
        Log.w(TAG, message, error)
        SiloLog.breadcrumb(DiagnosticsLogCategory.LIFECYCLE, "AppUpdate", if (error == null) message else "$message: $error")
    }

    /** Android 11 and older (or when the session fails): the system installer screen. */
    private fun launchInstallerIntent(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.davyflix.updates", apk)
        @Suppress("DEPRECATION") // ACTION_INSTALL_PACKAGE still works and ends with an "Openen" button.
        val install = Intent(Intent.ACTION_INSTALL_PACKAGE)
            .setDataAndType(uri, APK_MIME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, APK_MIME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        for (intent in listOf(install, view)) {
            try {
                context.startActivity(intent)
                installerScreenOpened = true
                return
            } catch (_: ActivityNotFoundException) {
                // Try the next action.
            }
        }
        Log.w(TAG, "No package installer")
        setState(
            UpdateState.Failed(
                state?.version ?: "",
                "Dit apparaat heeft geen installatieprogramma voor apps.",
                canRetryInstall = false,
            ),
        )
    }

    /** From [DavyFlixInstallStatusReceiver]: Android wants the user to confirm the install. */
    internal fun onUserActionRequired(context: Context, confirm: Intent?) {
        if (confirm == null) {
            onInstallFailed("Android gaf geen installatiescherm terug.", canRetry = true)
            return
        }
        val host = foreground
        try {
            if (host != null) {
                host.startActivity(confirm)
            } else {
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not show the install confirmation", e)
            onInstallFailed("Het installatiescherm kon niet worden geopend.", canRetry = true)
        }
    }

    /** From [DavyFlixInstallStatusReceiver]: false for the result of a session that a newer attempt replaced. */
    internal fun isCurrentSession(sessionId: Int): Boolean = sessionId == installSessionId

    /** From [DavyFlixInstallStatusReceiver]: Android rejected or could not finish the install. */
    internal fun onSessionBroken(context: Context, reason: String) {
        report("install result: $reason")
        onInstallBroken(context, reason)
    }

    /** The install failed or was cancelled; the user decides when to try again. */
    internal fun onInstallFailed(message: String, canRetry: Boolean) {
        val version = state?.version ?: currentRelease?.version?.removePrefix("v") ?: return
        setState(UpdateState.Failed(version, message, canRetryInstall = canRetry && downloadedApk?.isFile == true))
    }

    // endregion

    // region Download

    /**
     * Downloads the release APK, or reuses it when this version was already
     * downloaded completely (for example before the app was closed on the
     * permission screen). Both are checked against [Release.sha256].
     */
    private fun downloadApk(context: Context, release: Release, onProgress: (Int) -> Unit): File {
        legacyDir(context).deleteRecursively()
        val dir = updateDir(context).apply { mkdirs() }
        val fileName = "DavyFlix-update-${release.version.replace(Regex("[^A-Za-z0-9._-]"), "_")}.apk"
        val target = File(dir, fileName)
        dir.listFiles()?.forEach { if (it.name != fileName) it.delete() }
        if (target.isFile && target.length() > 0) {
            if (release.sha256 == null || sha256(target) == release.sha256) {
                onProgress(100)
                return target
            }
            target.delete()
        }
        val partial = File(dir, "$fileName.part")
        val connection = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "DavyFlix-Android-Updater")
        }
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("HTTP ${connection.responseCode}")
            }
            val total = connection.contentLengthLong
            var read = 0L
            var lastPercent = -1
            connection.inputStream.use { input ->
                partial.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        read += count
                        if (total > 0) {
                            val percent = (read * 100 / total).toInt()
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(percent)
                            }
                        }
                    }
                }
            }
            if (total > 0 && read != total) throw IOException("Incomplete download ($read of $total bytes)")
        } finally {
            connection.disconnect()
        }
        if (release.sha256 != null && sha256(partial) != release.sha256) {
            partial.delete()
            throw IOException("het bestand kwam beschadigd aan")
        }
        if (!partial.renameTo(target)) throw IOException("Could not save the update")
        return target
    }

    private fun updateDir(context: Context) = File(context.filesDir, UPDATE_DIR)

    /** Where older versions of the app kept the download. */
    private fun legacyDir(context: Context) = File(context.cacheDir, UPDATE_DIR)

    private fun clearDownloads(context: Context) {
        updateDir(context).deleteRecursively()
        legacyDir(context).deleteRecursively()
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    // endregion

    // region Restart after the update

    private const val PREFS = "davyflix_updater"
    private const val KEY_RESTART_AT = "restart_after_update_at"
    private const val RESTART_WINDOW_MS = 60 * 60 * 1000L
    private const val CHANNEL_ID = "davyflix_updates"
    private const val NOTIFICATION_ID = 0x0DF1

    /** Remembers that this install came from the updater, so only those updates relaunch the app. */
    private fun markRestartAfterUpdate(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_RESTART_AT, System.currentTimeMillis())
            .commit() // The process is killed during the install; write synchronously.
    }

    /**
     * Called after Android replaced the app (MY_PACKAGE_REPLACED, or a session
     * STATUS_SUCCESS). Opens DavyFlix again when the update came from the updater.
     *
     * Android 10+ blocks activity starts from the background, so the direct
     * start can be dropped silently. A notification "DavyFlix is bijgewerkt"
     * then opens the app with one tap. On Android 9 and older, and on Android
     * 11 and older through the installer's own "Openen" button, the app comes
     * back without that.
     */
    internal fun relaunchAfterUpdate(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val markedAt = prefs.getLong(KEY_RESTART_AT, 0L)
        if (markedAt == 0L) return
        prefs.edit().remove(KEY_RESTART_AT).commit()
        if (System.currentTimeMillis() - markedAt > RESTART_WINDOW_MS) return

        val pm = context.packageManager
        val launch = (pm.getLeanbackLaunchIntentForPackage(context.packageName) ?: pm.getLaunchIntentForPackage(context.packageName))
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            ?: return
        try {
            context.startActivity(launch)
        } catch (e: Exception) {
            Log.i(TAG, "Relaunch after update failed: ${e.message}")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) showUpdatedNotification(context, launch)
    }

    private fun showUpdatedNotification(context: Context, launch: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "DavyFlix-updates", NotificationManager.IMPORTANCE_HIGH),
            )
        }
        val open = PendingIntent.getActivity(
            context,
            0,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("DavyFlix is bijgewerkt")
            .setContentText("Tik om DavyFlix weer te openen.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            Log.i(TAG, "Update notification not allowed: ${e.message}")
        }
    }

    private fun cancelUpdatedNotification(context: Context) {
        runCatching { context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID) }
    }

    // endregion

    // region Foreground tracking

    @Volatile
    private var foreground: Activity? = null

    private var tracking = false

    private fun trackForeground(application: Application) {
        if (tracking) return
        tracking = true
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                foreground = activity
                // Back from the home screen, standby or another app: check again.
                if (activity !is DavyFlixUpdateActivity && !isPlayerActivity(activity)) {
                    main.post { autoCheck(force = false) }
                }
            }

            override fun onActivityPaused(activity: Activity) {
                if (foreground === activity) foreground = null
            }

            override fun onActivityDestroyed(activity: Activity) {
                if (foreground === activity) foreground = null
                if (isPlayerActivity(activity)) playerClosed()
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                if (isPlayerActivity(activity)) playerOpened()
            }

            override fun onActivityStarted(activity: Activity) {
                startedActivities += 1
                if (startedActivities == 1) {
                    main.removeCallbacks(periodicCheck)
                    main.postDelayed(periodicCheck, PERIODIC_CHECK_MS)
                }
            }

            override fun onActivityStopped(activity: Activity) {
                startedActivities = (startedActivities - 1).coerceAtLeast(0)
                if (startedActivities == 0) main.removeCallbacks(periodicCheck)
            }

            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        })
    }

    // endregion
}
