package org.siloserver.silo.tv.ui.theme

import androidx.compose.ui.graphics.Color

// DavyFlix: the page, surface, focus and accent tokens follow the profile's theme
// (davyflix/kotlin-shared/.../theme/DavyFlixPalette.kt). The player draws its own black.
private val davyFlixPalette get() = eu.dragowing.davyflix.theme.DavyFlixThemeState.palette

// tvOS monochrome palette — mirrors iOS Plezy OLED Dark with white-at-opacity for
// every accent. Token names from the legacy lavender palette are kept so existing
// consumers compile unchanged; values now resolve to tvOS-faithful tones.

val SiloPrimary: Color get() = davyFlixPalette.accent // DavyFlix: theme accent
val SiloOnSurface = Color(0xFFEDEDED)
// 0.75 (was 0.60): 10-ft legibility floor for supporting text — audit 2026-07-20.
val SiloSecondaryText = Color(0xFFEDEDED).copy(alpha = 0.75f)

val DarkBackground: Color get() = davyFlixPalette.background // DavyFlix: theme
val DarkSurface: Color get() = davyFlixPalette.surface // DavyFlix: theme
val DarkSurfaceVariant: Color get() = davyFlixPalette.surfaceVariant // DavyFlix: theme
val DarkSurfaceElevated: Color get() = davyFlixPalette.surfaceElevated // DavyFlix: theme

val DarkOnBackground = SiloOnSurface
val DarkOnSurface = SiloOnSurface
val DarkOnSurfaceVariant = SiloSecondaryText
val DarkOnPrimary: Color get() = davyFlixPalette.onAccent // DavyFlix: theme

val ErrorRed = Color(0xFFB00020)
val SuccessGreen = Color(0xFF34C759)

val DarkOutline = Color.White.copy(alpha = 0.12f)
val DarkOutlineVariant = Color.White.copy(alpha = 0.08f)
val Scrim = Color(0xFF000000)

// Focus signature — tvOS uses a white-on-white card style with a soft shadow.
val FocusedContainer: Color get() = davyFlixPalette.accent // DavyFlix: focused buttons in the theme accent
val FocusedContent: Color get() = davyFlixPalette.onAccent // DavyFlix: theme
val SelectedContainer = Color.White.copy(alpha = 0.12f)
val SubtleSurface = Color.White.copy(alpha = 0.08f)
val ElevatedSurface: Color get() = DarkSurfaceElevated.copy(alpha = 0.80f) // DavyFlix: theme

val HeroIndicatorInactive = Color.White.copy(alpha = 0.32f)

// Skyline top-bar capsule chrome — mirrors `siloChromeSelectedFill` /
// `siloChromeSelectedBorder` in iOS `Theme/Colors.swift`. The focused
// capsule inverts to a solid `SiloOnSurface` fill (white-on-background);
// a selected-but-unfocused tab carries only this low-alpha chrome.
val ChromeSelectedFill: Color get() = davyFlixPalette.accent.copy(alpha = 0.18f) // DavyFlix: active tab tint
val ChromeSelectedBorder: Color get() = davyFlixPalette.accent.copy(alpha = 0.40f) // DavyFlix: active tab edge

// Legacy lavender accent collapses to monochrome white-at-opacity. tvOS does not
// use a chromatic accent — focus state is the lift+glow, progress is white-on-white.
val AccentLavender: Color get() = davyFlixPalette.accent // DavyFlix: focus borders in the theme accent
val AccentLavenderSoft = Color.White.copy(alpha = 0.40f)
val AccentLavenderMuted = Color.White.copy(alpha = 0.15f)

// 0.28 (was 0.08, invisible on OLED black): focus glow must read at 10 ft.
val SiloBlueGlow: Color get() = davyFlixPalette.glow // DavyFlix: focus glow in the theme accent
val SiloBlueBorderIdle = Color.White.copy(alpha = 0.16f)

// Hero scrim — tvOS detail hero uses a 4-stop horizontal-then-vertical fade.
val HeroScrimTop = Color(0x00000000)
val HeroScrimMid: Color get() = davyFlixPalette.background.copy(alpha = 0.40f) // DavyFlix: fade into the theme
val HeroScrimLower: Color get() = davyFlixPalette.background.copy(alpha = 0.78f) // DavyFlix: fade into the theme
val HeroScrimBottom: Color get() = davyFlixPalette.background.copy(alpha = 0.97f) // DavyFlix: fade into the theme

val RailGradientStart: Color get() = davyFlixPalette.background.copy(alpha = 0.90f) // DavyFlix: theme
val RailGradientEnd = Color(0x00000000)

val CardShadowColor = Color.Black.copy(alpha = 0.55f)

val StageLightStrong = Color.White.copy(alpha = 0.15f)
val StageLightSoft = Color.White.copy(alpha = 0.08f)

// Backwards-compatible aliases — name retained, value remapped to tvOS tones.
val SiloBlue = SiloOnSurface
val SiloBlueLight = SiloOnSurface
val SiloBlueDark = SiloSecondaryText

/**
 * A box set card's sleeves, from the web's `surface-raised`, `surface-hover`
 * and `border`; the TV theme has no surface tokens that close to them.
 */
val BoxSetSleeves = org.siloserver.silo.common.ui.components.BoxSetSleeveColors(
    back = Color(0xFF28282E),
    front = Color(0xFF232328),
    border = Color(0xFF28282E),
)
