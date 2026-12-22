package eu.dragowing.davyflix.settings

import androidx.compose.ui.graphics.Color
import org.siloserver.silo.tv.ui.screens.settings.TvSettingsCategory

/** The icon color per TV settings category. Same values as `SiloAccent` in the phone app's `Color.kt`. */
internal val TvSettingsCategory.davyflixAccent: Color
    get() = when (this) {
        TvSettingsCategory.General, TvSettingsCategory.Playback -> Color(0xFFA6CBFF)
        TvSettingsCategory.Appearance -> Color(0xFFC2A9FF)
        TvSettingsCategory.Subtitles -> Color(0xFFFF9DBA)
        TvSettingsCategory.AccountServer -> Color(0xFF79D9C5)
        TvSettingsCategory.SupportAbout -> Color(0xFFFFBE78)
    }
