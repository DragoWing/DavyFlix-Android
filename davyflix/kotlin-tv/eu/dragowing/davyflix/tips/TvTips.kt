package eu.dragowing.davyflix.tips

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import org.siloserver.silo.tv.ui.components.TvDialogOption
import org.siloserver.silo.tv.ui.components.TvOptionDialog
import org.siloserver.silo.tv.ui.screens.player.TvPlayerType

/** "Tip sturen" in a title page's More menu, or null when the title cannot be recommended. */
internal fun tvTipOption(itemId: String, type: String?, title: String, dismiss: () -> Unit): TvDialogOption? {
    if (itemId.isBlank() || !Tips.canTip(type)) return null
    return TvDialogOption(
        key = "davyflix-tip",
        title = tipTexts().action,
        icon = Icons.Rounded.Lightbulb,
        onClick = {
            dismiss()
            Tips.target = Tips.Target(itemId, title)
        },
    )
}

/**
 * Who gets the tip. There is no message here: typing one with a remote is no
 * fun, and a tip without one says enough.
 */
@Composable
internal fun TvTipDialogHost() {
    val target = Tips.target ?: return
    val texts = tipTexts()
    val context = LocalContext.current
    var recipients by remember(target) { mutableStateOf<List<TipRecipient>?>(null) }
    var failed by remember(target) { mutableStateOf(false) }
    var attempt by remember(target) { mutableIntStateOf(0) }
    var chosen by remember(target) { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(target, attempt) {
        failed = false
        try {
            recipients = TipsApi.recipients()
        } catch (_: TipsException) {
            failed = true
        }
    }
    val close = { Tips.target = null }
    val list = recipients
    val options = when {
        failed -> listOf(TvDialogOption(key = "retry", title = texts.retry, icon = Icons.Rounded.Refresh, onClick = { attempt++ }))
        list.isNullOrEmpty() ->
            listOf(TvDialogOption(key = "back", title = texts.back, icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft, onClick = close))
        else -> list.sortedByDescending { it.household }.map { recipient ->
            val on = recipient.key in chosen
            TvDialogOption(
                key = recipient.key,
                title = recipient.name,
                subtitle = texts.otherAccounts.takeIf { !recipient.household && list.any(TipRecipient::household) },
                selected = on,
                icon = if (on) null else Icons.Rounded.Person,
                onClick = {
                    if (on) {
                        chosen = chosen - recipient.key
                    } else if (chosen.size < Tips.MAX_RECIPIENTS) {
                        chosen = chosen + recipient.key
                    }
                },
            )
        } + TvDialogOption(
            key = "send",
            title = texts.send,
            icon = Icons.AutoMirrored.Rounded.Send,
            enabled = chosen.isNotEmpty(),
            onClick = {
                Tips.send(context, target, list.filter { it.key in chosen }, message = "")
                close()
            },
        )
    }
    TvOptionDialog(
        title = texts.title(target.title),
        message = when {
            failed -> texts.failed
            list == null -> texts.loading
            list.isEmpty() -> texts.nobody
            else -> texts.description
        },
        options = options,
        onDismiss = close,
        // A new check must not pull focus to its row.
        initialFocusKey = options.first().key,
    )
}

/** On a title page: who recommended it to this profile, and why. */
@Composable
internal fun TvReceivedTips(itemId: String, modifier: Modifier = Modifier) {
    var tips by remember(itemId) { mutableStateOf(emptyList<ReceivedTip>()) }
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
    Column(
        modifier = modifier
            .widthIn(max = 320.dp)
            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        tips.take(2).forEach { tip ->
            Text(
                text = listOf(texts.from(tip.fromName), tip.message).filter { it.isNotBlank() }.joinToString(": "),
                style = TvPlayerType.Body,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
