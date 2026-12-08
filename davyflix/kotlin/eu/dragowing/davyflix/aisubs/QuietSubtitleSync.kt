package eu.dragowing.davyflix.aisubs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.siloserver.silo.playback.SubtitleSyncNotice

/**
 * DavyFlix keeps subtitle work out of the way: the sync runs on its own (also
 * for AIOStreams streams), so its full card in the top corner only distracts.
 * A running sync shows a small translucent percentage ([QuietProgressChip]);
 * only a warning (the sync failed) still shows the full card. The player
 * menu's Timing row keeps the full state.
 */
object QuietSubtitleSync {
    const val SYNC_LABEL = "Ondertitels synchroniseren"

    /** The notice the full card may show: only a warning. */
    fun visible(notice: SubtitleSyncNotice?): SubtitleSyncNotice? =
        notice?.takeIf { it.tone == SubtitleSyncNotice.Tone.Warning }

    /** The percentage of a running sync, or null when nothing runs. */
    fun runningPercent(notice: SubtitleSyncNotice?): Int? =
        notice?.takeIf { it.tone == SubtitleSyncNotice.Tone.Progress }?.let { (it.percent ?: 0).coerceIn(0, 100) }
}

/** The small translucent chip for a running sync, or nothing. */
@Composable
fun QuietSubtitleSyncChip(notice: SubtitleSyncNotice?, modifier: Modifier = Modifier, fontSize: TextUnit = 12.sp) {
    val percent = QuietSubtitleSync.runningPercent(notice) ?: return
    QuietProgressChip("${QuietSubtitleSync.SYNC_LABEL} $percent%", modifier, fontSize)
}

/** A small, see-through label for background subtitle work: never focusable. */
@Composable
fun QuietProgressChip(text: String, modifier: Modifier = Modifier, fontSize: TextUnit = 12.sp) {
    Text(
        text = text,
        color = Color.White.copy(alpha = 0.6f),
        fontSize = fontSize,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(Color.Black.copy(alpha = 0.25f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}
