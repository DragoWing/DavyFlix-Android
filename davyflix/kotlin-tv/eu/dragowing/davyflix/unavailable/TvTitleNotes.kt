package eu.dragowing.davyflix.unavailable

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import eu.dragowing.davyflix.tips.TvReceivedTips
import org.siloserver.silo.model.catalog.ItemDetail
import org.siloserver.silo.overlays.DavyFlixUnavailable
import org.siloserver.silo.tv.ui.screens.player.TvPlayerType

/** Over the picture of a title page: that it has no streams, and who recommended it. */
@Composable
internal fun TvTitleNotes(detail: ItemDetail, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (detail.overlaySummary?.davyflixUnavailable == true) {
            Text(
                text = DavyFlixUnavailable.note(detail.type),
                style = TvPlayerType.Body,
                modifier = Modifier
                    .widthIn(max = 320.dp)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
        TvReceivedTips(detail.contentId)
    }
}
