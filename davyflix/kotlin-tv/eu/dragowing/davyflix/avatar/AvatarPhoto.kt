package eu.dragowing.davyflix.avatar

import android.content.Context
import android.net.Uri

/** The phone can upload an own photo; the TV has no photos to pick from. */
internal const val CAN_PICK_PHOTO = false

@Suppress("UNUSED_PARAMETER", "RedundantSuspendModifier")
internal suspend fun readAvatarPhoto(context: Context, uri: Uri): ByteArray? = null
