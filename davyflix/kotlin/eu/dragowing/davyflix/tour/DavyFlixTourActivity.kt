package eu.dragowing.davyflix.tour

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.activity.viewModels
import eu.dragowing.davyflix.theme.DavyFlixThemeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext
import org.siloserver.silo.model.onboarding.OnboardingStep
import org.siloserver.silo.network.ApiResult
import org.siloserver.silo.network.AuthScopeSnapshot
import org.siloserver.silo.repository.OnboardingRepository

/**
 * DavyFlix fork: the TV's welcome tour and, for the phone and the TV, the
 * picker for titles a profile likes. See [DavyFlixTour] for when it opens.
 */
class DavyFlixTourActivity : ComponentActivity() {
    private val model: DavyFlixTourViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val isTv = DavyFlixTour.isTv(this)
        val mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_TASTE
        model.start(mode, isTv)
        setContent {
            val palette = DavyFlixThemeState.palette
            val nl = DavyFlixTourTexts.isDutch(LocalConfiguration.current.locales[0])
            val labels = remember(nl) { TourLabels(nl) }
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = palette.accent,
                    onPrimary = palette.onAccent,
                    background = palette.background,
                    onBackground = TourText,
                    surface = palette.surfaceElevated,
                    onSurface = TourText,
                    onSurfaceVariant = TourTextSecondary,
                ),
            ) {
                Surface(color = palette.background, modifier = Modifier.fillMaxSize()) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to palette.accent.copy(alpha = 0.12f),
                                    0.5f to Color.Transparent,
                                ),
                            )
                            .systemBarsPadding(),
                    ) {
                        Content(isTv, required = mode != MODE_TASTE_SETTINGS && mode != MODE_REPLAY, labels)
                    }
                }
            }
        }
    }

    @Composable
    private fun Content(isTv: Boolean, required: Boolean, labels: TourLabels) {
        when (val page = model.page.collectAsState().value) {
            Page.Loading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }

            Page.Closed -> LaunchedEffect(Unit) { finish() }

            is Page.Tour -> {
                BackHandler { if (page.index > 0) model.previous() else model.leaveTour() }
                TourStepScreen(
                    steps = page.steps,
                    index = page.index,
                    isTv = isTv,
                    labels = labels,
                    onNext = model::next,
                    onBack = model::previous,
                    onSkip = model::leaveTour,
                )
            }

            is Page.Taste -> {
                val scope = rememberCoroutineScope()
                // Picking is not optional: Back leaves the app, and the picker is
                // there again next time. A server that cannot answer never locks anyone out.
                BackHandler { if (required && !page.picker.loadFailed) moveTaskToBack(true) else finish() }
                TastePickerScreen(
                    picker = page.picker,
                    isTv = isTv,
                    labels = labels,
                    dismissible = !required,
                    onLoadMore = { scope.launch { page.picker.loadMore() } },
                    onDone = {
                        scope.launch {
                            if (page.picker.save()) {
                                DavyFlixTour.markTasteDone(this@DavyFlixTourActivity, page.scope)
                                Toast.makeText(applicationContext, labels.saved, Toast.LENGTH_SHORT).show()
                                finish()
                            }
                        }
                    },
                    onClose = { finish() },
                )
            }
        }
    }

    companion object {
        internal const val EXTRA_MODE = "mode"

        /** The tour, recorded on the server, and then the picker. */
        internal const val MODE_TOUR = "tour"

        /** The tour from Settings; nothing is recorded. */
        internal const val MODE_REPLAY = "replay"

        /** The picker, required. */
        internal const val MODE_TASTE = "taste"

        /** The picker right after the phone's tour, unless the profile has enough favourites. */
        internal const val MODE_AFTER_TOUR = "after-tour"

        /** The picker from Settings, which can be closed. */
        internal const val MODE_TASTE_SETTINGS = "taste-settings"
    }
}

internal val TourText = Color(0xFFEDEDED)
internal val TourTextSecondary = Color(0xFFEDEDED).copy(alpha = 0.7f)

internal sealed interface Page {
    data object Loading : Page
    data object Closed : Page
    data class Tour(val steps: List<OnboardingStep>, val index: Int) : Page
    data class Taste(val picker: TastePicker, val scope: AuthScopeSnapshot) : Page
}

/** Keeps the tour's place and the picks across a rotation. */
internal class DavyFlixTourViewModel : ViewModel() {
    private val _page = MutableStateFlow<Page>(Page.Loading)
    val page: StateFlow<Page> = _page

    private var started = false
    private var recorded = false
    private var tourId = ""
    private lateinit var owner: AuthScopeSnapshot
    private val repository: OnboardingRepository get() = GlobalContext.get().get()

    fun start(mode: String, isTv: Boolean) {
        if (started) return
        started = true
        viewModelScope.launch {
            owner = DavyFlixTour.currentScope() ?: return@launch close()
            when (mode) {
                DavyFlixTourActivity.MODE_TOUR, DavyFlixTourActivity.MODE_REPLAY ->
                    loadTour(isTv, record = mode == DavyFlixTourActivity.MODE_TOUR)
                DavyFlixTourActivity.MODE_AFTER_TOUR -> tasteUnlessDone()
                else -> openPicker()
            }
        }
    }

    private suspend fun loadTour(isTv: Boolean, record: Boolean) {
        val flow = (repository.getFlow(if (isTv) "tv" else "phone", owner) as? ApiResult.Success)?.data
            ?: return close()
        // Settings live in Settings; the phone's first run shows those steps in its own tour screen.
        val steps = flow.steps
            .filter { it.kind in SHOWN_KINDS }
            .map { DavyFlixTourTexts.localize(it) }
        if (steps.isEmpty()) return close()
        tourId = flow.tourId
        recorded = record
        val lastStep = if (record) {
            (repository.getState(owner) as? ApiResult.Success)?.data?.lastStep
        } else {
            null
        }
        _page.value = Page.Tour(steps, steps.indexOfFirst { it.id == lastStep }.coerceAtLeast(0))
    }

    fun next() {
        val tour = _page.value as? Page.Tour ?: return
        val step = tour.steps[tour.index]
        if (step.kind == DavyFlixTour.KIND_HANDOFF) return finishTour(tour, skipped = false, taste = true)
        if (tour.index == tour.steps.lastIndex) return finishTour(tour, skipped = false, taste = false)
        val next = tour.index + 1
        _page.value = tour.copy(index = next)
        if (recorded) save { repository.recordStep(tourId, tour.steps[next].id, owner) }
    }

    fun previous() {
        val tour = _page.value as? Page.Tour ?: return
        if (tour.index > 0) _page.value = tour.copy(index = tour.index - 1)
    }

    /** Skips the explanation, not the picker: that one is for everyone. */
    fun leaveTour() {
        val tour = _page.value as? Page.Tour ?: return
        finishTour(tour, skipped = true, taste = recorded && tour.steps.any { it.kind == DavyFlixTour.KIND_HANDOFF })
    }

    private fun finishTour(tour: Page.Tour, skipped: Boolean, taste: Boolean) {
        val step = tour.steps[tour.index].id
        if (recorded) {
            save {
                if (skipped) repository.skip(tourId, step, owner) else repository.complete(tourId, step, owner)
            }
        }
        if (!taste) return close()
        if (!recorded) return openPicker()
        _page.value = Page.Loading
        viewModelScope.launch { tasteUnlessDone() }
    }

    private suspend fun tasteUnlessDone() {
        if (DavyFlixTour.hasEnoughFavorites(owner) == true) {
            GlobalContext.get().get<android.content.Context>().let { DavyFlixTour.markTasteDone(it, owner) }
            close()
        } else {
            openPicker()
        }
    }

    private fun openPicker() {
        val picker = TastePicker(ServerTasteApi(owner))
        _page.value = Page.Taste(picker, owner)
        viewModelScope.launch { picker.loadMore() }
    }

    private fun close() {
        _page.value = Page.Closed
    }

    /**
     * Saves progress in order. Each write needs the state the previous one
     * left, and a failed write leaves none, so read it again and try once more.
     */
    private fun save(write: suspend () -> ApiResult<Unit>) {
        writes.launch {
            writeOrder.lock()
            try {
                if (write() !is ApiResult.Success && repository.getState(owner) is ApiResult.Success) write()
            } finally {
                writeOrder.unlock()
            }
        }
    }

    private companion object {
        val SHOWN_KINDS = setOf("welcome", "feature_card", DavyFlixTour.KIND_HANDOFF)

        /** Outlives the screen, so the last save still arrives after it closes. */
        val writes = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val writeOrder = kotlinx.coroutines.sync.Mutex()
    }
}
