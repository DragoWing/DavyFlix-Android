package eu.dragowing.davyflix.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * DavyFlix fork: the colour themes a profile can choose (see CLAUDE.md,
 * "Thema's"). The ids are the values of the server setting
 * `ui.davyflix_theme`, shared with the web client
 * (`web/src/davyflix/theme/` in DragoWing/DavyFlix); keep the colours in step.
 *
 * This file is compiled into `android-shared` and both apps
 * (`davyflix/kotlin-shared`), so shared components such as the watch-progress
 * bar can read the accent too.
 */
enum class DavyFlixThemeId(
    val id: String,
    val displayName: String,
    val description: String,
    val palette: DavyFlixPalette,
) {
    Emerald(
        id = "emerald",
        displayName = "DavyFlix Emerald",
        description = "Diep antraciet met smaragdgroene accenten",
        palette = DavyFlixPalette(
            background = Color(0xFF0A0F0D),
            backgroundDeep = Color(0xFF070B09),
            surface = Color(0xFF0D1311),
            surfaceVariant = Color(0xFF111815),
            surfaceElevated = Color(0xFF18211D),
            containerLowest = Color(0xFF060A08),
            containerLow = Color(0xFF101714),
            container = Color(0xFF15201B),
            containerHigh = Color(0xFF1C2823),
            containerHighest = Color(0xFF24312B),
            groupedCell = Color(0xFF141D19),
            border = Color(0xFF22302A),
            navSurface = Color(0xFF111A16),
            accent = Color(0xFF10B981),
            accentStrong = Color(0xFF34D399),
            onAccent = Color(0xFF04110B),
        ),
    ),
    MidnightBlue(
        id = "midnight-blue",
        displayName = "Midnight Blue",
        description = "Donker leisteen met oceaanblauwe accenten",
        palette = DavyFlixPalette(
            background = Color(0xFF0B1019),
            backgroundDeep = Color(0xFF070B13),
            surface = Color(0xFF0E141F),
            surfaceVariant = Color(0xFF111827),
            surfaceElevated = Color(0xFF182234),
            containerLowest = Color(0xFF060A12),
            containerLow = Color(0xFF101624),
            container = Color(0xFF151D2E),
            containerHigh = Color(0xFF1C2539),
            containerHighest = Color(0xFF243047),
            groupedCell = Color(0xFF141B2A),
            border = Color(0xFF243147),
            navSurface = Color(0xFF121A29),
            accent = Color(0xFF4C9AFF),
            accentStrong = Color(0xFF74B1FF),
            onAccent = Color(0xFF06101F),
        ),
    ),
    CrimsonCinema(
        id = "crimson-cinema",
        displayName = "Crimson Cinema",
        description = "Diepzwart met warme bioscooprode accenten",
        palette = DavyFlixPalette(
            background = Color(0xFF0A0A0B),
            backgroundDeep = Color(0xFF060606),
            surface = Color(0xFF0F0E0F),
            surfaceVariant = Color(0xFF141213),
            surfaceElevated = Color(0xFF1C191A),
            containerLowest = Color(0xFF050505),
            containerLow = Color(0xFF121011),
            container = Color(0xFF191617),
            containerHigh = Color(0xFF211D1F),
            containerHighest = Color(0xFF2A2527),
            groupedCell = Color(0xFF171415),
            border = Color(0xFF2C2527),
            navSurface = Color(0xFF141213),
            accent = Color(0xFFE11D2E),
            accentStrong = Color(0xFFF2404F),
            onAccent = Color(0xFFFFFFFF),
        ),
    ),
    RoyalAmethyst(
        id = "royal-amethyst",
        displayName = "Royal Amethyst",
        description = "Donker violet met zachte paarse accenten",
        palette = DavyFlixPalette(
            background = Color(0xFF0D0B14),
            backgroundDeep = Color(0xFF08070D),
            surface = Color(0xFF110F19),
            surfaceVariant = Color(0xFF15121F),
            surfaceElevated = Color(0xFF1D1929),
            containerLowest = Color(0xFF07060B),
            containerLow = Color(0xFF13111C),
            container = Color(0xFF1A1626),
            containerHigh = Color(0xFF221D31),
            containerHighest = Color(0xFF2B253D),
            groupedCell = Color(0xFF181523),
            border = Color(0xFF2B2440),
            navSurface = Color(0xFF17141F),
            accent = Color(0xFFA78BFA),
            accentStrong = Color(0xFFC4B5FD),
            onAccent = Color(0xFF120B24),
        ),
    ),
    AmberGold(
        id = "amber-gold",
        displayName = "Amber Gold",
        description = "Warm donkerbruin met gouden accenten",
        palette = DavyFlixPalette(
            background = Color(0xFF0E0C08),
            backgroundDeep = Color(0xFF090805),
            surface = Color(0xFF13110B),
            surfaceVariant = Color(0xFF17140E),
            surfaceElevated = Color(0xFF1F1B13),
            containerLowest = Color(0xFF080705),
            containerLow = Color(0xFF15130D),
            container = Color(0xFF1C1912),
            containerHigh = Color(0xFF252118),
            containerHighest = Color(0xFF2E291E),
            groupedCell = Color(0xFF1A1710),
            border = Color(0xFF302A1E),
            navSurface = Color(0xFF1A1710),
            accent = Color(0xFFF5A524),
            accentStrong = Color(0xFFFBBF4A),
            onAccent = Color(0xFF1A1203),
        ),
    ),
    RosePink(
        id = "rose-pink",
        displayName = "Rose Pink",
        description = "Donker pruim met zachtroze accenten",
        palette = DavyFlixPalette(
            background = Color(0xFF120A0F),
            backgroundDeep = Color(0xFF0C0609),
            surface = Color(0xFF170D13),
            surfaceVariant = Color(0xFF1B1017),
            surfaceElevated = Color(0xFF24151E),
            containerLowest = Color(0xFF0A0508),
            containerLow = Color(0xFF190E15),
            container = Color(0xFF20131B),
            containerHigh = Color(0xFF2A1923),
            containerHighest = Color(0xFF341F2C),
            groupedCell = Color(0xFF1E1119),
            border = Color(0xFF3A2230),
            navSurface = Color(0xFF1E1119),
            accent = Color(0xFFEC4899),
            accentStrong = Color(0xFFF472B6),
            onAccent = Color(0xFF2A0718),
        ),
    ),
    ;

    companion object {
        val Default = Emerald

        fun fromId(id: String?): DavyFlixThemeId = entries.firstOrNull { it.id == id } ?: Default
    }
}

/** The colours of one theme. The video players never read these: they stay black. */
data class DavyFlixPalette(
    /** Page canvas. */
    val background: Color,
    /** Darkest ground (settings, side rails). */
    val backgroundDeep: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val surfaceElevated: Color,
    val containerLowest: Color,
    val containerLow: Color,
    val container: Color,
    val containerHigh: Color,
    val containerHighest: Color,
    /** Grouped settings rows. */
    val groupedCell: Color,
    /** Hairlines between rows and around inset controls. */
    val border: Color,
    /** Bottom navigation capsule (phone). */
    val navSurface: Color,
    /** Primary buttons, the active tab, progress bars, focus rings. */
    val accent: Color,
    /** The accent pressed or focused. */
    val accentStrong: Color,
    /** Text and icons on the accent. */
    val onAccent: Color,
) {
    /** The soft glow around a focused or selected card. */
    val glow: Color get() = accent.copy(alpha = 0.45f)
}

/**
 * The theme on screen. Snapshot state, so every composable that reads a
 * themed colour recomposes when the profile picks another theme.
 * `DavyFlixThemeController` (davyflix/kotlin) loads and saves it.
 */
object DavyFlixThemeState {
    /** The profile's own choice. */
    var current: DavyFlixThemeId by mutableStateOf(DavyFlixThemeId.Default)

    /**
     * The holiday theme on screen, or null. While set it replaces [current]
     * for everyone; `DavyFlixHolidayController` sets and clears it.
     */
    var holiday: DavyFlixHoliday? by mutableStateOf(null)

    val palette: DavyFlixPalette get() = holiday?.palette ?: current.palette
}
