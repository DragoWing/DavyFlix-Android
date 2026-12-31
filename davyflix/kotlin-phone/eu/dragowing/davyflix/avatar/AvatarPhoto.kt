package eu.dragowing.davyflix.avatar

import android.content.Context
import android.net.Uri
import org.siloserver.silo.android.ui.screens.profiles.readProfilePhoto

/** The phone can upload an own photo; the TV has no photos to pick from. */
internal const val CAN_PICK_PHOTO = true

internal suspend fun readAvatarPhoto(context: Context, uri: Uri): ByteArray? =
    readProfilePhoto(context.contentResolver, uri)
