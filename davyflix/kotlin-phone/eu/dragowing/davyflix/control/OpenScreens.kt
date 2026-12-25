package eu.dragowing.davyflix.control

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.SettingsRemote
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.siloserver.silo.common.remote.RemoteDevices
import org.siloserver.silo.network.apiv2.RemoteDevice

private val Glass = Color.White.copy(alpha = 0.07f)
private val Dim = Color.White.copy(alpha = 0.62f)

/** The icon of a screen. A browser is neither a TV nor a phone. */
internal val RemoteDevice.screenIcon
    get() = if (isTv) Icons.Outlined.Tv else if (platform == "web") Icons.Outlined.Language else Icons.Outlined.Smartphone

/**
 * The other screens of this profile that have DavyFlix open and play nothing, as the server knows
 * them. With [onLaunch] a tap plays the title there. [listed] are the names the sheet already shows.
 */
@Composable
internal fun OpenScreens(devices: RemoteDevices, listed: List<String>, launching: Boolean, onLaunch: ((RemoteDevice) -> Unit)?) {
    if (launching && onLaunch == null) return
    val current = devices.state.collectAsState()
    val screens by remember(current, listed) {
        derivedStateOf {
            val state = current.value
            state.roster?.takeIf { state.launch || !launching }?.let { roster ->
                roster.devices.filter { it.idle && it.id != roster.selfId && it.name !in listed }
            }.orEmpty()
        }
    }
    if (screens.isEmpty()) return
    Text(
        "Ook geopend", Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 10.dp).semantics { heading() },
        color = Dim, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium,
    )
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Glass)) {
        screens.forEach { screen ->
            key(screen.id) {
                val tap = onLaunch?.let { launch -> Modifier.clickable(role = Role.Button) { launch(screen) } } ?: Modifier
                Row(
                    Modifier.fillMaxWidth().then(tap).padding(horizontal = 16.dp, vertical = 14.dp),
                    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(44.dp).background(Color.White.copy(alpha = 0.1f), CircleShape), Alignment.Center) {
                        Icon(screen.screenIcon, null, Modifier.size(23.dp))
                    }
                    Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                        Text(screen.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(if (launching) "Hier afspelen" else "Speelt nu niets", color = Dim, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
    if (!launching) {
        Text(
            "Start een film of aflevering en tik in de speler op Apparaten om hier verder te kijken.",
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp), color = Dim, style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** From the list of rooms to the full remote, for a title that plays on another screen. */
@Composable
internal fun OpenRemoteRow(devices: RemoteDevices, source: RemoteDevice) {
    if (source.controls == null || source.id == devices.state.collectAsState().value.roster?.selfId) return
    Row(
        Modifier.padding(vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Glass)
            .clickable(role = Role.Button) {
                if (DavyFlixRemote.open(devices, source.sessionId)) devices.closePicker()
            }.heightIn(min = 52.dp).padding(horizontal = 14.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.SettingsRemote, null, Modifier.size(22.dp))
        Text("Afstandsbediening", Modifier.weight(1f), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Dim)
    }
}
