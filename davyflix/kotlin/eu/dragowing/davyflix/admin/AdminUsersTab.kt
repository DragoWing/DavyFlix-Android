package eu.dragowing.davyflix.admin

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import eu.dragowing.davyflix.livetv.LiveTvAccent
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Accounts on the server: `/admin/users` (list, create), `/admin/users/{id}`
 * (role, enabled, password, delete) and `/admin/users/{id}/password-reset`.
 */
@Composable
internal fun AdminUsersTab() {
    var reload by remember { mutableIntStateOf(0) }
    var users by remember { mutableStateOf<List<AdminUser>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var creating by remember { mutableStateOf(false) }
    var selectedId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(reload) {
        error = null
        adminAttempt { AdminApi.users() }
            .onSuccess { users = it }
            .onFailure { error = it.adminMessage("De gebruikers laden lukt niet.") }
    }
    // Live online and browsing status, every 5 seconds while this tab is open.
    var presence by remember { mutableStateOf<Map<String, List<AdminPresence>>>(emptyMap()) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            adminAttempt { AdminApi.presence() }.onSuccess { list ->
                presence = list.groupBy { it.userId }.mapValues { (_, devices) ->
                    devices.sortedWith(compareByDescending<AdminPresence> { it.online }.thenByDescending { it.lastSeenMs ?: 0L })
                }
            }
            nowMs = System.currentTimeMillis()
            delay(5_000)
        }
    }

    val list = users
    if (list == null) {
        if (error != null) ErrorBox(error!!) { reload++ } else LoadingBox()
        return
    }

    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        AdminButton(if (creating) "Formulier sluiten" else "Nieuwe gebruiker") { creating = !creating }
        AdminOutlinedButton("Vernieuwen") { reload++ }
    }
    message?.let { (text, isError) -> MessageCard(text, isError) }
    error?.let { MessageCard(it, isError = true) }

    if (creating) {
        NewUserForm(
            onCreated = { name ->
                creating = false
                message = "Gebruiker $name aangemaakt, met een standaardprofiel." to false
                reload++
            },
        )
    }

    val onlineCount = list.count { user -> presence[user.id].orEmpty().any { it.online } }
    SectionTitle("${list.size} gebruiker(s) · $onlineCount online")
    list.sortedByDescending { user -> presence[user.id].orEmpty().any { it.online } }.forEach { user ->
        AdminClickableCard(onClick = { selectedId = user.id }) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(user.username, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (user.isOwner) Pill("Eigenaar", LiveTvAccent, androidx.compose.ui.graphics.Color(0xFF111217))
                if (user.isAdmin) Pill("Admin")
                if (!user.enabled) Pill("Uitgeschakeld", MaterialTheme.colorScheme.error)
            }
            if (user.email.isNotBlank()) Hint(user.email)
            PresenceLines(presence[user.id].orEmpty(), user.lastActiveAtMs, nowMs)
        }
    }

    val selected = list.firstOrNull { it.id == selectedId }
    if (selected != null) {
        UserDialog(
            user = selected,
            onDismiss = { selectedId = null },
            onChanged = { text ->
                message = text to false
                reload++
            },
            onDeleted = { text ->
                selectedId = null
                message = text to false
                reload++
            },
        )
    }
}

@Composable
private fun NewUserForm(onCreated: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var username by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var admin by remember { mutableStateOf(false) }
    var requireChange by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AdminCard {
        Text("Nieuwe gebruiker", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        AdminField("Gebruikersnaam", username, { username = it })
        AdminField("E-mailadres", email, { email = it }, keyboard = KeyboardType.Email)
        AdminField("Wachtwoord", password, { password = it }, secret = true, hint = "Minstens 8 tekens.")
        SwitchRow("Beheerder (admin)", admin, "Mag de server beheren, ook via dit scherm.") { admin = it }
        SwitchRow("Wachtwoord wijzigen bij eerste aanmelding", requireChange) { requireChange = it }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            AdminButton("Aanmaken", enabled = !busy) {
                error = when {
                    username.isBlank() -> "Vul een gebruikersnaam in."
                    !email.contains('@') -> "Vul een geldig e-mailadres in."
                    password.length < 8 -> "Het wachtwoord moet minstens 8 tekens hebben."
                    else -> null
                }
                if (error == null) {
                    busy = true
                    scope.launch {
                        adminAttempt { AdminApi.createUser(NewAdminUser(username, email, password, admin, requireChange)) }
                            .onSuccess { onCreated(username.trim()) }
                            .onFailure { error = it.adminMessage() }
                        busy = false
                    }
                }
            }
            if (busy) BusyIndicator()
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
    }
}

private enum class UserAction { None, Password, Delete }

@Composable
private fun UserDialog(
    user: AdminUser,
    onDismiss: () -> Unit,
    onChanged: (String) -> Unit,
    onDeleted: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var resetLink by remember(user.id) { mutableStateOf<PasswordResetResult?>(null) }
    var action by remember(user.id) { mutableStateOf(UserAction.None) }
    var newPassword by remember(user.id) { mutableStateOf("") }
    var requireChange by remember(user.id) { mutableStateOf(true) }

    fun act(block: suspend () -> String) {
        busy = true
        error = null
        scope.launch {
            adminAttempt { block() }
                .onSuccess(onChanged)
                .onFailure { error = it.adminMessage() }
            busy = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(user.username) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (user.email.isNotBlank()) Hint(user.email)
                Hint("Aangemaakt: ${formatDateTime(user.createdAtMs)}")
                if (user.passwordChangeRequired) Hint("Moet het wachtwoord wijzigen bij de volgende aanmelding.", AdminWarn)
                if (user.isOwner) Hint("Dit is de eigenaar van de server. Rol en account kun je hier niet wijzigen of verwijderen.")

                SwitchRow("Beheerder (admin)", user.isAdmin, enabled = !busy && !user.isOwner) { admin ->
                    act {
                        AdminApi.setRole(user.id, admin)
                        if (admin) "${user.username} is nu beheerder." else "${user.username} is geen beheerder meer."
                    }
                }
                SwitchRow("Account ingeschakeld", user.enabled, "Uitgeschakeld kan niemand zich met dit account aanmelden.", enabled = !busy && !user.isOwner) { on ->
                    act {
                        AdminApi.setEnabled(user.id, on)
                        if (on) "${user.username} is ingeschakeld." else "${user.username} is uitgeschakeld."
                    }
                }

                when (action) {
                    UserAction.Password -> {
                        AdminField("Nieuw wachtwoord", newPassword, { newPassword = it }, secret = true, hint = "Minstens 8 tekens.")
                        SwitchRow("Wijzigen bij volgende aanmelding", requireChange) { requireChange = it }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AdminButton("Wachtwoord opslaan", enabled = !busy) {
                                if (newPassword.length < 8) {
                                    error = "Het wachtwoord moet minstens 8 tekens hebben."
                                } else {
                                    act {
                                        AdminApi.setPassword(user.id, newPassword, requireChange)
                                        action = UserAction.None
                                        newPassword = ""
                                        "Nieuw wachtwoord ingesteld voor ${user.username}."
                                    }
                                }
                            }
                            AdminOutlinedButton("Annuleren") { action = UserAction.None }
                        }
                    }
                    UserAction.Delete -> {
                        Text(
                            "Weet je zeker dat je ${user.username} wilt verwijderen? Profielen, kijkgeschiedenis en instellingen van dit account verdwijnen. Dit kan niet ongedaan worden gemaakt.",
                            color = MaterialTheme.colorScheme.error,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AdminOutlinedButton("Definitief verwijderen", enabled = !busy, destructive = true) {
                                busy = true
                                error = null
                                scope.launch {
                                    adminAttempt { AdminApi.deleteUser(user.id) }
                                        .onSuccess { onDeleted("${user.username} is verwijderd.") }
                                        .onFailure { error = it.adminMessage() }
                                    busy = false
                                }
                            }
                            AdminOutlinedButton("Annuleren") { action = UserAction.None }
                        }
                    }
                    UserAction.None -> {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            AdminOutlinedButton("Nieuw wachtwoord instellen", enabled = !busy) { action = UserAction.Password }
                            AdminOutlinedButton("Resetlink maken", enabled = !busy) {
                                busy = true
                                error = null
                                scope.launch {
                                    adminAttempt { AdminApi.passwordReset(user.id, "link") }
                                        .onSuccess { resetLink = it }
                                        .onFailure { error = it.adminMessage() }
                                    busy = false
                                }
                            }
                            if (user.email.isNotBlank()) {
                                AdminOutlinedButton("Resetlink e-mailen", enabled = !busy) {
                                    busy = true
                                    error = null
                                    scope.launch {
                                        adminAttempt { AdminApi.passwordReset(user.id, "email") }
                                            .onSuccess {
                                                resetLink = null
                                                onChanged(
                                                    if (it.deliveryStatus == "sent") "Resetlink gemaild naar ${user.email}."
                                                    else "De server kon niet bevestigen dat de mail is verstuurd. Controleer de e-mailinstellingen.",
                                                )
                                            }
                                            .onFailure { error = it.adminMessage() }
                                        busy = false
                                    }
                                }
                            }
                            if (!user.isOwner) {
                                AdminOutlinedButton("Gebruiker verwijderen", enabled = !busy, destructive = true) { action = UserAction.Delete }
                            }
                        }
                    }
                }

                resetLink?.let { r ->
                    AdminCard(border = AdminOk) {
                        Text("Resetlink", fontWeight = FontWeight.Bold)
                        r.resetUrl?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        r.expiresAtMs?.let { Hint("Geldig tot ${formatDateTime(it)}") }
                        r.resetUrl?.let { url ->
                            AdminOutlinedButton("Kopiëren") { copy(context, url) }
                        }
                    }
                }
                if (busy) BusyIndicator()
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, modifier = Modifier.focusRing()) { Text("Sluiten") } },
    )
}

private fun copy(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("DavyFlix resetlink", text))
    android.widget.Toast.makeText(context, "Gekopieerd", android.widget.Toast.LENGTH_SHORT).show()
}

/** A green dot with what each online device shows, or "Laatst gezien … geleden". */
@Composable
private fun PresenceLines(devices: List<AdminPresence>, lastActiveAtMs: Long?, nowMs: Long) {
    val online = devices.filter { it.online }
    if (online.isNotEmpty()) {
        online.forEach { device ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                PresenceDot(true)
                Text("Online", color = PresenceGreen, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                Hint(device.deviceLine)
            }
            Text(device.label.ifBlank { "In de app" }, style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    val lastSeen = listOfNotNull(devices.firstOrNull()?.lastSeenMs, lastActiveAtMs).maxOrNull()
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        PresenceDot(false)
        Hint(lastSeen?.let { "Laatst gezien ${dutchAgo(it, nowMs)}" } ?: "Nog niet gezien")
    }
    devices.firstOrNull()?.let { Hint(it.deviceLine) }
}

private val PresenceGreen = androidx.compose.ui.graphics.Color(0xFF10B981)

@Composable
private fun PresenceDot(online: Boolean) {
    androidx.compose.foundation.layout.Box(
        Modifier
            .size(10.dp)
            .background(if (online) PresenceGreen else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f), CircleShape),
    )
}

private fun dutchAgo(atMs: Long, nowMs: Long): String {
    val seconds = ((nowMs - atMs) / 1000).coerceAtLeast(0)
    val minutes = seconds / 60
    val hours = minutes / 60
    val days = hours / 24
    return when {
        seconds < 60 -> "zojuist"
        minutes < 60 -> "$minutes min geleden"
        hours < 24 -> "$hours uur geleden"
        days == 1L -> "1 dag geleden"
        else -> "$days dagen geleden"
    }
}
