package eu.dragowing.davyflix.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

internal val LibraryTypes = listOf(
    Choice("movies", "Films"),
    Choice("series", "Series"),
    Choice("mixed", "Gemengd"),
    Choice("audiobooks", "Luisterboeken"),
    Choice("ebooks", "E-books"),
    Choice("podcasts", "Podcasts"),
    Choice("manga", "Manga"),
)

private fun typeLabel(type: String) = LibraryTypes.firstOrNull { it.value.equals(type, ignoreCase = true) }?.label ?: type

private fun parsePaths(text: String) = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()

/**
 * Libraries: `/libraries` (list, create), `/libraries/{id}` (edit, delete),
 * `/scan` and `/libraries/{id}/refresh-metadata`.
 */
@Composable
internal fun AdminLibrariesTab() {
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    var libraries by remember { mutableStateOf<List<AdminLibrary>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var creating by remember { mutableStateOf(false) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(reload) {
        error = null
        adminAttempt { AdminApi.libraries() }
            .onSuccess { libraries = it }
            .onFailure { error = it.adminMessage("De bibliotheken laden lukt niet.") }
    }

    val list = libraries
    if (list == null) {
        if (error != null) ErrorBox(error!!) { reload++ } else LoadingBox()
        return
    }

    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        AdminButton(if (creating) "Formulier sluiten" else "Nieuwe bibliotheek") { creating = !creating }
        AdminOutlinedButton("Alles scannen", enabled = !busy && list.any { it.enabled }) {
            busy = true
            scope.launch {
                val enabled = list.filter { it.enabled }
                val failures = enabled.mapNotNull { lib -> adminAttempt { AdminApi.scanLibrary(lib.id) }.exceptionOrNull()?.let { lib.name to it } }
                message = if (failures.isEmpty()) {
                    "Scan gestart voor ${enabled.size} bibliothe(e)k(en)." to false
                } else {
                    failures.joinToString("\n") { (name, e) -> "$name: ${e.adminMessage()}" } to true
                }
                busy = false
            }
        }
        AdminOutlinedButton("Vernieuwen") { reload++ }
        if (busy) BusyIndicator()
    }
    message?.let { (text, isError) -> MessageCard(text, isError) }
    error?.let { MessageCard(it, isError = true) }

    if (creating) {
        NewLibraryForm(onCreated = { name ->
            creating = false
            message = "Bibliotheek $name aangemaakt. De eerste scan is gestart." to false
            reload++
        })
    }

    SectionTitle("${list.size} bibliothe(e)k(en)")
    list.forEach { lib ->
        AdminClickableCard(onClick = { selectedId = lib.id }) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(lib.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Pill(typeLabel(lib.type))
                if (!lib.enabled) Pill("Uitgeschakeld", MaterialTheme.colorScheme.error)
            }
            lib.paths.forEach { Hint(it) }
            Hint("Laatste scan: ${formatDateTime(lib.lastScannedAtMs)}")
            lib.scanWarning?.let { Hint(it, AdminWarn) }
        }
    }

    list.firstOrNull { it.id == selectedId }?.let { lib ->
        LibraryDialog(
            library = lib,
            onDismiss = { selectedId = null },
            onDone = { text, close ->
                if (close) selectedId = null
                message = text to false
                reload++
            },
        )
    }
}

@Composable
private fun NewLibraryForm(onCreated: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("movies") }
    var paths by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AdminCard {
        Text("Nieuwe bibliotheek", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        AdminField("Naam", name, { name = it })
        ChoiceRow("Soort", type, LibraryTypes) { type = it }
        AdminField("Mappen op de server", paths, { paths = it }, hint = "Eén pad per regel, zoals de server ze ziet (bijv. /media/films).", singleLine = false)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            AdminButton("Aanmaken", enabled = !busy) {
                val list = parsePaths(paths)
                error = when {
                    name.isBlank() -> "Vul een naam in."
                    list.isEmpty() -> "Vul minstens één map in."
                    else -> null
                }
                if (error == null) {
                    busy = true
                    scope.launch {
                        adminAttempt { AdminApi.createLibrary(name, type, list) }
                            .onSuccess { onCreated(it.name.ifBlank { name.trim() }) }
                            .onFailure { error = it.adminMessage() }
                        busy = false
                    }
                }
            }
            if (busy) BusyIndicator()
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun LibraryDialog(library: AdminLibrary, onDismiss: () -> Unit, onDone: (String, Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var name by remember(library.id) { mutableStateOf(library.name) }
    var paths by remember(library.id) { mutableStateOf(library.paths.joinToString("\n")) }
    var confirmDelete by remember(library.id) { mutableStateOf(false) }

    fun act(close: Boolean = false, block: suspend () -> String) {
        busy = true
        error = null
        scope.launch {
            adminAttempt { block() }
                .onSuccess { onDone(it, close) }
                .onFailure { error = it.adminMessage() }
            busy = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(library.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Hint("${typeLabel(library.type)} · laatste scan ${formatDateTime(library.lastScannedAtMs)}")
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    AdminOutlinedButton("Nu scannen", enabled = !busy && library.enabled) {
                        act { AdminApi.scanLibrary(library.id); "Scan van ${library.name} gestart." }
                    }
                    AdminOutlinedButton("Metadata verversen (snel)", enabled = !busy && library.enabled) {
                        act { AdminApi.refreshLibraryMetadata(library.id, "quick"); "Snelle metadata-verversing van ${library.name} gestart." }
                    }
                    AdminOutlinedButton("Metadata volledig verversen", enabled = !busy && library.enabled) {
                        act { AdminApi.refreshLibraryMetadata(library.id, "full"); "Volledige metadata-verversing van ${library.name} gestart." }
                    }
                }
                SwitchRow("Bibliotheek ingeschakeld", library.enabled, enabled = !busy) { on ->
                    act { AdminApi.updateLibrary(library.id, enabled = on); if (on) "${library.name} ingeschakeld." else "${library.name} uitgeschakeld." }
                }
                SectionTitle("Bewerken")
                AdminField("Naam", name, { name = it })
                AdminField("Mappen", paths, { paths = it }, hint = "Eén pad per regel. Gewijzigde mappen starten een nieuwe scan.", singleLine = false)
                AdminButton("Wijzigingen opslaan", enabled = !busy) {
                    val list = parsePaths(paths)
                    when {
                        name.isBlank() -> error = "Vul een naam in."
                        list.isEmpty() -> error = "Vul minstens één map in."
                        else -> act {
                            AdminApi.updateLibrary(
                                library.id,
                                name = name.takeIf { it.trim() != library.name },
                                paths = list.takeIf { it != library.paths },
                            )
                            "${name.trim()} opgeslagen."
                        }
                    }
                }
                if (!confirmDelete) {
                    AdminOutlinedButton("Bibliotheek verwijderen", enabled = !busy, destructive = true) { confirmDelete = true }
                } else {
                    Text(
                        "De bibliotheek en al haar items verdwijnen uit DavyFlix, met kijkvoortgang en metadata. De bestanden op schijf blijven staan.",
                        color = MaterialTheme.colorScheme.error,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AdminOutlinedButton("Definitief verwijderen", enabled = !busy, destructive = true) {
                            act(close = true) { AdminApi.deleteLibrary(library.id); "${library.name} wordt verwijderd." }
                        }
                        AdminOutlinedButton("Annuleren") { confirmDelete = false }
                    }
                }
                if (busy) BusyIndicator()
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, modifier = Modifier.focusRing()) { Text("Sluiten") } },
    )
}
