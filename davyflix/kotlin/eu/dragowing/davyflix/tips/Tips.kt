package eu.dragowing.davyflix.tips

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import eu.dragowing.davyflix.tour.DavyFlixTourTexts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Same words as the website (`web/src/davyflix/tips/tips.ts` in the server fork). */
internal class TipTexts(private val nl: Boolean) {
    val action = pick("Tip sturen", "Recommend to…")
    val description =
        pick("Diegene krijgt een melding en ziet de titel op het startscherm.", "They get a notification, and the title appears on their home screen.")
    val message = pick("Berichtje (mag leeg)", "Message (optional)")
    val otherAccounts = pick("Andere accounts", "Other accounts")
    val nobody = pick("Er is nog geen ander profiel om dit naar te sturen.", "There is no other profile to send this to yet.")
    val failed = pick("De profielen konden niet worden geladen.", "The profiles could not be loaded.")
    val loading = pick("Profielen laden…", "Loading profiles…")
    val retry = pick("Opnieuw proberen", "Try again")
    val cancel = pick("Annuleren", "Cancel")
    val back = pick("Terug", "Back")
    val send = pick("Versturen", "Send")
    val sent = pick("Verstuurd", "Sent")
    val sendFailed = pick("Je tip kon niet worden verstuurd.", "Your tip could not be sent.")
    val dismiss = pick("Tip verwijderen", "Remove tip")
    fun title(name: String) = when {
        name.isBlank() -> pick("Titel tippen", "Recommend this title")
        else -> pick("$name tippen", "Recommend $name")
    }
    fun skipped(names: String) =
        pick("Niet verstuurd naar $names: deze titel is daar niet beschikbaar.", "Not sent to $names: this title is not available there.")
    fun from(name: String) = pick("Tip van $name", "Tip from $name")

    private fun pick(dutch: String, english: String) = if (nl) dutch else english
}

internal fun tipTexts() = TipTexts(DavyFlixTourTexts.isDutch())

/** Entry points of "Tip voor jou" (see CLAUDE.md). A host in each app shows the dialog for [target]. */
object Tips {
    const val MAX_MESSAGE = 200
    const val MAX_RECIPIENTS = 20

    data class Target(val itemId: String, val title: String)

    var target by mutableStateOf<Target?>(null)

    // The dialog closes on Send, so the request outlives it.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Only titles the catalog shows on their own; an episode goes as its series. */
    fun canTip(type: String?): Boolean = type == "movie" || type == "series" || type == "season" || type == "episode"

    internal fun send(context: Context, target: Target, to: List<TipRecipient>, message: String) {
        val app = context.applicationContext
        val texts = tipTexts()
        scope.launch {
            val result = try {
                val skipped = TipsApi.send(target.itemId, to, message.trim())
                listOfNotNull(
                    texts.sent.takeIf { skipped.size < to.size },
                    skipped.takeIf { it.isNotEmpty() }?.let { left -> texts.skipped(left.joinToString { it.name }) },
                ).joinToString("\n")
            } catch (_: TipsException) {
                texts.sendFailed
            }
            Toast.makeText(app, result, Toast.LENGTH_LONG).show()
        }
    }
}

/** What an inbox row or push of type [WIRE_TYPE] says. */
object TipNotification {
    const val WIRE_TYPE = "davyflix.tip"

    fun title(flags: JsonObject): String = tipTexts().from(flags.text("tip_from"))

    /** "Heat: Deze moet je zien!", or only one of the two. */
    fun body(flags: JsonObject, itemTitle: String): String? =
        listOf(itemTitle, flags.text("tip_message")).filter { it.isNotBlank() }.joinToString(": ").ifBlank { null }

    private fun JsonObject.text(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
}
