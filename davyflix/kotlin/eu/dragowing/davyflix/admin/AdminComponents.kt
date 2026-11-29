package eu.dragowing.davyflix.admin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.dragowing.davyflix.livetv.LiveTvAccent
import eu.dragowing.davyflix.livetv.LiveTvSurface
import eu.dragowing.davyflix.livetv.LiveTvSurfaceHigh
import java.text.DateFormat
import java.util.Date

// Shared building blocks for the admin tabs. Every control is a Material 3
// component that takes D-pad focus; [focusRing] draws a clear white outline on
// the focused one, because the default focus tint is hard to see on a TV.

internal val AdminOk = Color(0xFF3DD68C)
internal val AdminWarn = Color(0xFFF5A524)

@Composable
internal fun Modifier.focusRing(shape: Shape = RoundedCornerShape(12.dp)): Modifier {
    var focused by remember { mutableStateOf(false) }
    return this
        .onFocusChanged { focused = it.isFocused || it.hasFocus }
        .border(BorderStroke(2.dp, if (focused) Color.White else Color.Transparent), shape)
}

@Composable
internal fun AdminCard(
    modifier: Modifier = Modifier,
    border: Color? = null,
    content: @Composable () -> Unit,
) {
    Surface(
        color = LiveTvSurface,
        shape = RoundedCornerShape(12.dp),
        border = border?.let { BorderStroke(1.dp, it) },
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
    }
}

/** A tappable card, for a list row that opens details. */
@Composable
internal fun AdminClickableCard(onClick: () -> Unit, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        onClick = onClick,
        color = LiveTvSurface,
        shape = shape,
        modifier = Modifier.fillMaxWidth().focusRing(shape),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
}

@Composable
internal fun Hint(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = color)
}

@Composable
internal fun AdminButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Button(onClick = onClick, enabled = enabled, shape = shape, modifier = Modifier.focusRing(shape)) { Text(text) }
}

@Composable
internal fun AdminOutlinedButton(text: String, enabled: Boolean = true, destructive: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        modifier = Modifier.focusRing(shape),
        colors = if (destructive) {
            ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
        } else {
            ButtonDefaults.outlinedButtonColors()
        },
    ) { Text(text) }
}

@Composable
internal fun AdminField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    hint: String? = null,
    secret: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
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
        singleLine = singleLine,
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (secret) KeyboardType.Password else keyboard,
            autoCorrectEnabled = false,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** A whole-row toggle, so the D-pad lands on the row and OK flips it. */
@Composable
internal fun SwitchRow(label: String, checked: Boolean, description: String? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .focusRing(shape)
            .clickable(enabled = enabled, role = Role.Switch) { onChange(!checked) }
            .heightIn(min = 52.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            description?.let { Hint(it) }
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = LiveTvAccent, checkedThumbColor = Color(0xFF111217)),
        )
    }
}

data class Choice(val value: String, val label: String)

/** A row showing the current choice; OK opens a list to pick another. */
@Composable
internal fun ChoiceRow(label: String, value: String, choices: List<Choice>, enabled: Boolean = true, description: String? = null, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val options = if (choices.none { it.value == value } && value.isNotEmpty()) choices + Choice(value, value) else choices
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .focusRing(shape)
            .clickable(enabled = enabled, role = Role.Button) { open = true }
            .heightIn(min = 52.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            description?.let { Hint(it) }
        }
        Text(
            options.firstOrNull { it.value == value }?.label ?: "—",
            style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) LiveTvAccent else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp).fillMaxWidth(0.45f),
        )
    }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(label) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    options.forEach { choice ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRing(RoundedCornerShape(8.dp))
                                .selectable(selected = choice.value == value, role = Role.RadioButton) {
                                    open = false
                                    if (choice.value != value) onChange(choice.value)
                                }
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = choice.value == value, onClick = null)
                            Text(choice.label, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text("Sluiten") } },
        )
    }
}

@Composable
internal fun MessageCard(text: String, isError: Boolean) {
    AdminCard(border = if (isError) MaterialTheme.colorScheme.error else AdminOk) {
        Text(text, color = if (isError) MaterialTheme.colorScheme.error else Color.White, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun LoadingBox() {
    Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = LiveTvAccent)
    }
}

@Composable
internal fun BusyIndicator() {
    CircularProgressIndicator(color = LiveTvAccent, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
}

@Composable
internal fun ErrorBox(message: String, onRetry: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MessageCard(message, isError = true)
        AdminOutlinedButton("Opnieuw proberen", onClick = onRetry)
    }
}

@Composable
internal fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    destructive: Boolean = true,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = if (destructive) {
                    ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = Color.White)
                } else {
                    ButtonDefaults.buttonColors()
                },
                modifier = Modifier.focusRing(RoundedCornerShape(50)),
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.focusRing(RoundedCornerShape(50))) { Text("Annuleren") }
        },
    )
}

@Composable
internal fun Pill(text: String, color: Color = LiveTvSurfaceHigh, textColor: Color = Color.White) {
    Surface(color = color, shape = RoundedCornerShape(50)) {
        Text(text, color = textColor, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
    }
}

internal fun formatDateTime(ms: Long?): String =
    ms?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it)) } ?: "—"

internal fun formatDuration(ms: Long): String {
    val seconds = ms / 1000
    return when {
        seconds < 60 -> "${seconds}s"
        seconds < 3600 -> "${seconds / 60}m ${seconds % 60}s"
        else -> "${seconds / 3600}u ${(seconds % 3600) / 60}m"
    }
}

/** Runs [block] and turns any failure into a readable Dutch message. */
internal suspend fun <T> adminAttempt(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

internal fun Throwable.adminMessage(fallback: String = "Dat lukte niet."): String = message?.takeIf { it.isNotBlank() } ?: fallback
