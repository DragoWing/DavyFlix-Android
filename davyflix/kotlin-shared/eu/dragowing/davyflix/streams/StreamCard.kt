package eu.dragowing.davyflix.streams

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.dragowing.davyflix.theme.DavyFlixThemeState

/**
 * DavyFlix: the body of one stream card in the version pickers (phone sheet, phone player and
 * TV detail menu). Badges on top, then the audio languages, the clean release name and the
 * scraper. Everything wraps instead of truncating, so on a TV no fact falls off the edge.
 *
 * [content] is the text colour of the row (white on the dark pickers). [tv] makes the type
 * a little larger for a 10-foot view.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StreamCardBody(
    info: StreamCardInfo,
    fallbackTitle: String,
    modifier: Modifier = Modifier,
    content: Color = Color.White,
    selected: Boolean = false,
    tv: Boolean = false,
) {
    val badgeSize = if (tv) 12.sp else 11.sp
    val titleSize = if (tv) 15.sp else 14.sp
    val metaSize = if (tv) 13.sp else 12.sp
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(if (tv) 6.dp else 5.dp)) {
        if (info.badges.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                info.badges.forEach { badge -> StreamBadgeChip(badge, badgeSize) }
            }
        }
        if (info.languages.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                info.languages.forEach { language -> StreamLanguageChip(language, badgeSize) }
            }
        }
        BasicText(
            text = info.title ?: fallbackTitle,
            style = TextStyle(
                color = content,
                fontSize = titleSize,
                lineHeight = titleSize * 1.25f,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        info.addon?.let { addon ->
            BasicText(
                text = "🔍 $addon",
                style = TextStyle(color = content.copy(alpha = 0.62f), fontSize = metaSize),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private val Green = Color(0xFF22C55E)
private val Amber = Color(0xFFF59E0B)
private val Gold = Color(0xFFE8C468)
private val Sky = Color(0xFF60A5FA)

@Composable
private fun StreamBadgeChip(badge: StreamBadge, size: androidx.compose.ui.unit.TextUnit) {
    val accent = DavyFlixThemeState.palette.accent
    val (fill, text, outline) = when (badge.kind) {
        StreamBadgeKind.Resolution -> Triple(accent, DavyFlixThemeState.palette.onAccent, null)
        StreamBadgeKind.Hdr -> Triple(Gold.copy(alpha = 0.16f), Gold, Gold.copy(alpha = 0.45f))
        StreamBadgeKind.Cached -> Triple(Green.copy(alpha = 0.18f), Color(0xFF4ADE80), Green.copy(alpha = 0.5f))
        StreamBadgeKind.Uncached -> Triple(Amber.copy(alpha = 0.14f), Color(0xFFFBBF24), Amber.copy(alpha = 0.4f))
        StreamBadgeKind.Size -> Triple(Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0.22f))
        else -> Triple(Color.White.copy(alpha = 0.11f), Color.White, null)
    }
    val shape = RoundedCornerShape(5.dp)
    BasicText(
        text = badge.text,
        style = TextStyle(color = text, fontSize = size, fontWeight = FontWeight.Bold, lineHeight = size * 1.2f),
        maxLines = 1,
        modifier = Modifier
            .background(fill, shape)
            .let { if (outline != null) it.border(1.dp, outline, shape) else it }
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun StreamLanguageChip(language: StreamLanguage, size: androidx.compose.ui.unit.TextUnit) {
    val shape = RoundedCornerShape(5.dp)
    val multi = language.code == StreamLanguage.MULTI
    BasicText(
        text = if (multi) "🔊 ${language.label}" else language.label,
        style = TextStyle(
            color = if (multi) Color.White.copy(alpha = 0.9f) else Color(0xFFBFDBFE),
            fontSize = size,
            fontWeight = FontWeight.SemiBold,
            lineHeight = size * 1.2f,
        ),
        maxLines = 1,
        modifier = Modifier
            .background(if (multi) Color.White.copy(alpha = 0.08f) else Sky.copy(alpha = 0.14f), shape)
            .border(1.dp, if (multi) Color.White.copy(alpha = 0.2f) else Sky.copy(alpha = 0.35f), shape)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}
