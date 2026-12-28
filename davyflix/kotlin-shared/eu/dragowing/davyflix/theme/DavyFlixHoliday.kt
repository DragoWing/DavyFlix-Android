package eu.dragowing.davyflix.theme

import androidx.compose.ui.graphics.Color
import java.util.Calendar
import java.util.GregorianCalendar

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
    Valentine(
        id = "valentine",
        displayName = "Valentijnsdag",
        window = "7 t/m 14 februari",
        palette = DavyFlixPalette(
            background = Color(0xFF16060D),
            backgroundDeep = Color(0xFF0D0307),
            surface = Color(0xFF1C0912),
            surfaceVariant = Color(0xFF220C16),
            surfaceElevated = Color(0xFF30131F),
            containerLowest = Color(0xFF0F0409),
            containerLow = Color(0xFF1F0B14),
            container = Color(0xFF280F1B),
            containerHigh = Color(0xFF351624),
            containerHighest = Color(0xFF451C2C),
            groupedCell = Color(0xFF260E19),
            border = Color(0xFF451C2C),
            navSurface = Color(0xFF220C18),
            accent = Color(0xFFF0437A),
            accentStrong = Color(0xFFF76A97),
            onAccent = Color(0xFF1C0209),
        ),
        effectColor = Color(0xFFF9658F),
    ),
    Easter(
        id = "easter",
        displayName = "Pasen",
        window = "Palmzondag t/m tweede paasdag",
        palette = DavyFlixPalette(
            background = Color(0xFF0B1009),
            backgroundDeep = Color(0xFF060904),
            surface = Color(0xFF11180E),
            surfaceVariant = Color(0xFF151C11),
            surfaceElevated = Color(0xFF1F2918),
            containerLowest = Color(0xFF070A05),
            containerLow = Color(0xFF131A0F),
            container = Color(0xFF1A2315),
            containerHigh = Color(0xFF232E1C),
            containerHighest = Color(0xFF2E3B24),
            groupedCell = Color(0xFF182013),
            border = Color(0xFF2E3B24),
            navSurface = Color(0xFF141B12),
            accent = Color(0xFFA8D672),
            accentStrong = Color(0xFFBFE48F),
            onAccent = Color(0xFF0F1A05),
        ),
        effectColor = Color(0xFFA8D672),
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
         * The holiday [mode] shows on [month] (1–12) and [day] of [year], or
         * null. The windows are inclusive: Halloween 25 Oct – 1 Nov, Christmas
         * 6–27 Dec, New Year 28 Dec – 2 Jan, Valentine's Day 7–14 Feb, Easter
         * from Palm Sunday to Easter Monday.
         */
        fun resolve(mode: String, year: Int, month: Int, day: Int): DavyFlixHoliday? {
            if (mode == MODE_OFF) return null
            fromId(mode)?.let { return it }
            return when {
                (month == 10 && day >= 25) || (month == 11 && day <= 1) -> Halloween
                month == 12 && day in 6..27 -> Christmas
                (month == 12 && day >= 28) || (month == 1 && day <= 2) -> NewYear
                month == 2 && day in 7..14 -> Valentine
                dayOfYear(year, month, day) - easterDayOfYear(year) in -7..1 -> Easter
                else -> null
            }
        }

        private fun dayOfYear(year: Int, month: Int, day: Int): Int =
            GregorianCalendar(year, month - 1, day).get(Calendar.DAY_OF_YEAR)

        /** Western (Gregorian) Easter Sunday, by the anonymous Gregorian algorithm. */
        private fun easterDayOfYear(year: Int): Int {
            val a = year % 19
            val b = year / 100
            val c = year % 100
            val h = (19 * a + b - b / 4 - (b - (b + 8) / 25 + 1) / 3 + 15) % 30
            val l = (32 + 2 * (b % 4) + 2 * (c / 4) - h - c % 4) % 7
            val n = h + l - 7 * ((a + 11 * h + 22 * l) / 451) + 114
            return dayOfYear(year, n / 31, n % 31 + 1)
        }

        /** [resolve] on the device's local date. */
        fun resolveToday(mode: String): DavyFlixHoliday? {
            val now = Calendar.getInstance()
            return resolve(
                mode,
                now.get(Calendar.YEAR),
                now.get(Calendar.MONTH) + 1,
                now.get(Calendar.DAY_OF_MONTH),
            )
        }
    }
}
