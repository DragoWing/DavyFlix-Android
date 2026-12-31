package eu.dragowing.davyflix.privacy

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.dragowing.davyflix.theme.DavyFlixThemeState

/**
 * DavyFlix fork: the privacy page (Instellingen → Ondersteuning & Over), one
 * activity for the phone and the TV. It replaces the link to Silo's own
 * policy, which describes Silo's services. Keep [SECTIONS] true to what the
 * apps and the server do.
 */
class DavyFlixPrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val isTv = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        setContent {
            val palette = DavyFlixThemeState.palette
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = palette.accent,
                    background = palette.background,
                    onBackground = TextPrimary,
                    surface = palette.surface,
                    onSurface = TextPrimary,
                ),
            ) {
                Surface(color = palette.background, modifier = Modifier.fillMaxSize()) {
                    PrivacyScreen(isTv = isTv, onBack = { finish() })
                }
            }
        }
    }

    companion object {
        fun open(context: Context) {
            context.startActivity(
                Intent(context, DavyFlixPrivacyActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK.takeIf { context !is Activity } ?: 0),
            )
        }
    }
}

private val TextPrimary = Color(0xFFEDEDED)
private val TextSecondary = Color(0xFFEDEDED).copy(alpha = 0.72f)

private class PrivacySection(val title: String, val body: String)

private val SECTIONS = listOf(
    PrivacySection(
        "Op de DavyFlix-server",
        "Je account, profielen, kijkgeschiedenis, favorieten en instellingen staan op de DavyFlix-server. " +
            "Terwijl je de app gebruikt, ziet de beheerder ook of je online bent, op welk apparaat, en wat je bekijkt of zoekt.",
    ),
    PrivacySection(
        "Foutrapporten",
        "Foutrapporten gaan alleen naar de DavyFlix-server, nooit naar Silo. Er staan de appversie, " +
            "apparaatgegevens, recente afspeelsessies en logs in. Je kiest zelf of de app ze verstuurt.",
    ),
    PrivacySection(
        "Diensten die de app gebruikt",
        "GitHub voor updates, YouTube voor trailers, TMDB voor posters bij aanvragen en DiceBear voor de avatars Bottts " +
            "Neutral en Fun Emoji. Die diensten zien je IP-adres. " +
            "Live Captions gebruikt de spraakherkenning van je apparaat; die kan van Google zijn.",
    ),
    PrivacySection(
        "Diensten die de server gebruikt",
        "De server haalt films, series, streams en ondertitels op bij andere diensten. Voor AI-ondertiteling kan hij " +
            "geluid of tekst van de video naar een AI-dienst sturen. Koppel je een kijklijstdienst zoals Simkl, dan stuurt " +
            "hij daar ook je kijkgeschiedenis heen.",
    ),
    PrivacySection(
        "Vragen of gegevens laten verwijderen",
        "Vraag het de beheerder van de DavyFlix-server.",
    ),
)

@Composable
private fun PrivacyScreen(isTv: Boolean, onBack: () -> Unit) {
    val firstFocus = remember { FocusRequester() }
    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(horizontal = if (isTv) 56.dp else 20.dp, vertical = if (isTv) 32.dp else 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!isTv) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Terug", tint = TextPrimary)
                }
            }
            Text(
                "Privacy",
                color = TextPrimary,
                fontSize = if (isTv) 30.sp else 26.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.height(if (isTv) 20.dp else 12.dp))
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            itemsIndexed(SECTIONS) { index, section ->
                PrivacyCard(
                    section = section,
                    isTv = isTv,
                    modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
                )
            }
        }
    }
    if (isTv) {
        LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }
    }
}

/** On the TV each card takes focus, so the D-pad scrolls the page. */
@Composable
private fun PrivacyCard(section: PrivacySection, isTv: Boolean, modifier: Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = DavyFlixThemeState.palette.surface,
        border = BorderStroke(
            if (focused) 2.dp else 1.dp,
            if (focused) Color.White else Color.White.copy(alpha = 0.10f),
        ),
        modifier = modifier
            .fillMaxWidth()
            .then(if (isTv) Modifier.focusable(interactionSource = interaction) else Modifier),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(section.title, color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(section.body, color = TextSecondary, fontSize = if (isTv) 16.sp else 15.sp, lineHeight = 22.sp)
        }
    }
}
