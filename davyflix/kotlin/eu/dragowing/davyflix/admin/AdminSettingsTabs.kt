package eu.dragowing.davyflix.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import eu.dragowing.davyflix.theme.DavyFlixHoliday
import eu.dragowing.davyflix.theme.DavyFlixHolidayController
import kotlinx.coroutines.launch

// Tabs backed by the server's settings store (`GET /admin/settings/effective`,
// `PUT /admin/settings`). Keys and allowed values match the web admin of
// DragoWing/DavyFlix (web/src/pages/admin-settings/StreamingSettings.tsx,
// GeneralSettings.tsx and components/streaming/VioScoringProfilesCard.tsx).

/** Loaded settings plus the unsaved edits of one tab. */
internal class SettingsForm(private val scope: CoroutineScope) {
    var loaded by mutableStateOf<Map<String, String>?>(null)
    var error by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    var message by mutableStateOf<Pair<String, Boolean>?>(null)
    var restartNeeded by mutableStateOf(false)
    private val edits = mutableStateMapOf<String, String>()

    fun stored(key: String, default: String = ""): String = loaded?.get(key)?.takeIf { it.isNotEmpty() } ?: default

    fun value(key: String, default: String = ""): String = edits[key] ?: stored(key, default)

    fun bool(key: String, default: Boolean): Boolean = value(key, default.toString()).equals("true", ignoreCase = true)

    fun set(key: String, value: String) {
        if ((loaded?.get(key) ?: "") == value) edits.remove(key) else edits[key] = value
    }

    fun setBool(key: String, value: Boolean) = set(key, value.toString())

    val dirty: Boolean get() = edits.isNotEmpty()

    fun discard() = edits.clear()

    suspend fun load() {
        error = null
        adminAttempt { AdminApi.settings() }
            .onSuccess {
                loaded = it
                edits.clear()
            }
            .onFailure { error = it.adminMessage("De instellingen laden lukt niet.") }
    }

    fun save(validate: () -> String? = { null }) {
        val problem = validate()
        if (problem != null) {
            message = problem to true
            return
        }
        val values = edits.toMap()
        if (values.isEmpty()) return
        busy = true
        scope.launch {
            adminAttempt { AdminApi.saveSettings(values) }
                .onSuccess { result ->
                    restartNeeded = restartNeeded || result.restartRequired
                    message = (
                        if (result.restartRequired) "Opgeslagen. Herstart de server (tab Status) om dit toe te passen." else "Opgeslagen."
                        ) to false
                    load()
                }
                .onFailure { message = it.adminMessage() to true }
            busy = false
        }
    }

    fun check(kind: String, keys: List<String>, defaults: Map<String, String> = emptyMap()) {
        busy = true
        scope.launch {
            val values = keys.associateWith { value(it, defaults[it].orEmpty()) }
            adminAttempt { AdminApi.checkSettings(kind, values) }
                .onSuccess { message = (if (it.success) "Test gelukt. " else "Test mislukt. ") + it.message to !it.success }
                .onFailure { message = it.adminMessage() to true }
            busy = false
        }
    }
}

@Composable
private fun rememberSettingsForm(): SettingsForm {
    val scope = rememberCoroutineScope()
    val form = remember { SettingsForm(scope) }
    LaunchedEffect(Unit) { form.load() }
    return form
}

/** Loading, error and the save row shared by the settings tabs. Returns false while there is nothing to show. */
@Composable
private fun SettingsFrame(form: SettingsForm, reload: () -> Unit, validate: () -> String? = { null }, content: @Composable () -> Unit) {
    if (form.loaded == null) {
        if (form.error != null) ErrorBox(form.error!!, reload) else LoadingBox()
        return
    }
    content()
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        AdminButton("Opslaan", enabled = form.dirty && !form.busy) { form.save(validate) }
        AdminOutlinedButton("Wijzigingen weggooien", enabled = form.dirty && !form.busy) { form.discard() }
        if (form.busy) BusyIndicator()
    }
    form.message?.let { (text, isError) -> MessageCard(text, isError) }
}

private fun intProblem(form: SettingsForm, key: String, label: String, min: Int, max: Int): String? {
    val raw = form.value(key).trim()
    if (raw.isEmpty()) return null
    val n = raw.toIntOrNull()
    return if (n == null || n !in min..max) "$label moet een getal van $min tot $max zijn." else null
}

// --- Addons (Stremio) ----------------------------------------------------------

private const val VL = "virtual_library."

/**
 * The Stremio addon the virtual library streams from. The server holds one
 * manifest URL (`virtual_library.manifest_url`); set, change or clear it here.
 */
@Composable
internal fun AdminAddonsTab() {
    val form = rememberSettingsForm()
    val scope = rememberCoroutineScope()
    var confirmClear by remember { mutableStateOf(false) }

    SettingsFrame(
        form = form,
        reload = { scope.launch { form.load() } },
        validate = {
            val url = form.value("${VL}manifest_url").trim()
            when {
                url.isNotEmpty() && !url.startsWith("https://") && !url.startsWith("http://") -> "De manifest-URL moet met https:// beginnen."
                url.isNotEmpty() && !url.substringBefore('?').endsWith("/manifest.json") -> "De manifest-URL moet eindigen op /manifest.json."
                else -> intProblem(form, "${VL}cache_ttl_minutes", "Cache-duur", 1, 10080)
                    ?: intProblem(form, "${VL}schedule_refresh_minutes", "Verversinterval", 30, 10080)
            }
        },
    ) {
        val manifest = form.stored("${VL}manifest_url")
        AdminCard {
            Text("Stremio-addon", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                if (manifest.isBlank()) "Er is nog geen manifest ingesteld. De virtuele bibliotheek staat stil." else manifest,
                style = MaterialTheme.typography.bodySmall,
            )
            Hint("DavyFlix gebruikt één addon-manifest tegelijk. Een nieuwe URL vervangt de huidige.")
        }
        SwitchRow("Virtuele bibliotheek (streaming) aan", form.bool("${VL}enabled", true), "Films en series uit de addon zonder lokale bestanden.") {
            form.setBool("${VL}enabled", it)
        }
        AdminField(
            label = "Manifest-URL",
            value = form.value("${VL}manifest_url"),
            onChange = { form.set("${VL}manifest_url", it.trim()) },
            hint = "https://…/manifest.json. HTTPS verplicht, behalve voor lokale adressen als je dat hieronder toestaat.",
            keyboard = KeyboardType.Uri,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AdminOutlinedButton("Manifest testen", enabled = !form.busy && form.value("${VL}manifest_url").isNotBlank()) {
                form.check("virtual_library", listOf("${VL}manifest_url", "${VL}allow_insecure_http"), mapOf("${VL}allow_insecure_http" to "false"))
            }
            if (manifest.isNotBlank()) {
                AdminOutlinedButton("Manifest verwijderen", enabled = !form.busy, destructive = true) { confirmClear = true }
            }
        }
        SwitchRow("HTTP toestaan voor lokale manifests", form.bool("${VL}allow_insecure_http", false), "Alleen voor adressen in je eigen netwerk.") {
            form.setBool("${VL}allow_insecure_http", it)
        }
        AdminField(
            "Cache-duur van streams (minuten)",
            form.value("${VL}cache_ttl_minutes", "10"),
            { form.set("${VL}cache_ttl_minutes", it.filter(Char::isDigit)) },
            hint = "Hoe lang gevonden streams hergebruikt worden. 1 tot 10080.",
            keyboard = KeyboardType.Number,
        )
        AdminField(
            "Catalogus verversen elke (minuten)",
            form.value("${VL}schedule_refresh_minutes", "360"),
            { form.set("${VL}schedule_refresh_minutes", it.filter(Char::isDigit)) },
            hint = "30 tot 10080.",
            keyboard = KeyboardType.Number,
        )
    }

    if (confirmClear) {
        ConfirmDialog(
            title = "Manifest verwijderen?",
            text = "De virtuele bibliotheek haalt dan geen streams meer op tot je een nieuwe manifest-URL instelt.",
            confirmLabel = "Verwijderen",
            onConfirm = {
                confirmClear = false
                form.set("${VL}manifest_url", "")
                form.save()
            },
            onDismiss = { confirmClear = false },
        )
    }
}

// --- Quality / scoring -----------------------------------------------------------

private val QualityPresets = listOf(
    Choice("balanced", "Balanced (1080p en 4K)"),
    Choice("4k-hdr", "4K HDR eerst"),
    Choice("4k-dolby-vision", "4K Dolby Vision eerst"),
    Choice("no-dolby-vision", "4K HDR10 (geen Dolby Vision)"),
    Choice("no-hdr", "4K SDR (geen HDR)"),
    Choice("compatibility", "Compatibel (H.264/AAC)"),
    Choice("anime", "Anime (WEB-DL / fansub)"),
    Choice("custom", "Eigen profielen (via de website)"),
)

private val FormatPresets = listOf(
    Choice("server-order", "Volgorde van de Stremio-server aanhouden"),
    Choice("altmount-recommended", "DavyFlix Recommended (Remux en HDR eerst)"),
    Choice("altmount-remux", "4K Remux Enthusiast (disc)"),
    Choice("altmount-compatibility", "Compatibel (universeel direct afspelen)"),
    Choice("custom", "Eigen gewichten (via de website)"),
)

/** Quality profiles and format scoring of the virtual library. */
@Composable
internal fun AdminQualityTab() {
    val form = rememberSettingsForm()
    val scope = rememberCoroutineScope()
    SettingsFrame(form = form, reload = { scope.launch { form.load() } }) {
        val profilesOn = form.bool("${VL}enable_quality_profiles", false)
        SectionTitle("Kwaliteitsprofielen")
        SwitchRow("Kwaliteitsprofielen gebruiken", profilesOn, "Filtert en ordent streams op resolutie, HDR en codec.") {
            form.setBool("${VL}enable_quality_profiles", it)
        }
        ChoiceRow(
            label = "Kwaliteitspreset",
            value = form.value("${VL}quality_preset", "balanced"),
            choices = QualityPresets,
            enabled = profilesOn,
        ) { preset ->
            form.set("${VL}quality_preset", preset)
            // A preset replaces the stored profile list; the server then uses its own preset definition.
            if (preset != "custom") form.set("${VL}quality_profiles", "")
        }

        SectionTitle("Score van formaten")
        ChoiceRow(
            label = "Format-preset",
            value = form.value("${VL}custom_format_preset", "altmount-recommended"),
            choices = FormatPresets,
        ) { preset ->
            form.set("${VL}custom_format_preset", preset)
            if (preset != "custom" && preset != "server-order") form.set("${VL}custom_formats", "")
        }
        Hint("Een preset vervangt eigen regels en gewichten. Profielen en regels per stuk bewerk je op de website.")

        SectionTitle("Afspelen")
        SwitchRow("Eén stream met failover", form.bool("${VL}single_stream_with_failover", true), "Toon één beste stream; valt die uit, dan de volgende.") {
            form.setBool("${VL}single_stream_with_failover", it)
        }
        SwitchRow("Terugvallen op elke stream", form.bool("${VL}fallback_to_any_stream", false), "Speel toch iets af als geen stream bij een profiel past.") {
            form.setBool("${VL}fallback_to_any_stream", it)
        }
    }
}

// --- General -----------------------------------------------------------------------

private const val HOLIDAY_KEY = "branding.davyflix_holiday_theme"

private val HolidayChoices = listOf(
    Choice(DavyFlixHoliday.MODE_AUTO, "Automatisch (op datum)"),
    Choice(DavyFlixHoliday.MODE_OFF, "Uit"),
) + DavyFlixHoliday.entries.map { Choice(it.id, "Nu forceren: ${it.displayName}") }

/** Server name, login text, addresses and the holiday themes. */
@Composable
internal fun AdminGeneralTab() {
    val form = rememberSettingsForm()
    val scope = rememberCoroutineScope()
    // A saved holiday mode shows on this device at once.
    LaunchedEffect(form.loaded) { if (form.loaded != null) DavyFlixHolidayController.refresh(force = true) }
    SettingsFrame(form = form, reload = { scope.launch { form.load() } }) {
        SectionTitle("Identiteit")
        AdminField("Servernaam", form.value("branding.server_name"), { form.set("branding.server_name", it) }, hint = "Zoals apps en de website de server noemen.")
        AdminField("Tekst op het inlogscherm", form.value("branding.login_subtitle"), { form.set("branding.login_subtitle", it) })
        SectionTitle("Thema's")
        ChoiceRow(
            label = "Feestdag-thema's",
            value = DavyFlixHoliday.parseMode(form.value(HOLIDAY_KEY, DavyFlixHoliday.MODE_AUTO)),
            choices = HolidayChoices,
        ) { form.set(HOLIDAY_KEY, it) }
        Hint(
            "Automatisch zet voor iedereen het feestdag-thema aan op de datum (" +
                DavyFlixHoliday.entries.joinToString("; ") { "${it.displayName} ${it.window}" } +
                ") en gaat daarna terug naar het eigen thema van elk profiel. Kies een feestdag om hem nu te testen.",
        )
        SectionTitle("Netwerk")
        AdminField(
            "Publieke URL",
            form.value("server.public_url"),
            { form.set("server.public_url", it.trim()) },
            hint = "Adres van buitenaf, bijv. https://media.example.com. Gebruikt in links en e-mails.",
            keyboard = KeyboardType.Uri,
        )
        AdminField(
            "Lokale URL",
            form.value("server.local_url"),
            { form.set("server.local_url", it.trim()) },
            hint = "Adres in je eigen netwerk, bijv. http://192.168.1.10:8080.",
            keyboard = KeyboardType.Uri,
        )
    }
}
