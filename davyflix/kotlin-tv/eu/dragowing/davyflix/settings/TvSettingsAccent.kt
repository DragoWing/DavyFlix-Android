package eu.dragowing.davyflix.settings

import androidx.compose.ui.graphics.Color
import org.siloserver.silo.tv.ui.screens.settings.TvSettingsCategory

/** Icon colors for TV menus. Same values as `SiloAccent` in the phone app's `Color.kt`. */
internal object TvAccent {
    val Blue = Color(0xFFA6CBFF)
    val Violet = Color(0xFFC2A9FF)
    val Rose = Color(0xFFFF9DBA)
    val Mint = Color(0xFF79D9C5)
    val Amber = Color(0xFFFFBE78)
}

/** The icon color per TV settings category, as on the phone. */
internal val TvSettingsCategory.davyflixAccent: Color
    get() = when (this) {
        TvSettingsCategory.General, TvSettingsCategory.Playback -> TvAccent.Blue
        TvSettingsCategory.Appearance -> TvAccent.Violet
        TvSettingsCategory.Subtitles -> TvAccent.Rose
        TvSettingsCategory.AccountServer -> TvAccent.Mint
        TvSettingsCategory.SupportAbout -> TvAccent.Amber
    }
