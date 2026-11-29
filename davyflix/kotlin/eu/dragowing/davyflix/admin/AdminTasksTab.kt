package eu.dragowing.davyflix.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import eu.dragowing.davyflix.livetv.LiveTvAccent
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val CategoryLabels = mapOf("library" to "Bibliotheek", "metadata" to "Metadata", "system" to "Systeem")

/**
 * The server's scheduled tasks (scans, metadata and cache refreshes, cleanup):
 * `/admin/tasks`, `/admin/tasks/{key}/run` and `/admin/tasks/{key}/cancel`.
 * Refreshes every few seconds while a task runs.
 */
@Composable
internal fun AdminTasksTab() {
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    var tasks by remember { mutableStateOf<List<AdminTask>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var busyKey by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(reload) {
        while (true) {
            adminAttempt { AdminApi.tasks() }
                .onSuccess {
                    tasks = it
                    error = null
                }
                .onFailure { error = it.adminMessage("De taken laden lukt niet.") }
            if (tasks?.any { it.isRunning } != true) break
            delay(3_000)
        }
    }

    val list = tasks
    if (list == null) {
        if (error != null) ErrorBox(error!!) { reload++ } else LoadingBox()
        return
    }

    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        AdminOutlinedButton("Vernieuwen") { reload++ }
        Hint("Start een taak om bibliotheken, metadata of caches direct te verversen.")
    }
    message?.let { (text, isError) -> MessageCard(text, isError) }
    error?.let { MessageCard(it, isError = true) }

    list.groupBy { it.category }.toSortedMap(compareBy<String> { listOf("library", "metadata", "system").indexOf(it).let { i -> if (i < 0) 99 else i } })
        .forEach { (category, items) ->
            SectionTitle(CategoryLabels[category] ?: category.replaceFirstChar { it.uppercase() })
            items.forEach { task ->
                AdminCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(task.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        when (task.state) {
                            "running" -> Pill("Bezig")
                            "cancelling" -> Pill("Stopt…", AdminWarn)
                            else -> Unit
                        }
                    }
                    if (task.description.isNotBlank()) Hint(task.description)
                    if (task.isRunning) {
                        LinearProgressIndicator(
                            progress = { (task.progress / 100.0).toFloat().coerceIn(0f, 1f) },
                            color = LiveTvAccent,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    task.lastExecution?.let { e ->
                        val (label, color) = when (e.status) {
                            "completed" -> "geslaagd" to AdminOk
                            "failed" -> "mislukt" to MaterialTheme.colorScheme.error
                            "cancelled" -> "gestopt" to AdminWarn
                            else -> e.status to MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Hint("Laatst: ${formatDateTime(e.completedAtMs ?: e.startedAtMs)} · $label · ${formatDuration(e.durationMs)}", color)
                        e.error?.let { Hint(it, MaterialTheme.colorScheme.error) }
                    }
                    task.nextRunAtMs?.let { Hint("Volgende keer: ${formatDateTime(it)}") }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (task.isRunning) {
                            AdminOutlinedButton("Stoppen", enabled = busyKey == null && task.state == "running", destructive = true) {
                                busyKey = task.key
                                scope.launch {
                                    adminAttempt { AdminApi.cancelTask(task.key) }
                                        .onSuccess { message = "${task.name} wordt gestopt." to false }
                                        .onFailure { message = it.adminMessage() to true }
                                    busyKey = null
                                    reload++
                                }
                            }
                        } else {
                            AdminButton("Nu uitvoeren", enabled = busyKey == null) {
                                busyKey = task.key
                                scope.launch {
                                    adminAttempt { AdminApi.runTask(task.key) }
                                        .onSuccess { message = "${task.name} is gestart." to false }
                                        .onFailure { message = it.adminMessage() to true }
                                    busyKey = null
                                    reload++
                                }
                            }
                        }
                        if (busyKey == task.key) BusyIndicator()
                    }
                }
            }
        }
}
