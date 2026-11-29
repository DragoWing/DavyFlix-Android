package eu.dragowing.davyflix.livetv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * The active profile's IPTV source: Xtream Codes (server, username, password)
 * or an M3U playlist, each with an optional XMLTV guide address. Test, save
 * and remove go through `/api/v2/iptv/source`. The server never returns the
 * password or the playlist address, so an empty field keeps the stored value.
 */
class IptvSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val isTv = LiveTv.isTv(this)
        setContent {
            LiveTvTheme {
                Surface(color = LiveTvBackground, modifier = Modifier.fillMaxSize()) {
                    IptvSettingsScreen(isTv = isTv, onBack = { finish() })
                }
            }
        }
    }
}

private sealed class Outcome {
    data class Tested(val result: IptvTestResult) : Outcome()
    data class Message(val text: String, val isError: Boolean) : Outcome()
}

@Composable
private fun IptvSettingsScreen(isTv: Boolean, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var source by remember { mutableStateOf<IptvSource?>(null) }
    var outcome by remember { mutableStateOf<Outcome?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    var kind by rememberSaveable { mutableStateOf(IptvApi.KIND_XTREAM) }
    var serverUrl by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var m3uUrl by rememberSaveable { mutableStateOf("") }
    var xmltvUrl by rememberSaveable { mutableStateOf("") }
    var clearXmltv by rememberSaveable { mutableStateOf(false) }
    var loadedOnce by rememberSaveable { mutableStateOf(false) }

    fun applySource(s: IptvSource) {
        source = s
        if (s.configured) {
            kind = s.kind ?: IptvApi.KIND_XTREAM
            serverUrl = s.serverUrl.orEmpty()
            username = s.username.orEmpty()
        }
        password = ""
        m3uUrl = ""
        xmltvUrl = ""
        clearXmltv = false
    }

    LaunchedEffect(Unit) {
        try {
            val s = IptvApi.source()
            if (loadedOnce) source = s else applySource(s)
            loadedOnce = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            outcome = Outcome.Message(e.message ?: "De instellingen laden lukt niet.", isError = true)
        }
        loading = false
    }

    val stored = source
    fun currentUpdate(): IptvSourceUpdate = IptvSourceUpdate(
        kind = kind,
        serverUrl = serverUrl,
        username = username,
        password = password.takeIf { it.isNotEmpty() },
        m3uUrl = m3uUrl.trim().takeIf { it.isNotEmpty() },
        xmltvUrl = when {
            xmltvUrl.isNotBlank() -> xmltvUrl.trim()
            clearXmltv -> ""
            else -> null
        },
    )

    fun validate(): String? {
        val sameKind = stored?.configured == true && stored.kind == kind
        return when (kind) {
            IptvApi.KIND_XTREAM -> when {
                serverUrl.isBlank() -> "Vul het serveradres van je Xtream Codes-provider in."
                username.isBlank() -> "Vul je gebruikersnaam in."
                password.isEmpty() && !(sameKind && stored?.hasPassword == true) -> "Vul je wachtwoord in."
                else -> null
            }
            else -> when {
                m3uUrl.isBlank() && !(sameKind && stored?.hasM3uUrl == true) -> "Vul het adres van je M3U-playlist in."
                else -> null
            }
        }
    }

    fun launchAction(action: suspend () -> Outcome) {
        if (busy) return
        busy = true
        outcome = null
        scope.launch {
            outcome = try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Outcome.Message(e.message ?: "Er ging iets mis.", isError = true)
            }
            busy = false
        }
    }

    val sidePadding = if (isTv) 64.dp else 16.dp
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = sidePadding, vertical = if (isTv) 32.dp else 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Terug")
            }
            Text(
                text = LiveTv.SETTINGS_LABEL,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
        }

        if (loading) {
            Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = LiveTvAccent)
            }
            return@Column
        }

        Column(
            modifier = Modifier.widthIn(max = 720.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            StatusCard(stored)

            Text("Soort bron", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KindChip("Xtream Codes", kind == IptvApi.KIND_XTREAM) { kind = IptvApi.KIND_XTREAM }
                KindChip("M3U-playlist", kind == IptvApi.KIND_M3U) { kind = IptvApi.KIND_M3U }
            }

            val sameKind = stored?.configured == true && stored.kind == kind
            if (kind == IptvApi.KIND_XTREAM) {
                Field("Serveradres", serverUrl, { serverUrl = it }, hint = "http://provider.example:8080", keyboard = KeyboardType.Uri)
                Field("Gebruikersnaam", username, { username = it })
                Field(
                    label = "Wachtwoord",
                    value = password,
                    onChange = { password = it },
                    hint = if (sameKind && stored?.hasPassword == true) "Opgeslagen. Leeg laten om te behouden." else null,
                    secret = true,
                )
            } else {
                Field(
                    label = "M3U-playlistadres",
                    value = m3uUrl,
                    onChange = { m3uUrl = it },
                    hint = if (sameKind && stored?.hasM3uUrl == true) {
                        "Opgeslagen (${stored.m3uHost ?: "verborgen"}). Leeg laten om te behouden."
                    } else {
                        "https://…/get.php?type=m3u_plus"
                    },
                    keyboard = KeyboardType.Uri,
                )
            }
            Field(
                label = "EPG-adres (XMLTV, optioneel)",
                value = xmltvUrl,
                onChange = {
                    xmltvUrl = it
                    if (it.isNotEmpty()) clearXmltv = false
                },
                hint = when {
                    clearXmltv -> "Wordt gewist bij opslaan; de gids van de provider wordt gebruikt."
                    stored?.hasXmltvUrl == true -> "Opgeslagen (${stored.xmltvHost ?: "verborgen"}). Leeg laten om te behouden."
                    else -> "Leeg: de gids van de provider zelf"
                },
                keyboard = KeyboardType.Uri,
            )
            if (stored?.hasXmltvUrl == true && xmltvUrl.isEmpty() && !clearXmltv) {
                TextButton(onClick = { clearXmltv = true }) { Text("Opgeslagen EPG-adres wissen") }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        val problem = validate()
                        if (problem != null) {
                            outcome = Outcome.Message(problem, isError = true)
                        } else {
                            launchAction { Outcome.Tested(IptvApi.testSource(currentUpdate())) }
                        }
                    },
                ) { Text("Testen") }
                Button(
                    enabled = !busy,
                    onClick = {
                        val problem = validate()
                        if (problem != null) {
                            outcome = Outcome.Message(problem, isError = true)
                        } else {
                            launchAction {
                                val saved = IptvApi.saveSource(currentUpdate())
                                applySource(saved)
                                LiveTvSession.clear()
                                Outcome.Message("Opgeslagen. Je zenders staan nu onder Live TV.", isError = false)
                            }
                        }
                    },
                ) { Text("Opslaan") }
                if (busy) CircularProgressIndicator(color = LiveTvAccent, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
            }

            when (val o = outcome) {
                is Outcome.Tested -> TestResultCard(o.result)
                is Outcome.Message -> MessageCard(o.text, o.isError)
                null -> Unit
            }

            if (stored?.configured == true) {
                TextButton(
                    enabled = !busy,
                    onClick = { confirmDelete = true },
                ) { Text("IPTV-bron verwijderen", color = MaterialTheme.colorScheme.error) }
            }
            Text(
                text = "Deze bron hoort bij het actieve profiel. Je gegevens worden versleuteld op je " +
                    "DavyFlix-server bewaard; wachtwoord en playlistadres komen nooit terug naar de app.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("IPTV-bron verwijderen?") },
            text = { Text("De zenders en inloggegevens van dit profiel worden van de server gewist.") },
            confirmButton = {
                Button(onClick = {
                    confirmDelete = false
                    launchAction {
                        IptvApi.deleteSource()
                        LiveTvSession.clear()
                        applySource(IptvApi.source())
                        kind = IptvApi.KIND_XTREAM
                        serverUrl = ""
                        username = ""
                        Outcome.Message("IPTV-bron verwijderd.", isError = false)
                    }
                }) { Text("Verwijderen") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Annuleren") }
            },
        )
    }
}

@Composable
private fun StatusCard(source: IptvSource?) {
    val text = when {
        source == null -> "Status onbekend."
        !source.configured -> "Nog geen IPTV-bron ingesteld voor dit profiel."
        source.kind == IptvApi.KIND_M3U ->
            "Ingesteld: M3U-playlist" + (source.m3uHost?.let { " van $it" } ?: "") +
                (source.xmltvHost?.let { ", EPG van $it" } ?: "") + "."
        else ->
            "Ingesteld: Xtream Codes" + (source.serverUrl?.let { " op $it" } ?: "") +
                (source.username?.let { " als $it" } ?: "") + "."
    }
    val updated = source?.updatedAtMs?.let {
        " Laatst gewijzigd " + java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
            .format(java.util.Date(it)) + "."
    }.orEmpty()
    Surface(
        color = LiveTvSurface,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(text + updated, modifier = Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun KindChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = LiveTvAccent,
            selectedLabelColor = Color(0xFF111217),
        ),
    )
}

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    hint: String? = null,
    secret: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Text,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        supportingText = if (hint != null) {
            { Text(hint) }
        } else {
            null
        },
        singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (secret) KeyboardType.Password else keyboard,
            autoCorrectEnabled = false,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun TestResultCard(result: IptvTestResult) {
    Surface(
        color = LiveTvSurface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (result.ok) Color(0xFF3DD68C) else MaterialTheme.colorScheme.error),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = if (result.ok) "Test gelukt" else "Test mislukt",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (result.ok) Color(0xFF3DD68C) else MaterialTheme.colorScheme.error,
            )
            if (result.message.isNotBlank()) Text(result.message, style = MaterialTheme.typography.bodyMedium)
            if (result.ok) {
                Text("${result.channelCount} live zenders in ${result.categoryCount} categorieën", style = MaterialTheme.typography.bodySmall)
                Text(if (result.hasGuide) "Programmagids beschikbaar" else "Geen programmagids gevonden", style = MaterialTheme.typography.bodySmall)
            }
            result.accountStatus?.takeIf { it.isNotBlank() }?.let {
                Text("Abonnement: $it", style = MaterialTheme.typography.bodySmall)
            }
            result.expiresAtMs?.let {
                Text(
                    "Verloopt op " + java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG).format(java.util.Date(it)),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (result.maxConnections > 0) {
                Text("Verbindingen: ${result.activeConnections} van ${result.maxConnections} in gebruik", style = MaterialTheme.typography.bodySmall)
            }
            if (result.ok) {
                Text("Nog niet opgeslagen: druk op Opslaan om deze bron te gebruiken.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun MessageCard(text: String, isError: Boolean) {
    Surface(
        color = LiveTvSurface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (isError) MaterialTheme.colorScheme.error else Color(0xFF3DD68C)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(14.dp),
            color = if (isError) MaterialTheme.colorScheme.error else Color.White,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
