package eu.dragowing.davyflix.admin

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import eu.dragowing.davyflix.livetv.LiveTv
import eu.dragowing.davyflix.livetv.LiveTvAccent
import eu.dragowing.davyflix.livetv.LiveTvBackground
import eu.dragowing.davyflix.livetv.LiveTvTheme

/**
 * Serverbeheer: manage the DavyFlix server from the phone or the TV without a
 * browser. One activity with a row of tabs; each tab is its own file
 * (Admin*Tab.kt) and talks to the server's admin API through [AdminApi].
 */
class AdminActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val isTv = LiveTv.isTv(this)
        setContent {
            LiveTvTheme {
                Surface(color = LiveTvBackground, modifier = Modifier.fillMaxSize()) {
                    AdminScreen(isTv = isTv, onBack = { finish() })
                }
            }
        }
    }
}

internal enum class AdminTab(val label: String) {
    Status("Status"),
    Users("Gebruikers"),
    Libraries("Bibliotheken"),
    Addons("Addons"),
    Quality("Kwaliteit"),
    General("Algemeen"),
    Tasks("Taken"),
}

@Composable
private fun AdminScreen(isTv: Boolean, onBack: () -> Unit) {
    var tabName by rememberSaveable { mutableStateOfTab() }
    val tab = AdminTab.entries.firstOrNull { it.name == tabName } ?: AdminTab.Status
    val firstTabFocus = remember { FocusRequester() }
    val horizontal = if (isTv) 48.dp else 16.dp

    LaunchedEffect(Unit) {
        if (isTv) runCatching { firstTabFocus.requestFocus() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(top = if (isTv) 24.dp else 8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = horizontal - 8.dp),
        ) {
            if (!isTv) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Terug")
                }
            }
            Text(
                text = "Serverbeheer",
                style = if (isTv) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = horizontal, vertical = 12.dp),
        ) {
            AdminTab.entries.forEachIndexed { index, entry ->
                val shape = RoundedCornerShape(8.dp)
                FilterChip(
                    selected = entry == tab,
                    onClick = { tabName = entry.name },
                    label = { Text(entry.label) },
                    shape = shape,
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = LiveTvAccent,
                        selectedLabelColor = Color(0xFF111217),
                    ),
                    modifier = Modifier
                        .focusRing(shape)
                        .then(if (index == 0) Modifier.focusRequester(firstTabFocus) else Modifier),
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = horizontal)
                .padding(bottom = 32.dp),
        ) {
            Column(
                modifier = Modifier.widthIn(max = 900.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (tab) {
                    AdminTab.Status -> AdminStatusTab()
                    AdminTab.Users -> AdminUsersTab()
                    AdminTab.Libraries -> AdminLibrariesTab()
                    AdminTab.Addons -> AdminAddonsTab()
                    AdminTab.Quality -> AdminQualityTab()
                    AdminTab.General -> AdminGeneralTab()
                    AdminTab.Tasks -> AdminTasksTab()
                }
            }
        }
    }
}

private fun mutableStateOfTab() = androidx.compose.runtime.mutableStateOf(AdminTab.Status.name)
