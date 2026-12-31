package eu.dragowing.davyflix.updater

import android.app.Application
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Looper
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** An install that breaks must recover or show why; a forced update that hangs locks the viewer out. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DavyFlixUpdaterRecoveryTest {
    private val app = RuntimeEnvironment.getApplication()
    private val apk = ByteArray(200_000) { it.toByte() }
    private val downloads = AtomicInteger()
    private lateinit var server: HttpServer

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                downloads.incrementAndGet()
                exchange.sendResponseHeaders(200, apk.size.toLong())
                exchange.responseBody.use { it.write(apk) }
            }
            start()
        }
        shadowOf(app.packageManager).setCanRequestPackageInstalls(true)
        DavyFlixUpdater.dismiss()
    }

    @After
    fun tearDown() {
        server.stop(0)
        DavyFlixUpdater.dismiss()
    }

    @Test
    fun aBrokenInstallDownloadsAgainOnceAndThenShowsTheReason() {
        start(sha256(apk))
        val first = awaitSession(after = -1)
        assertEquals(1, downloads.get())

        sendResult(first, PackageInstaller.STATUS_FAILURE_INVALID, "reden 1")
        val second = awaitSession(after = first)
        assertEquals(2, downloads.get())

        // The replaced session reports back late: the running attempt must not notice.
        sendResult(first, PackageInstaller.STATUS_FAILURE_ABORTED, "oud")
        assertTrue(DavyFlixUpdater.state is DavyFlixUpdater.UpdateState.Installing)

        while (shadowOf(app).nextStartedActivity != null) Unit
        sendResult(second, PackageInstaller.STATUS_FAILURE_INVALID, "reden 2")
        assertEquals(2, downloads.get())
        val installer = shadowOf(app).nextStartedActivity
        assertNotNull(installer)
        assertEquals("content", installer.data?.scheme)

        DavyFlixUpdater.onUpdateScreenResumed(Robolectric.buildActivity(DavyFlixUpdateActivity::class.java).get())
        val failed = DavyFlixUpdater.state as DavyFlixUpdater.UpdateState.Failed
        assertTrue(failed.message, "reden 2" in failed.message)
        assertTrue(failed.canRetryInstall)
    }

    @Test
    fun aDamagedDownloadIsNeverInstalled() {
        start(sha256(ByteArray(1)))
        await { DavyFlixUpdater.state is DavyFlixUpdater.UpdateState.Failed }
        assertNull(app.packageManager.packageInstaller.mySessions.firstOrNull())
    }

    private fun start(sha256: String) {
        val release = DavyFlixUpdater.Release(
            version = "v9.9.9",
            versionCode = 99_999,
            notes = "",
            apkName = "DavyFlix-tv-9.9.9.apk",
            apkUrl = "http://127.0.0.1:${server.address.port}/app.apk",
            sha256 = sha256,
        )
        DavyFlixUpdater.startUpdate(Robolectric.buildActivity(DavyFlixUpdateActivity::class.java).get(), release)
    }

    private fun awaitSession(after: Int): Int {
        await { DavyFlixUpdater.currentSession() > after && DavyFlixUpdater.state is DavyFlixUpdater.UpdateState.Installing }
        return DavyFlixUpdater.currentSession()
    }

    private fun DavyFlixUpdater.currentSession(): Int = (0..10_000).lastOrNull { isCurrentSession(it) } ?: -1

    private fun sendResult(session: Int, status: Int, message: String) {
        DavyFlixInstallStatusReceiver().onReceive(
            app,
            Intent(DavyFlixInstallStatusReceiver.ACTION)
                .putExtra(PackageInstaller.EXTRA_SESSION_ID, session)
                .putExtra(PackageInstaller.EXTRA_STATUS, status)
                .putExtra(PackageInstaller.EXTRA_STATUS_MESSAGE, message),
        )
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!condition()) {
            assertTrue("timed out in ${DavyFlixUpdater.state}", System.nanoTime() < deadline)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    private fun sha256(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
