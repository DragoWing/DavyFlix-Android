package eu.dragowing.davyflix.admin

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.CancellationException
import org.koin.core.context.GlobalContext
import org.siloserver.silo.network.ApiResult
import org.siloserver.silo.network.TokenManager
import org.siloserver.silo.repository.AuthRepository
import org.siloserver.silo.repository.ProfileRepository

/**
 * Entry point for the DavyFlix admin screen (see CLAUDE.md, "Admin /
 * Serverbeheer"). The upstream profile menus only call [rememberIsServerAdmin],
 * read [MENU_LABEL] and call [open], so their DavyFlix lines stay small.
 */
object DavyFlixAdmin {
    const val MENU_LABEL = "Admin / Serverbeheer"

    fun open(context: Context) {
        context.startActivity(
            Intent(context, AdminActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK.takeIf { context !is Activity } ?: 0),
        )
    }

    /** Last answer per server + profile, so the menu row does not pop in on every open. */
    @Volatile
    private var cached: Pair<String, Boolean>? = null

    internal fun cachedFor(key: String?): Boolean = key != null && cached?.takeIf { it.first == key }?.second == true

    internal suspend fun scopeKey(): String? = try {
        val tokens = GlobalContext.get().get<TokenManager>()
        val scope = tokens.snapshotCurrentScope() ?: return null
        scope.serverUrl + "|" + tokens.getProfileId().orEmpty()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /**
     * True when the signed-in account has the server's admin role and the
     * active profile is that account's primary profile. Household profiles
     * and ordinary accounts never see the admin entry. The server checks the
     * role again on every admin request.
     */
    suspend fun isServerAdmin(): Boolean {
        val key = scopeKey() ?: return false
        return try {
            val koin = GlobalContext.get()
            val user = when (val result = koin.get<AuthRepository>().getCurrentUser()) {
                is ApiResult.Success -> result.data
                else -> return cachedFor(key)
            }
            val admin = user.role.equals("admin", ignoreCase = true) &&
                koin.get<ProfileRepository>().getActiveProfile()?.let { it.isPrimary && !it.isChild } != false
            cached = key to admin
            admin
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            cachedFor(key)
        }
    }
}

/**
 * Whether to show the admin row in a profile menu. Re-checked each time
 * [refreshKey] changes (pass the menu's expanded state).
 */
@Composable
fun rememberIsServerAdmin(refreshKey: Any? = Unit): Boolean {
    val admin by produceState(initialValue = false, refreshKey) {
        value = DavyFlixAdmin.cachedFor(DavyFlixAdmin.scopeKey())
        value = DavyFlixAdmin.isServerAdmin()
    }
    return admin
}
