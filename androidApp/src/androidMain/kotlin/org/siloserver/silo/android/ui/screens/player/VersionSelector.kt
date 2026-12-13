package org.siloserver.silo.android.ui.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import eu.dragowing.davyflix.streams.StreamCardBody
import eu.dragowing.davyflix.streams.StreamCardFormatter
import eu.dragowing.davyflix.theme.DavyFlixThemeState
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.siloserver.silo.common.R as CommonR
import org.siloserver.silo.model.catalog.FileVersion

/**
 * Picks which file version of the title plays: resolution and HDR as the
 * title, codecs and size as the detail. The server's streaming qualities are
 * a separate menu, [PlaybackQualitySheet].
 */
@Composable
fun VersionSelector(
    versions: List<FileVersion>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    tabletopPaneHeight: Dp? = null,
) {
    val controller = rememberPlayerMenuController(onDismiss)
    val unknownResolution = stringResource(CommonR.string.player_versions_unknownResolution)

    PlayerMenu(controller = controller, tabletopPaneHeight = tabletopPaneHeight) {
        PlayerPanelHeader(title = stringResource(CommonR.string.detail_version), onClose = { controller.dismiss() })
        PlayerMenuScrollColumn {
            Spacer(Modifier.height(4.dp))
            versions.forEachIndexed { index, version ->
                // DavyFlix: the same stream card as the detail page's version sheet.
                val info = remember(version) { StreamCardFormatter.format(version) }
                val selected = selectedIndex == index
                val accent = DavyFlixThemeState.palette.accent
                val shape = RoundedCornerShape(12.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(if (selected) accent.copy(alpha = 0.14f) else Color.Transparent)
                        .border(if (selected) 1.5.dp else 0.dp, if (selected) accent else Color.Transparent, shape)
                        .selectable(selected = selected, role = Role.RadioButton, onClick = {
                            onSelect(index)
                            controller.dismiss()
                        })
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StreamCardBody(
                        info = info,
                        fallbackTitle = version.resolution ?: unknownResolution,
                        selected = selected,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(4.dp))
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
