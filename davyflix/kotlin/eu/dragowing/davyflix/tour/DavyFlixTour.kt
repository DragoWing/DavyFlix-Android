package eu.dragowing.davyflix.tour

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext
import org.siloserver.silo.model.onboarding.OnboardingState
import org.siloserver.silo.network.ApiResult
import org.siloserver.silo.network.AuthScopeSnapshot
import org.siloserver.silo.network.TokenManager
import org.siloserver.silo.repository.OnboardingRepository

/**
 * DavyFlix fork: the welcome tour in the apps (see CLAUDE.md, "Welkomsttour en
 * smaakkiezer"). The TV shows the server's tour to a profile that has not done
 * it on any device; the phone keeps upstream's tour screen for that. After it,
 * every profile picks a few titles it likes, once, also when the tour was
 * finished long ago. A profile that already has [TastePicker.MIN_PICKS]
 * favourites (picked on the website, or with the heart) is not asked.
 *
 * "Picked" lives on the server as the tour's last step ([TASTE_DONE]), so one
 * device is enough. The server keeps a finished tour finished when that changes.
 */
object DavyFlixTour {
    const val TOUR_LABEL = "Rondleiding bekijken"
    const val TASTE_LABEL = "Kies wat je leuk vindt"

    internal const val TASTE_DONE = "davyflix-taste-done"
    internal const val KIND_HANDOFF = "handoff"
    private const val STEP_TASTE = "handoff-taste"

    /** Lets the home screen settle (and the startup splash leave) first. */
    private const val SETTLE_MS = 1_500L
    private const val PREFS = "davyflix_tour"

    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val settled = MutableStateFlow(false)

    internal enum class Next { NOTHING, TOUR, TASTE }

    /** What the home screen should open for this profile. */
    internal fun nextFor(state: OnboardingState, tasteOffered: Boolean, isTv: Boolean): Next = when {
        !state.done -> if (isTv) Next.TOUR else Next.NOTHING // the phone's own tour screen comes before Home
        state.lastStep == TASTE_DONE || !tasteOffered -> Next.NOTHING
        else -> Next.TASTE
    }

    /** Placed on the home screen of both apps; [atHome] is false while another tab shows. */
    @Composable
    fun Host(atHome: Boolean = true) {
        val context = LocalContext.current
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(atHome, lifecycle) {
            if (!atHome) return@LaunchedEffect
            // Cancelled when the player or another screen comes on top; checked again on return.
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                delay(SETTLE_MS)
                check(context)
            }
        }
    }

    /**
     * Suspends until the home screen has nothing of ours left to open, so another
     * home screen pop-up can wait its turn. A failed check does not hold it up.
     */
    suspend fun awaitNothingToOpen() {
        settled.first { it }
    }

    private suspend fun check(context: Context) {
        settled.value = false
        settled.value = !openNext(context)
    }

    /** True when the tour or the picker opened. */
    private suspend fun openNext(context: Context): Boolean {
        val scope = currentScope() ?: return false
        if (isTasteDone(context, scope)) return false
        val repository = GlobalContext.get().get<OnboardingRepository>()
        val state = (repository.getState(scope) as? ApiResult.Success)?.data ?: return false
        if (state.done && state.lastStep == TASTE_DONE) {
            markLocally(context, scope)
            return false
        }
        val isTv = isTv(context)
        val flow = (repository.getFlow(if (isTv) "tv" else "phone", scope) as? ApiResult.Success)?.data ?: return false
        when (nextFor(state, flow.steps.any { it.id == STEP_TASTE }, isTv)) {
            Next.NOTHING -> return false
            Next.TOUR -> open(context, DavyFlixTourActivity.MODE_TOUR)
            Next.TASTE -> {
                // No answer means no question now; the next visit to the home screen asks again.
                val done = hasEnoughFavorites(scope) ?: return false
                if (done) {
                    markTasteDone(context, scope)
                    return false
                }
                open(context, DavyFlixTourActivity.MODE_TASTE)
            }
        }
        return true
    }

    internal suspend fun hasEnoughFavorites(scope: AuthScopeSnapshot): Boolean? = try {
        ServerTasteApi(scope).favoriteIds().size >= TastePicker.MIN_PICKS
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** The phone's tour screen ended (finished or skipped): go on to the picker at once. */
    fun openTasteAfterTour(context: Context) = open(context, DavyFlixTourActivity.MODE_AFTER_TOUR)

    /** Settings: watch the tour again; nothing is recorded. */
    fun replay(context: Context) = open(context, DavyFlixTourActivity.MODE_REPLAY)

    /** Settings: change the picks. */
    fun openTaste(context: Context) = open(context, DavyFlixTourActivity.MODE_TASTE_SETTINGS)

    private fun open(context: Context, mode: String) {
        context.startActivity(
            Intent(context, DavyFlixTourActivity::class.java)
                .putExtra(DavyFlixTourActivity.EXTRA_MODE, mode)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK.takeIf { context !is Activity } ?: 0),
        )
    }

    internal suspend fun currentScope(): AuthScopeSnapshot? =
        GlobalContext.getOrNull()?.get<TokenManager>()?.snapshotCurrentScope()?.takeIf { !it.profileId.isNullOrBlank() }

    /** Remembers the picks as made, here at once and on the server for the other devices. */
    internal fun markTasteDone(context: Context, scope: AuthScopeSnapshot) {
        markLocally(context, scope)
        io.launch {
            val repository = GlobalContext.get().get<OnboardingRepository>()
            // The tour's own save may still be on its way; a stale write is tried once more.
            repeat(2) {
                val state = (repository.getState(scope) as? ApiResult.Success)?.data ?: return@launch
                if (!state.done || state.lastStep == TASTE_DONE) return@launch
                if (repository.recordStep(state.tourId, TASTE_DONE, scope) is ApiResult.Success) return@launch
            }
        }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun key(scope: AuthScopeSnapshot) = "taste:${scope.serverId}:${scope.accountId}:${scope.profileId}"

    private fun isTasteDone(context: Context, scope: AuthScopeSnapshot) = prefs(context).getBoolean(key(scope), false)

    private fun markLocally(context: Context, scope: AuthScopeSnapshot) =
        prefs(context).edit().putBoolean(key(scope), true).apply()

    internal fun isTv(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
}
