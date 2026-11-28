package eu.dragowing.davyflix.updater

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.FileProvider
import eu.dragowing.davyflix.DavyFlixDefaults
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Checks GitHub for a newer DavyFlix release once per app start and offers to
 * download and install it.
 *
 * - Source: `GET /repos/DragoWing/DavyFlix-Android/releases/latest`, which only
 *   returns published, non-prerelease releases. The rolling `nightly`
 *   prerelease from build-davyflix-apk.yml is therefore never offered.
 * - Comparison: the release tag (`v1.2.3`) against the installed versionName,
 *   as semantic versions. A version with a suffix (`1.2.4-dev.57`) sorts below
 *   the same version without one, so a nightly build is offered the next real
 *   release but not the release it was built after.
 * - Asset: `DavyFlix-phone-<version>.apk` or `DavyFlix-tv-<version>.apk`,
 *   matching [Flavor].
 * - Install: the APK is saved in cacheDir/davyflix-updates and handed to the
 *   system installer through [DavyFlixUpdateFileProvider]. Android installs it
 *   over the current app only when both are signed with the same key.
 *
 * Debuggable builds never check, so local debug installs are left alone.
 */
object DavyFlixUpdater {
    enum class Flavor(val assetPrefix: String) {
        PHONE("DavyFlix-phone-"),
        TV("DavyFlix-tv-"),
    }

    private const val TAG = "DavyFlixUpdater"
    private const val APK_MIME = "application/vnd.android.package-archive"
    private const val UPDATE_DIR = "davyflix-updates"
    private const val UPDATE_FILE = "DavyFlix-update.apk"

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var checkedThisProcess = false

    internal data class Release(
        val version: String,
        val notes: String,
        val apkName: String,
        val apkUrl: String,
    )

    /** Call from the launcher activity's onCreate. Does nothing after the first call per process. */
    fun checkOnLaunch(activity: Activity, flavor: Flavor) {
        if (checkedThisProcess) return
        checkedThisProcess = true
        if (activity.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) return
        val installed = installedVersion(activity) ?: return
        val appContext = activity.applicationContext
        io.execute {
            val release = try {
                fetchLatest(flavor)
            } catch (e: Exception) {
                Log.i(TAG, "Update check failed: ${e.message}")
                null
            } ?: return@execute
            if (compareVersions(release.version, installed) <= 0) return@execute
            main.post {
                val host = foreground ?: activity
                if (host.isFinishing || host.isDestroyed) return@post
                offer(host, appContext, release, installed)
            }
        }
        trackForeground(activity.application)
    }

    // region GitHub

    private fun fetchLatest(flavor: Flavor): Release? {
        val url = URL("https://api.github.com/repos/${DavyFlixDefaults.GITHUB_REPOSITORY}/releases/latest")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "DavyFlix-Android-Updater")
        }
        try {
            // 404 means there is no published release yet.
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            if (json.optBoolean("draft") || json.optBoolean("prerelease")) return null
            val assets = json.optJSONArray("assets") ?: return null
            for (index in 0 until assets.length()) {
                val asset = assets.getJSONObject(index)
                val name = asset.optString("name")
                if (name.startsWith(flavor.assetPrefix) && name.endsWith(".apk")) {
                    return Release(
                        version = json.optString("tag_name").trim(),
                        notes = json.optString("body").trim(),
                        apkName = name,
                        apkUrl = asset.optString("browser_download_url"),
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

    private fun installedVersion(context: Context): String? = try {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    } catch (_: PackageManager.NameNotFoundException) {
        null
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

    // region UI

    private fun dialogTheme() = android.R.style.Theme_DeviceDefault_Dialog_Alert

    private fun offer(activity: Activity, appContext: Context, release: Release, installed: String) {
        val version = release.version.removePrefix("v")
        val notes = release.notes.take(600).let { if (release.notes.length > 600) "$it…" else it }
        val message = buildString {
            append("Versie $version staat klaar. Je gebruikt nu versie $installed.")
            if (notes.isNotBlank()) append("\n\n").append(notes)
        }
        AlertDialog.Builder(activity, dialogTheme())
            .setTitle("Nieuwe update voor DavyFlix beschikbaar")
            .setMessage(message)
            .setPositiveButton("Downloaden en installeren") { _, _ -> download(activity, appContext, release) }
            .setNegativeButton("Later", null)
            .show()
            .getButton(AlertDialog.BUTTON_POSITIVE)
            ?.requestFocus() // D-pad focus on TV
    }

    private fun download(activity: Activity, appContext: Context, release: Release) {
        val progress = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            max = 100
        }
        val label = TextView(activity).apply { text = "Bezig met downloaden…" }
        val padding = (24 * activity.resources.displayMetrics.density).toInt()
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding / 2, padding, 0)
            addView(label)
            addView(progress)
        }
        val dialog = AlertDialog.Builder(activity, dialogTheme())
            .setTitle("DavyFlix ${release.version.removePrefix("v")}")
            .setView(content)
            .setCancelable(false)
            .show()

        io.execute {
            val result = runCatching {
                downloadApk(appContext, release.apkUrl) { percent ->
                    main.post {
                        progress.isIndeterminate = false
                        progress.progress = percent
                        label.text = "Bezig met downloaden… $percent%"
                    }
                }
            }
            main.post {
                runCatching { dialog.dismiss() }
                val host = foreground ?: activity
                result.fold(
                    onSuccess = { apk -> install(host, apk) },
                    onFailure = { error ->
                        Log.w(TAG, "Update download failed", error)
                        if (!host.isFinishing && !host.isDestroyed) {
                            AlertDialog.Builder(host, dialogTheme())
                                .setTitle("Update mislukt")
                                .setMessage("De update kon niet worden gedownload. Probeer het later opnieuw.")
                                .setPositiveButton(android.R.string.ok, null)
                                .show()
                        }
                    },
                )
            }
        }
    }

    private fun downloadApk(context: Context, url: String, onProgress: (Int) -> Unit): File {
        val dir = File(context.cacheDir, UPDATE_DIR).apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val target = File(dir, UPDATE_FILE)
        val partial = File(dir, "$UPDATE_FILE.part")
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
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
        if (!partial.renameTo(target)) throw IOException("Could not save the update")
        return target
    }

    private fun install(activity: Activity, apk: File) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !activity.packageManager.canRequestPackageInstalls()
        ) {
            AlertDialog.Builder(activity, dialogTheme())
                .setTitle("Toestemming nodig")
                .setMessage(
                    "Sta DavyFlix toe om apps te installeren. Zet de schakelaar aan en ga terug; " +
                        "de installatie start dan vanzelf.",
                )
                .setPositiveButton("Instellingen openen") { _, _ ->
                    pendingInstall = apk
                    try {
                        activity.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:${activity.packageName}"),
                            ),
                        )
                    } catch (_: ActivityNotFoundException) {
                        // Some TV builds lack the per-app screen; fall back to the installer,
                        // which asks for the permission itself.
                        pendingInstall = null
                        launchInstaller(activity, apk)
                    }
                }
                .setNegativeButton("Later", null)
                .show()
            return
        }
        launchInstaller(activity, apk)
    }

    private fun launchInstaller(activity: Activity, apk: File) {
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.davyflix.updates", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, APK_MIME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            activity.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "No package installer", e)
        }
    }

    // endregion

    // region Foreground tracking (resume an install after the permission screen)

    @Volatile
    private var foreground: Activity? = null

    @Volatile
    private var pendingInstall: File? = null

    private var tracking = false

    private fun trackForeground(application: Application) {
        if (tracking) return
        tracking = true
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                foreground = activity
                val apk = pendingInstall ?: return
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                    activity.packageManager.canRequestPackageInstalls()
                ) {
                    pendingInstall = null
                    if (apk.isFile) launchInstaller(activity, apk)
                }
            }

            override fun onActivityPaused(activity: Activity) {
                if (foreground === activity) foreground = null
            }

            override fun onActivityDestroyed(activity: Activity) {
                if (foreground === activity) foreground = null
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        })
    }

    // endregion
}
