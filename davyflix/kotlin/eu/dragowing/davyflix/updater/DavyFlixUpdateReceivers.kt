package eu.dragowing.davyflix.updater

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.core.content.IntentCompat

/**
 * Result of the PackageInstaller session that [DavyFlixUpdater] commits on
 * Android 12+: shows Android's confirmation when it asks for one, reports a
 * failed or cancelled install on the update screen, and reopens DavyFlix on
 * success.
 */
class DavyFlixInstallStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        // A new attempt removes the sessions of earlier ones, which report back as cancelled.
        if (status > PackageInstaller.STATUS_SUCCESS &&
            !DavyFlixUpdater.isCurrentSession(intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1))
        ) {
            return
        }
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                DavyFlixUpdater.onUserActionRequired(context, confirm)
            }
            PackageInstaller.STATUS_SUCCESS -> DavyFlixUpdater.relaunchAfterUpdate(context)
            PackageInstaller.STATUS_FAILURE_ABORTED -> DavyFlixUpdater.onInstallFailed(
                "De installatie is geannuleerd. DavyFlix moet bijgewerkt worden om verder te gaan.",
                canRetry = true,
            )
            PackageInstaller.STATUS_FAILURE_STORAGE -> DavyFlixUpdater.onInstallFailed(
                "Er is niet genoeg opslagruimte om de update te installeren. Maak ruimte vrij en probeer het opnieuw.",
                canRetry = true,
            )
            PackageInstaller.STATUS_FAILURE_CONFLICT,
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE,
            -> DavyFlixUpdater.onInstallFailed(
                "Android kon de update niet over de geïnstalleerde app heen zetten " +
                    "(${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "status $status"}). " +
                    "Is de app met een andere sleutel gesigneerd, verwijder DavyFlix dan eenmalig en installeer de nieuwe versie.",
                canRetry = false,
            )
            else -> DavyFlixUpdater.onSessionBroken(
                context,
                intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "status $status",
            )
        }
    }

    companion object {
        const val ACTION = "eu.dragowing.davyflix.updater.INSTALL_STATUS"
    }
}

/**
 * MY_PACKAGE_REPLACED: Android finished installing a new DavyFlix version.
 * Reopens the app when the updater started that install (phone and TV).
 */
class DavyFlixPackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        DavyFlixUpdater.relaunchAfterUpdate(context)
    }
}
