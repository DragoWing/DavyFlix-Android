package eu.dragowing.davyflix.theme

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * DavyFlix fork: the theme picker (Instellingen → Thema), one activity for the
 * phone and the TV. Each card previews its theme; picking one applies it at
 * once and saves it for the active profile (`ui.davyflix_theme`), so the
 * website and the other app follow.
 */
class DavyFlixThemeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val isTv = isTv(this)
        DavyFlixThemeController.refresh(force = true)
        setContent {
            val palette = DavyFlixThemeState.palette
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = palette.accent,
                    onPrimary = palette.onAccent,
                    background = palette.background,
                    onBackground = TextPrimary,
                    surface = palette.surfaceElevated,
                    onSurface = TextPrimary,
                    onSurfaceVariant = TextSecondary,
                ),
            ) {
                Surface(color = palette.background, modifier = Modifier.fillMaxSize()) {
                    ThemePickerScreen(isTv = isTv, onBack = { finish() })
                }
            }
        }
    }

    companion object {
        const val LABEL = "Thema"

        fun open(context: Context) {
            context.startActivity(
                Intent(context, DavyFlixThemeActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK.takeIf { context !is Activity } ?: 0),
            )
        }

        /** The settings row's value: the active theme's name. */
        val currentName: String get() = DavyFlixThemeState.current.displayName

        private fun isTv(context: Context): Boolean =
            context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)
    }
}

private val TextPrimary = Color(0xFFEDEDED)
private val TextSecondary = Color(0xFFEDEDED).copy(alpha = 0.66f)

@Composable
private fun ThemePickerScreen(isTv: Boolean, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val current = DavyFlixThemeState.current
    val firstFocus = remember { FocusRequester() }
    val palette = DavyFlixThemeState.palette

    Column(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to palette.accent.copy(alpha = 0.10f),
                    0.45f to Color.Transparent,
                ),
            )
            .systemBarsPadding()
            .padding(horizontal = if (isTv) 56.dp else 20.dp, vertical = if (isTv) 32.dp else 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!isTv) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Terug", tint = TextPrimary)
                }
                Spacer(Modifier.width(4.dp))
            }
            Column {
                Text(
                    "Thema",
                    color = TextPrimary,
                    fontSize = if (isTv) 30.sp else 26.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "Kies de kleuren van DavyFlix voor dit profiel. Geldt ook op de website en in de andere app; de videospeler blijft altijd zwart.",
                    color = TextSecondary,
                    fontSize = if (isTv) 15.sp else 14.sp,
                )
                DavyFlixThemeState.holiday?.let { holiday ->
                    Text(
                        "Het feestdag-thema ${holiday.displayName} is nu actief. Daarna gebruikt dit profiel weer het thema dat je hier kiest.",
                        color = holiday.palette.accentStrong,
                        fontSize = if (isTv) 15.sp else 14.sp,
                    )
                }
            }
        }
        Spacer(Modifier.height(if (isTv) 24.dp else 16.dp))
        LazyVerticalGrid(
            columns = if (isTv) GridCells.Fixed(3) else GridCells.Adaptive(minSize = 300.dp),
            horizontalArrangement = Arrangement.spacedBy(if (isTv) 20.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (isTv) 20.dp else 12.dp),
            contentPadding = PaddingValues(bottom = 24.dp, top = 6.dp, start = 6.dp, end = 6.dp),
        ) {
            items(DavyFlixThemeId.entries, key = { it.id }) { theme ->
                ThemeCard(
                    theme = theme,
                    selected = theme == current,
                    isTv = isTv,
                    modifier = if (theme == current) Modifier.focusRequester(firstFocus) else Modifier,
                    onClick = {
                        scope.launch {
                            val saved = DavyFlixThemeController.select(theme)
                            if (!saved) {
                                Toast.makeText(context, "Thema kon niet worden opgeslagen.", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                HolidayMotionPicker(isTv = isTv)
            }
        }
    }
    if (isTv) {
        LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }
    }
}

@Composable
private fun ThemeCard(
    theme: DavyFlixThemeId,
    selected: Boolean,
    isTv: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val p = theme.palette
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.04f else 1f, label = "themeCardScale")
    val border by animateColorAsState(
        when {
            focused -> Color.White
            selected -> p.accent
            else -> Color.White.copy(alpha = 0.10f)
        },
        label = "themeCardBorder",
    )
    val shape = RoundedCornerShape(18.dp)
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        shape = shape,
        color = p.surface,
        border = BorderStroke(if (focused || selected) 2.dp else 1.dp, border),
        modifier = modifier
            .scale(scale)
            .shadow(
                elevation = if (focused || selected) 18.dp else 0.dp,
                shape = shape,
                ambientColor = p.glow,
                spotColor = p.glow,
            ),
    ) {
        Column {
            ThemePreview(theme, height = if (isTv) 120 else 110)
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(12.dp)
                        .shadow(6.dp, CircleShape, ambientColor = p.accent, spotColor = p.accent)
                        .clip(CircleShape)
                        .background(p.accent),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(theme.displayName, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(theme.description, color = TextSecondary, fontSize = 13.sp)
                }
                if (selected) {
                    Box(
                        Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(p.accent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.Check, contentDescription = "Gekozen", tint = p.onAccent, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

/**
 * "Feestdag-animaties": Volledig, Licht or Uit for this device. The holiday
 * colours stay in every mode.
 */
@Composable
private fun HolidayMotionPicker(isTv: Boolean) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val current = DavyFlixHolidayMotionSettings.mode(context)
    val recommended = DavyFlixHolidayMotionSettings.recommended(context)
    val ram = remember { DavyFlixHolidayMotionSettings.totalRamGb(context) }
    val palette = DavyFlixThemeState.palette
    Column(Modifier.padding(top = if (isTv) 12.dp else 8.dp)) {
        Text(
            "Feestdag-animaties",
            color = TextPrimary,
            fontSize = if (isTv) 20.sp else 18.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            "Sneeuw, sterretjes, hartjes, paaseitjes en vleermuisjes tijdens de feestdagen. Geldt alleen voor dit apparaat; " +
                "aanbevolen hier: ${recommended.label}" + (ram?.let { " ($it GB werkgeheugen)" } ?: "") + ".",
            color = TextSecondary,
            fontSize = if (isTv) 15.sp else 14.sp,
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(if (isTv) 16.dp else 8.dp)) {
            DavyFlixHolidayMotion.entries.forEach { mode ->
                val selected = mode == current
                val interaction = remember { MutableInteractionSource() }
                val focused by interaction.collectIsFocusedAsState()
                Surface(
                    onClick = { DavyFlixHolidayMotionSettings.select(context, mode) },
                    interactionSource = interaction,
                    shape = RoundedCornerShape(14.dp),
                    color = if (selected) palette.accent.copy(alpha = 0.18f) else palette.surface,
                    border = BorderStroke(
                        if (focused || selected) 2.dp else 1.dp,
                        when {
                            focused -> Color.White
                            selected -> palette.accent
                            else -> Color.White.copy(alpha = 0.10f)
                        },
                    ),
                    modifier = Modifier.weight(1f),
                ) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                        Text(mode.label, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(mode.description, color = TextSecondary, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

/** A miniature home screen in the theme's colours: a hero fading into the page, a Play pill and a row of cards. */
@Composable
private fun ThemePreview(theme: DavyFlixThemeId, height: Int) {
    val p = theme.palette
    Box(
        Modifier
            .fillMaxWidth()
            .height(height.dp)
            .background(p.background),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height((height * 0.62f).dp)
                .background(Brush.linearGradient(listOf(p.surfaceElevated, p.accent.copy(alpha = 0.28f)))),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height((height * 0.62f).dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, p.background))),
        )
        Box(
            Modifier
                .padding(start = 14.dp, top = (height * 0.32f).dp)
                .size(width = 44.dp, height = 12.dp)
                .shadow(8.dp, RoundedCornerShape(50), ambientColor = p.glow, spotColor = p.glow)
                .clip(RoundedCornerShape(50))
                .background(p.accent),
        )
        Row(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            repeat(4) { i ->
                Box(
                    Modifier
                        .weight(1f)
                        .height(30.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(p.surfaceElevated)
                        .then(if (i == 0) Modifier.border(1.5.dp, p.accent, RoundedCornerShape(6.dp)) else Modifier),
                ) {
                    if (i < 2) {
                        Box(
                            Modifier
                                .align(Alignment.BottomStart)
                                .padding(3.dp)
                                .fillMaxWidth(if (i == 0) 0.6f else 0.3f)
                                .height(2.dp)
                                .clip(RoundedCornerShape(50))
                                .background(p.accent),
                        )
                    }
                }
            }
        }
    }
}
