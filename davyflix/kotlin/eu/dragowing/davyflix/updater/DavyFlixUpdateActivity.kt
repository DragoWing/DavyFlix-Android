package eu.dragowing.davyflix.updater

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback

/**
 * Full-screen, non-dismissable update screen ("DavyFlix wordt bijgewerkt…").
 * Back does nothing; the screen closes itself only when the update cannot go
 * on and the user picks "Sluiten". The state lives in [DavyFlixUpdater], so a
 * rotation or a trip to the permission screen does not lose it.
 */
class DavyFlixUpdateActivity : ComponentActivity() {
    private lateinit var title: TextView
    private lateinit var message: TextView
    private lateinit var progress: ProgressBar
    private lateinit var percent: TextView
    private lateinit var primary: Button
    private lateinit var secondary: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = Unit // Forced update: Back does nothing.
            },
        )
        setContentView(buildContent())
    }

    override fun onStart() {
        super.onStart()
        DavyFlixUpdater.observe(::render)
    }

    override fun onResume() {
        super.onResume()
        DavyFlixUpdater.onUpdateScreenResumed(this)
    }

    override fun onStop() {
        DavyFlixUpdater.observe(null)
        super.onStop()
    }

    private fun render(state: DavyFlixUpdater.UpdateState?) {
        if (state == null) {
            finish()
            return
        }
        val version = state.version.ifBlank { null }?.let { " $it" }.orEmpty()
        when (state) {
            is DavyFlixUpdater.UpdateState.Downloading -> {
                title.text = "DavyFlix wordt bijgewerkt…"
                message.text = "De nieuwe versie$version wordt gedownload. Even geduld, DavyFlix start daarna vanzelf opnieuw."
                progress.visibility = View.VISIBLE
                progress.isIndeterminate = state.percent == null
                progress.progress = state.percent ?: 0
                percent.visibility = View.VISIBLE
                percent.text = state.percent?.let { "$it%" } ?: "0%"
                showButtons(null, null)
            }
            is DavyFlixUpdater.UpdateState.NeedsPermission -> {
                title.text = "Toestemming nodig om bij te werken"
                message.text =
                    "De nieuwe versie$version is gedownload. Android moet DavyFlix eerst toestaan om apps te " +
                    "installeren.\n\nDruk op \"Instellingen openen\", zet de schakelaar \"Toestaan van deze bron\" " +
                    "(of \"Onbekende apps installeren\") aan voor DavyFlix en ga terug. De installatie start dan vanzelf."
                progress.visibility = View.GONE
                percent.visibility = View.GONE
                showButtons("Instellingen openen" to { DavyFlixUpdater.openUnknownSourcesSettings(this) }, null)
            }
            is DavyFlixUpdater.UpdateState.Installing -> {
                title.text = "DavyFlix wordt geïnstalleerd…"
                message.text =
                    "Versie$version wordt geïnstalleerd. Vraagt Android om te bevestigen, kies dan \"Installeren\" " +
                    "(of \"Bijwerken\"). DavyFlix start daarna vanzelf opnieuw."
                progress.visibility = View.VISIBLE
                progress.isIndeterminate = true
                percent.visibility = View.GONE
                showButtons("Installatie opnieuw starten" to { DavyFlixUpdater.retry(this) }, null)
            }
            is DavyFlixUpdater.UpdateState.Failed -> {
                title.text = "Bijwerken is niet gelukt"
                message.text = state.message
                progress.visibility = View.GONE
                percent.visibility = View.GONE
                showButtons(
                    "Opnieuw proberen" to { DavyFlixUpdater.retry(this) },
                    // Only when retrying the install cannot help (download or signature
                    // problem); a cancelled install must be retried.
                    if (state.canRetryInstall) null else "Sluiten" to { DavyFlixUpdater.dismiss() },
                )
            }
        }
    }

    private fun showButtons(first: Pair<String, () -> Unit>?, second: Pair<String, () -> Unit>?) {
        bind(primary, first)
        bind(secondary, second)
        if (first != null && !primary.isFocused && !secondary.isFocused) primary.requestFocus() // D-pad on TV
    }

    private fun bind(button: Button, action: Pair<String, () -> Unit>?) {
        if (action == null) {
            button.visibility = View.GONE
            button.setOnClickListener(null)
        } else {
            button.visibility = View.VISIBLE
            button.text = action.first
            button.setOnClickListener { action.second() }
        }
    }

    // region Layout (plain views, so the screen works the same on phone and TV)

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    private fun buildContent(): View {
        val icon = ImageView(this).apply {
            setImageDrawable(applicationInfo.loadIcon(packageManager))
            layoutParams = LinearLayout.LayoutParams(dp(96), dp(96)).apply { bottomMargin = dp(24) }
        }
        title = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            gravity = Gravity.CENTER
        }
        message = TextView(this).apply {
            setTextColor(Color.argb(0xCC, 0xFF, 0xFF, 0xFF))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.2f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12) }
        }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            layoutParams = LinearLayout.LayoutParams(dp(420), dp(12)).apply { topMargin = dp(32) }
        }
        percent = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12) }
        }
        primary = actionButton()
        secondary = actionButton()
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(32) }
            addView(primary)
            addView(secondary)
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(32), dp(32), dp(32), dp(32))
            layoutParams = LinearLayout.LayoutParams(dp(560).coerceAtMost(resources.displayMetrics.widthPixels), ViewGroup.LayoutParams.WRAP_CONTENT)
            addView(icon)
            addView(title)
            addView(message)
            addView(progress)
            addView(percent)
            addView(buttons)
        }
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setBackgroundColor(Color.BLACK)
            addView(column)
        }
    }

    private fun actionButton(): Button = Button(this).apply {
        isAllCaps = false
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        isFocusable = true
        isFocusableInTouchMode = false
        setPadding(dp(24), dp(12), dp(24), dp(12))
        background = StateListDrawable().apply {
            // A white border marks the focused button for the D-pad.
            addState(intArrayOf(android.R.attr.state_focused), pill(Color.argb(0x55, 0xFF, 0xFF, 0xFF), Color.WHITE))
            addState(intArrayOf(android.R.attr.state_pressed), pill(Color.argb(0x55, 0xFF, 0xFF, 0xFF), null))
            addState(intArrayOf(), pill(Color.argb(0x33, 0xFF, 0xFF, 0xFF), null))
        }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { marginStart = dp(8); marginEnd = dp(8) }
        visibility = View.GONE
    }

    private fun pill(fill: Int, stroke: Int?) = GradientDrawable().apply {
        cornerRadius = dp(24).toFloat()
        setColor(fill)
        if (stroke != null) setStroke(dp(3), stroke)
    }

    // endregion
}
