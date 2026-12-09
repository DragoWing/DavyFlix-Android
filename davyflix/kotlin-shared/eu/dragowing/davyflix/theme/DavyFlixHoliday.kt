package eu.dragowing.davyflix.theme

import androidx.compose.ui.graphics.Color
import java.util.Calendar

/**
 * DavyFlix fork: holiday themes (see CLAUDE.md, "Feestdag-thema's"). The
 * administrator's mode is the server setting `branding.davyflix_holiday_theme`
 * (`auto`, `off` or a holiday id to force it), read from the public
 * `GET /api/v2/davyflix/holiday-theme`. While a holiday is active its palette
 * replaces every profile's own theme. Keep the windows and colours in step
 * with the server (`internal/branding/davyflix_holiday.go`) and the web
 * (`web/src/davyflix/theme/holidays.ts`, `davyflix-themes.css`).
 */
enum class DavyFlixHoliday(
    val id: String,
    val displayName: String,
    val window: String,
    val palette: DavyFlixPalette,
    /** The light effect's colour. */
    val effectColor: Color,
) {
    Christmas(
        id = "christmas",
        displayName = "Winter / Kerst",
        window = "6 t/m 27 december",
        palette = DavyFlixPalette(
            background = Color(0xFF07130F),
            backgroundDeep = Color(0xFF060B14),
            surface = Color(0xFF0A1813),
            surfaceVariant = Color(0xFF0D1C17),
            surfaceElevated = Color(0xFF13261F),
            containerLowest = Color(0xFF050E0B),
            containerLow = Color(0xFF0C1A15),
            container = Color(0xFF11231C),
            containerHigh = Color(0xFF172C24),
            containerHighest = Color(0xFF1F362C),
            groupedCell = Color(0xFF0F1F19),
            border = Color(0xFF1F362C),
            navSurface = Color(0xFF0C1620),
            accent = Color(0xFFD9363E),
            accentStrong = Color(0xFFEF4B52),
            onAccent = Color(0xFFFFF7F0),
        ),
        effectColor = Color.White,
    ),
    NewYear(
        id = "new-year",
        displayName = "Oud & Nieuw",
        window = "28 december t/m 2 januari",
        palette = DavyFlixPalette(
            background = Color(0xFF07070A),
            backgroundDeep = Color(0xFF040406),
            surface = Color(0xFF0C0B10),
            surfaceVariant = Color(0xFF111015),
            surfaceElevated = Color(0xFF1A1820),
            containerLowest = Color(0xFF050507),
            containerLow = Color(0xFF0F0E13),
            container = Color(0xFF15141A),
            containerHigh = Color(0xFF1C1A22),
            containerHighest = Color(0xFF24212B),
            groupedCell = Color(0xFF131217),
            border = Color(0xFF2A2620),
            navSurface = Color(0xFF121116),
            accent = Color(0xFFE3C27A),
            accentStrong = Color(0xFFF0D595),
            onAccent = Color(0xFF1A1405),
        ),
        effectColor = Color(0xFFF3D58A),
    ),
    Halloween(
        id = "halloween",
        displayName = "Halloween",
        window = "25 oktober t/m 1 november",
        palette = DavyFlixPalette(
            background = Color(0xFF0E0816),
            backgroundDeep = Color(0xFF08040D),
            surface = Color(0xFF130B1C),
            surfaceVariant = Color(0xFF170E22),
            surfaceElevated = Color(0xFF20142E),
            containerLowest = Color(0xFF09050E),
            containerLow = Color(0xFF150D1F),
            container = Color(0xFF1B1128),
            containerHigh = Color(0xFF231732),
            containerHighest = Color(0xFF2E1F40),
            groupedCell = Color(0xFF1A1025),
            border = Color(0xFF2E1F40),
            navSurface = Color(0xFF180F22),
            accent = Color(0xFFF97316),
            accentStrong = Color(0xFFFB923C),
            onAccent = Color(0xFF1A0B02),
        ),
        effectColor = Color(0xFFFB923C),
    ),
    ;

    companion object {
        const val MODE_AUTO = "auto"
        const val MODE_OFF = "off"

        fun fromId(id: String?): DavyFlixHoliday? = entries.firstOrNull { it.id == id?.trim()?.lowercase() }

        /** A stored mode as one of `auto`, `off` or a holiday id; anything else is `auto`. */
        fun parseMode(raw: String?): String {
            val value = raw?.trim()?.lowercase().orEmpty()
            return if (value == MODE_OFF || fromId(value) != null) value else MODE_AUTO
        }

        /**
         * The holiday [mode] shows on [month] (1–12) and [day], or null. The
         * windows are inclusive: Halloween 25 Oct – 1 Nov, Christmas 6–27 Dec,
         * New Year 28 Dec – 2 Jan.
         */
        fun resolve(mode: String, month: Int, day: Int): DavyFlixHoliday? {
            if (mode == MODE_OFF) return null
            fromId(mode)?.let { return it }
            return when {
                (month == 10 && day >= 25) || (month == 11 && day <= 1) -> Halloween
                month == 12 && day in 6..27 -> Christmas
                (month == 12 && day >= 28) || (month == 1 && day <= 2) -> NewYear
                else -> null
            }
        }

        /** [resolve] on the device's local date. */
        fun resolveToday(mode: String): DavyFlixHoliday? {
            val now = Calendar.getInstance()
            return resolve(mode, now.get(Calendar.MONTH) + 1, now.get(Calendar.DAY_OF_MONTH))
        }
    }
}
