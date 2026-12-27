package eu.dragowing.davyflix.wrapped

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import eu.dragowing.davyflix.tour.DavyFlixTour
import eu.dragowing.davyflix.theme.DavyFlixThemeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.koin.core.context.GlobalContext
import org.siloserver.silo.network.TokenManager
import java.time.LocalDate

/**
 * Entry points of DavyFlix Wrapped (see CLAUDE.md, "DavyFlix Wrapped"). The
 * upstream screens only call [rememberWrappedAvailable], [open] and
 * [WrappedInvitation].
 */
object DavyFlixWrapped {
    const val MENU_LABEL = WRAPPED_NAME
    internal const val EXTRA_YEAR = "year"

    /** Last answer per server and profile, so the menu row does not pop in. */
    @Volatile
    private var cached: Pair<String, WrappedCapabilities>? = null

    /** Without a [year] the recap opens on the running one, or on last year's until 16 January. */
    fun open(context: Context, year: Int? = null) {
        context.startActivity(
            Intent(context, DavyFlixWrappedActivity::class.java)
                .putExtra(EXTRA_YEAR, year ?: defaultYear())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK.takeIf { context !is Activity } ?: 0),
        )
    }

    internal fun defaultYear(today: LocalDate = LocalDate.now()): Int = wrappedSeason(today) ?: today.year

    /** The server and profile that are active now, or null when nobody is signed in. */
    internal suspend fun scopeKey(): String? = try {
        val tokens = GlobalContext.get().get<TokenManager>()
        tokens.snapshotCurrentScope()?.let { it.serverUrl + "|" + tokens.getProfileId().orEmpty() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    internal fun cachedFor(key: String?) = cached?.takeIf { it.first == key }?.second

    internal suspend fun capabilities(key: String): WrappedCapabilities? = try {
        WrappedApi.capabilities().also { cached = key to it }
    } catch (_: WrappedException) {
        cachedFor(key)
    }
}

/** Whether the server has a recap for this profile. Checked again when [refreshKey] changes. */
@Composable
fun rememberWrappedAvailable(refreshKey: Any? = Unit): Boolean {
    val available by produceState(false, refreshKey) {
        val key = DavyFlixWrapped.scopeKey() ?: return@produceState
        value = DavyFlixWrapped.cachedFor(key)?.available == true
        value = DavyFlixWrapped.capabilities(key)?.available == true
    }
    return available
}

class DavyFlixWrappedActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val isTv = packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)
        val startYear = intent.getIntExtra(DavyFlixWrapped.EXTRA_YEAR, DavyFlixWrapped.defaultYear())
        setContent {
            var year by rememberSaveable { mutableIntStateOf(startYear) }
            var attempt by remember { mutableIntStateOf(0) }
            val state by produceState<WrappedState>(WrappedState.Loading, year, attempt) {
                value = WrappedState.Loading
                value = try {
                    WrappedState.Ready(WrappedApi.report(year))
                } catch (_: WrappedException) {
                    WrappedState.Failed
                }
            }
            val current = remember { LocalDate.now().year }
            WrappedStory(
                state = state,
                year = year,
                years = listOf(current, current - 1),
                isTv = isTv,
                onYear = { year = it },
                onRetry = { attempt++ },
                onClose = { finish() },
            )
        }
    }
}

/** Lets Home settle, and any update or profile screen come first. */
private const val INVITE_DELAY_MS = 2_500L

/**
 * The once-a-year pop-up on Home, from 17 December through 16 January. The
 * server grants it once per profile, for the website, the phone and the TV
 * together, so it is only claimed when Home is really in front.
 */
@Composable
fun WrappedInvitation(isTv: Boolean) {
    val context = LocalContext.current
    val window = LocalWindowInfo.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var invited by rememberSaveable { mutableStateOf<Int?>(null) }
    LaunchedEffect(lifecycle) {
        var asked: String? = null
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val year = wrappedSeason(LocalDate.now()) ?: return@repeatOnLifecycle
            val key = DavyFlixWrapped.scopeKey() ?: return@repeatOnLifecycle
            if (asked == key || invited != null) return@repeatOnLifecycle
            delay(INVITE_DELAY_MS)
            // The welcome tour and the taste picker go first; the server grants this pop-up only once.
            DavyFlixTour.awaitNothingToOpen()
            while (!window.isWindowFocused) delay(1_000L)
            try {
                if (DavyFlixWrapped.capabilities(key)?.invitations != true) {
                    asked = key
                    return@repeatOnLifecycle
                }
                // The server grants this once, so leaving Home now must not lose the answer.
                withContext(NonCancellable) {
                    val prompt = WrappedApi.claimInvitation(year)
                    asked = key
                    if (prompt && DavyFlixWrapped.scopeKey() == key) invited = year
                }
            } catch (_: WrappedException) {
                // No connection: ask again the next time Home comes to the front.
            }
        }
    }
    invited?.let { year ->
        Dialog(onDismissRequest = { invited = null }) {
            InvitationCard(
                year = year,
                isTv = isTv,
                onWatch = {
                    invited = null
                    DavyFlixWrapped.open(context, year)
                },
                onLater = { invited = null },
            )
        }
    }
}

@Composable
internal fun InvitationCard(year: Int, isTv: Boolean, onWatch: () -> Unit, onLater: () -> Unit) {
    val fonts = rememberWrappedFonts()
    val first = remember { FocusRequester() }
    if (isTv) LaunchedEffect(Unit) { first.requestFocus() }
    Column(
        Modifier
            .widthIn(max = 430.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(WrNavy)
            .border(1.dp, WrLine, RoundedCornerShape(20.dp)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().height(3.dp).background(WrStripe))
        Column(
            Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Image(rememberWrappedMark(), contentDescription = null, modifier = Modifier.size(56.dp))
            Text(
                "Je $WRAPPED_NAME $year is er",
                color = WrInk,
                fontFamily = fonts,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 26.sp,
                lineHeight = 1.15.em,
                letterSpacing = (-0.03).em,
                textAlign = TextAlign.Center,
            )
            Text(
                "Beleef de verhalen die je jaar vulden opnieuw en ontdek wat ze over jou zeggen.",
                color = WrMuted,
                fontFamily = fonts,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                lineHeight = 1.4.em,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            InvitationButton("Mijn Wrapped bekijken", isTv, primary = true, Modifier.focusRequester(first), onWatch)
            InvitationButton("Misschien later", isTv, primary = false, Modifier, onLater)
        }
    }
}

@Composable
private fun InvitationButton(label: String, isTv: Boolean, primary: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val palette = DavyFlixThemeState.palette
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val filled = if (isTv) focused else primary
    val container = if (!filled) Color.Transparent else if (isTv) WrInk else palette.accent
    val content = if (!filled) WrInk else if (isTv) WrNight else palette.onAccent
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(container)
            .border(1.dp, if (filled) Color.Transparent else WrLine, RoundedCornerShape(12.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Label(label, rememberWrappedFonts(), 16.dp, color = content)
    }
}
