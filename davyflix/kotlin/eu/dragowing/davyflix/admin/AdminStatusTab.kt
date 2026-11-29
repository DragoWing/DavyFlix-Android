package eu.dragowing.davyflix.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Server health, build and restart: `/admin/server/status`, `/admin/system/build`, `/admin/server/restart`. */
@Composable
internal fun AdminStatusTab() {
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<ServerStatus?>(null) }
    var build by remember { mutableStateOf<BuildInfo?>(null) }
    var message by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var confirmRestart by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(reload) {
        loading = status == null
        error = null
        adminAttempt { AdminApi.serverStatus() }
            .onSuccess { status = it }
            .onFailure { error = it.adminMessage("De serverstatus laden lukt niet.") }
        adminAttempt { AdminApi.buildInfo() }.onSuccess { build = it }
        loading = false
    }

    if (loading) {
        LoadingBox()
        return
    }
    val s = status
    if (s == null) {
        ErrorBox(error ?: "De serverstatus laden lukt niet.") { reload++ }
        return
    }

    AdminCard {
        Text("Server", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        build?.takeIf { it.available }?.let { b ->
            Text("Build ${b.display.ifBlank { b.buildNumber.toString() }}", style = MaterialTheme.typography.bodyMedium)
            b.builtAtMs?.let { Hint("Gebouwd op ${formatDateTime(it)}") }
        }
        Text("Draait sinds ${formatDateTime(s.startedAtMs)}", style = MaterialTheme.typography.bodyMedium)
        if (s.restartRequested) {
            Text("Herstart aangevraagd. De server start zo opnieuw.", color = AdminWarn)
        } else if (s.restartRequired) {
            Text("Herstart nodig om gewijzigde instellingen toe te passen.", color = AdminWarn)
            s.restartRequiredReasons.forEach { Hint("• $it") }
        }
    }

    AdminCard {
        Text("Gezondheid", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        HealthLine("Database (PostgreSQL)", s.postgres)
        HealthLine("Cache (Redis)", s.redis)
        Text(
            "Laatste 24 uur: ${s.errors24h} fouten, ${s.warnings24h} waarschuwingen",
            style = MaterialTheme.typography.bodyMedium,
            color = if (s.errors24h > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
    }

    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        AdminOutlinedButton("Vernieuwen", enabled = !busy) { reload++ }
        AdminOutlinedButton("Server herstarten", enabled = !busy && !s.restartRequested, destructive = true) { confirmRestart = true }
        if (busy) BusyIndicator()
    }
    message?.let { (text, isError) -> MessageCard(text, isError) }

    if (confirmRestart) {
        ConfirmDialog(
            title = "Server herstarten?",
            text = "Wie nu kijkt krijgt een melding en de afspeelsessies stoppen even. De server komt vanzelf terug als hij onder Docker of een andere supervisor draait.",
            confirmLabel = "Herstarten",
            onConfirm = {
                confirmRestart = false
                busy = true
                scope.launch {
                    adminAttempt { AdminApi.restartServer() }
                        .onSuccess { r ->
                            message = (
                                if (r.status == "already_requested") "Er was al een herstart aangevraagd." else
                                    "Herstart aangevraagd. ${r.notifiedSessions} sessie(s) kregen een melding."
                                ) to false
                            reload++
                        }
                        .onFailure { message = it.adminMessage() to true }
                    busy = false
                }
            },
            onDismiss = { confirmRestart = false },
        )
    }
}

@Composable
private fun HealthLine(label: String, component: HealthComponent?) {
    val (text, color) = when {
        component == null || !component.configured -> "niet ingesteld" to MaterialTheme.colorScheme.onSurfaceVariant
        component.ok == true -> ("in orde" + (component.latencyMs?.let { " (${"%.0f".format(it)} ms)" } ?: "")) to AdminOk
        component.ok == false -> "niet bereikbaar" to MaterialTheme.colorScheme.error
        else -> "onbekend" to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("$label:", style = MaterialTheme.typography.bodyMedium)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
    }
}
