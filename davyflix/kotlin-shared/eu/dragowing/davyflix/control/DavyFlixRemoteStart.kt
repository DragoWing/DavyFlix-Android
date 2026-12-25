package eu.dragowing.davyflix.control

import org.siloserver.silo.model.catalog.FileVersion

/**
 * DavyFlix Control: a title that moves to another screen may start on another AIOStreams release
 * there, because the one that played can be gone by then. A file on the server's own disks stays the
 * exact file. The server applies the same rule.
 */
object DavyFlixRemoteStart {
    fun isVirtual(version: FileVersion?): Boolean =
        version != null && (version.container == "virtual" || version.filePath?.trim()?.startsWith("virtual:/", ignoreCase = true) == true)

    /** Whether the start another screen asked for with [remoteAttempt] may play another release than [fileId]. */
    fun mayChangeRelease(remoteAttempt: String?, fileId: Int?, versions: List<FileVersion>): Boolean {
        if (remoteAttempt == null) return false
        val asked = versions.firstOrNull { it.fileId == fileId }
        return if (asked != null) isVirtual(asked) else versions.isNotEmpty() && versions.all(::isVirtual)
    }
}
