package eu.dragowing.davyflix.tips

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.siloserver.silo.android.ui.components.MediaActionRow

/** "Tip sturen" in a card's or a title page's menu. */
@Composable
internal fun TipActionRow(itemId: String, type: String?, title: String, dismiss: () -> Unit) {
    if (itemId.isBlank() || !Tips.canTip(type)) return
    MediaActionRow(
        text = tipTexts().action,
        icon = Icons.Outlined.Lightbulb,
        onClick = {
            dismiss()
            Tips.target = Tips.Target(itemId, title)
        },
    )
}

/** Shows the dialog of [Tips.target] over any screen. */
@Composable
internal fun TipDialogHost() {
    val target = Tips.target ?: return
    val texts = tipTexts()
    val context = LocalContext.current
    var recipients by remember(target) { mutableStateOf<List<TipRecipient>?>(null) }
    var failed by remember(target) { mutableStateOf(false) }
    var attempt by remember(target) { mutableIntStateOf(0) }
    var chosen by remember(target) { mutableStateOf(emptySet<String>()) }
    var message by remember(target) { mutableStateOf("") }
    LaunchedEffect(target, attempt) {
        failed = false
        try {
            recipients = TipsApi.recipients()
        } catch (_: TipsException) {
            failed = true
        }
    }
    val close = { Tips.target = null }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(texts.title(target.title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(texts.description, style = MaterialTheme.typography.bodyMedium)
                val list = recipients
                when {
                    failed -> {
                        Text(texts.failed)
                        TextButton(onClick = { attempt++ }) { Text(texts.retry) }
                    }
                    list == null -> Text(texts.loading)
                    list.isEmpty() -> Text(texts.nobody)
                    else -> {
                        val (household, others) = list.partition { it.household }
                        val row: @Composable (TipRecipient) -> Unit = { recipient ->
                            RecipientRow(
                                name = recipient.name,
                                checked = recipient.key in chosen,
                                enabled = recipient.key in chosen || chosen.size < Tips.MAX_RECIPIENTS,
                                onChange = { on -> chosen = if (on) chosen + recipient.key else chosen - recipient.key },
                            )
                        }
                        household.forEach { row(it) }
                        if (household.isNotEmpty() && others.isNotEmpty()) {
                            Text(texts.otherAccounts, style = MaterialTheme.typography.labelMedium)
                        }
                        others.forEach { row(it) }
                        OutlinedTextField(
                            value = message,
                            onValueChange = { message = it.take(Tips.MAX_MESSAGE) },
                            label = { Text(texts.message) },
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = chosen.isNotEmpty(),
                onClick = {
                    Tips.send(context, target, recipients.orEmpty().filter { it.key in chosen }, message)
                    close()
                },
            ) { Text(texts.send) }
        },
        dismissButton = { TextButton(onClick = close) { Text(texts.cancel) } },
    )
}

@Composable
private fun RecipientRow(name: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Text(name)
    }
}

/** On a title page: who recommended it to this profile, and why. */
@Composable
internal fun ReceivedTips(itemId: String, modifier: Modifier = Modifier) {
    var tips by remember(itemId) { mutableStateOf(emptyList<ReceivedTip>()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(itemId) {
        // Best effort: without an answer the page is as it always was.
        tips = try {
            TipsApi.received(itemId)
        } catch (_: TipsException) {
            emptyList()
        }
    }
    if (tips.isEmpty()) return
    val texts = tipTexts()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
            .padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            Icons.Outlined.Lightbulb,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
        )
        Column(modifier = Modifier.weight(1f).padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            tips.forEach { tip ->
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(texts.from(tip.fromName)) }
                        if (tip.message.isNotBlank()) append(": ${tip.message}")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                )
            }
        }
        IconButton(
            onClick = {
                val removed = tips
                tips = emptyList()
                scope.launch {
                    try {
                        TipsApi.dismiss(itemId)
                    } catch (_: TipsException) {
                        tips = removed
                    }
                }
            },
        ) {
            Icon(Icons.Outlined.Close, contentDescription = texts.dismiss, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
        }
    }
}
