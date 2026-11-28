package eu.dragowing.davyflix.updater

import androidx.core.content.FileProvider

/**
 * Shares the downloaded update APK with the system package installer. A
 * subclass with its own authority, so it never clashes with the phone app's
 * upstream `${applicationId}.fileprovider`.
 */
class DavyFlixUpdateFileProvider : FileProvider()
