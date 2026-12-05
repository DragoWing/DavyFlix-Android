package eu.dragowing.davyflix

import java.net.URI
import org.siloserver.silo.common.ui.marquee.ServerBranding

/**
 * The one DavyFlix server the apps connect to (see CLAUDE.md, "Vaste server").
 *
 * The address is not in the source: Gradle reads the environment variable
 * `DEFAULT_SERVER_URL` (the GitHub secret of the same name in the release
 * workflow) into `BuildConfig.DEFAULT_SERVER_URL`, and the Application hands it
 * to [install]. With an address, the apps never show a server field or the
 * server's host: server setup connects straight to it and opens sign-in. A
 * build without the variable (a local or pull-request build) is empty and
 * keeps upstream's server setup screen, so development still works.
 */
object DavyFlixServer {
    /** Shown wherever upstream would show the server's host. */
    const val LABEL = "DavyFlix"

    @Volatile
    var url: String = ""
        private set

    /** True when this build is locked to [url]. */
    val isFixed: Boolean get() = url.isNotBlank()

    fun install(buildConfigUrl: String) {
        url = buildConfigUrl.trim().trimEnd('/')
        ServerBranding.fixedHostLabel = if (isFixed) LABEL else null
    }

    /** Whether [serverUrl] is the fixed server (same scheme, host and port). */
    fun matches(serverUrl: String?): Boolean {
        if (!isFixed || serverUrl.isNullOrBlank()) return false
        return origin(serverUrl) == origin(url)
    }

    private fun origin(value: String): String? {
        val uri = runCatching { URI(value.trim()) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase() ?: return null
        val port = uri.port.takeIf { it > 0 } ?: if (scheme == "http") 80 else 443
        return "$scheme://$host:$port"
    }
}
