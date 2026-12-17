package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * Global visual mode selectable in Settings:
 * - [LUXURY_NOIR] (Default): Dark Charcoal, subtle Midnight Purple & Brushed Champagne Gold identity.
 * - [FALLING_NOTE]: Snowy Porcelain Paper, Crisp Jet Ink & Festive Falling Note style.
 */
enum class AppGuiMode(
    val label: String,
    val badge: String,
    val subtitle: String
) {
    LUXURY_NOIR(
        label = "GUI 1 · Studio Noir",
        badge = "Default",
        subtitle = "Dark charcoal, midnight purple & champagne gold"
    ),
    FALLING_NOTE(
        label = "GUI 2 · Falling Note",
        badge = "Noel & Ink",
        subtitle = "Porcelain paper, ink capsules & falling sparks"
    )
}

enum class ThemeAdaptationMode(
    val label: String
) {
    AUTO("Auto"),
    DARK("Dark"),
    LIGHT("Light")
}

@Immutable
data class StudioPalette(
    val guiMode: AppGuiMode,
    val isLight: Boolean,
    val bg: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceHighest: Color,
    val border: Color,
    val hairlineAccent: Color,
    val glassTint: Color,
    val heroTop: Color,
    val heroBottom: Color,

    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,

    val secondary: Color,
    val onSecondary: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,

    val accentPurple: Color,

    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val error: Color,
    val errorSurface: Color,
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningSurface: Color,

    // Stage & Piano Keybed
    val stageBgTop: Color,
    val stageBgMid: Color,
    val stageBgBot: Color,
    val keybedBg: Color,
    val rightHand: Color,
    val rightHandHighlight: Color,
    val rightHandDeep: Color,
    val leftHand: Color,
    val leftHandHighlight: Color,
    val leftHandDeep: Color,
    val feltTop: Color,
    val feltMid: Color,
    val feltBot: Color,
    val pedalBarTop: Color,
    val pedalBarBot: Color
)

/**
 * GUI 1 (Default): Dark Charcoal, Subtle Midnight Purple & Brushed Champagne Gold (Dorico/MuseScore Pro palette).
 */
val LuxuryNoirPalette = StudioPalette(
    guiMode = AppGuiMode.LUXURY_NOIR,
    isLight = false,
    bg = Color(0xFF0A0B10),
    surface = Color(0xFF12131B),
    surfaceElevated = Color(0xFF191A25),
    surfaceHighest = Color(0xFF222332),
    border = Color(0xFF2E2F42),
    hairlineAccent = Color(0xFF8C7242),
    glassTint = Color(0xF2101119),
    heroTop = Color(0xFF191626),
    heroBottom = Color(0xFF0A0B10),

    primary = Color(0xFFF3EFE6),
    onPrimary = Color(0xFF090A0E),
    primaryContainer = Color(0xFF231E36),
    onPrimaryContainer = Color(0xFFF6F2EA),

    secondary = Color(0xFFDEC186),
    onSecondary = Color(0xFF090A0E),
    secondaryContainer = Color(0xFF2B2214),
    onSecondaryContainer = Color(0xFFFDE9C2),

    accentPurple = Color(0xFF8E7AD6),

    textPrimary = Color(0xFFF5F3EE),
    textSecondary = Color(0xFFB7B9C7),
    textMuted = Color(0xFF7B7F91),
    error = Color(0xFFEF6C6C),
    errorSurface = Color(0xFF2B1419),
    success = Color(0xFF56D89B),
    successContainer = Color(0xFF11291F),
    warning = Color(0xFFF2B84B),
    warningSurface = Color(0xFF2E2311),

    stageBgTop = Color(0xFF07080D),
    stageBgMid = Color(0xFF0E0E17),
    stageBgBot = Color(0xFF08090E),
    keybedBg = Color(0xFF08090D),
    rightHand = Color(0xFFDFBF7E),
    rightHandHighlight = Color(0xFFFFF1CB),
    rightHandDeep = Color(0xFF9C782E),
    leftHand = Color(0xFF9992D8),
    leftHandHighlight = Color(0xFFD9D5FF),
    leftHandDeep = Color(0xFF5A538F),
    feltTop = Color(0xFF7C1826),
    feltMid = Color(0xFF490B14),
    feltBot = Color(0xFF180306),
    pedalBarTop = Color(0xFF171822),
    pedalBarBot = Color(0xFF0D0E14)
)

/**
 * Automatic Daylight Atelier counterpart for GUI 1 when system light mode or Light adaptation is active.
 */
val LuxuryLightPalette = StudioPalette(
    guiMode = AppGuiMode.LUXURY_NOIR,
    isLight = true,
    bg = Color(0xFFF4F3EF),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFECEAE3),
    surfaceHighest = Color(0xFFE0DDD3),
    border = Color(0xFFC9C4B8),
    hairlineAccent = Color(0xFFA07E3D),
    glassTint = Color(0xF5FFFFFF),
    heroTop = Color(0xFFEDEAF3),
    heroBottom = Color(0xFFF4F3EF),

    primary = Color(0xFF1A1924),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE5E0F2),
    onPrimaryContainer = Color(0xFF2C234B),

    secondary = Color(0xFF9E782D),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF6ECD7),
    onSecondaryContainer = Color(0xFF533B0E),

    accentPurple = Color(0xFF6B56B8),

    textPrimary = Color(0xFF16171F),
    textSecondary = Color(0xFF494D5C),
    textMuted = Color(0xFF75798A),
    error = Color(0xFFC43A42),
    errorSurface = Color(0xFFFBE9EA),
    success = Color(0xFF1D7D4C),
    successContainer = Color(0xFFE2F3E9),
    warning = Color(0xFFB5760D),
    warningSurface = Color(0xFFFBF0DA),

    stageBgTop = Color(0xFFECEAE3),
    stageBgMid = Color(0xFFF7F6F2),
    stageBgBot = Color(0xFFE5E2D9),
    keybedBg = Color(0xFFDCD8CE),
    rightHand = Color(0xFFC69335),
    rightHandHighlight = Color(0xFFFCE2A6),
    rightHandDeep = Color(0xFF7B5716),
    leftHand = Color(0xFF5C4EA3),
    leftHandHighlight = Color(0xFFB6ACEA),
    leftHandDeep = Color(0xFF392F6E),
    feltTop = Color(0xFF8C1B28),
    feltMid = Color(0xFF590D16),
    feltBot = Color(0xFF280509),
    pedalBarTop = Color(0xFFFFFFFF),
    pedalBarBot = Color(0xFFE6E3DA)
)

/**
 * GUI 2: Snowy Porcelain Paper, Crisp Ink Outlines & Festive Emerald/Crimson accents.
 */
val FallingNotePalette = StudioPalette(
    guiMode = AppGuiMode.FALLING_NOTE,
    isLight = true,
    bg = Color(0xFFF7F8FB),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFEEF1F6),
    surfaceHighest = Color(0xFFE3E7F0),
    border = Color(0xFFCBD2DF),
    hairlineAccent = Color(0xFF23262F),
    glassTint = Color(0xF5FFFFFF),
    heroTop = Color(0xFFFFFFFF),
    heroBottom = Color(0xFFEDF1F7),

    primary = Color(0xFF181A22),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE3F4EA),
    onPrimaryContainer = Color(0xFF146C3B),

    secondary = Color(0xFFC92B3D),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFCE8EB),
    onSecondaryContainer = Color(0xFF9A1B2A),

    accentPurple = Color(0xFF5D4EA6),

    textPrimary = Color(0xFF151821),
    textSecondary = Color(0xFF4C5364),
    textMuted = Color(0xFF7B8294),
    error = Color(0xFFC92B3D),
    errorSurface = Color(0xFFFCE8EB),
    success = Color(0xFF1E8449),
    successContainer = Color(0xFFE4F4EB),
    warning = Color(0xFFC0760D),
    warningSurface = Color(0xFFFDF2DB),

    stageBgTop = Color(0xFFF6F8FB),
    stageBgMid = Color(0xFFFFFFFF),
    stageBgBot = Color(0xFFF9FAFC),
    keybedBg = Color(0xFFECEFF4),
    rightHand = Color(0xFFCC3344),
    rightHandHighlight = Color(0xFFFF7A88),
    rightHandDeep = Color(0xFF9A1B2A),
    leftHand = Color(0xFF229453),
    leftHandHighlight = Color(0xFF5AD18D),
    leftHandDeep = Color(0xFF156638),
    feltTop = Color(0xFFC92B3D),
    feltMid = Color(0xFF8C1927),
    feltBot = Color(0xFF3E0A11),
    pedalBarTop = Color(0xFFFFFFFF),
    pedalBarBot = Color(0xFFECEFF5)
)

// Static Sheet Music Paper & Ink (consistent across both themes for crisp engraving legibility)
val MusicPaper = Color(0xFFFCFBF8)
val MusicPaperBorder = Color(0xFFE0E5EE)
val MusicInk = Color(0xFF0E1015)
val MusicInkSubtle = Color(0xFF545B6B)
val StudioBadgeOverlay = Color(0xCC121620)
val AccentCobalt = Color(0xFF2B6CB0)

// Default baseline aliases used by non-Composable DrawScope defaults
val StudioBg = LuxuryNoirPalette.bg
val StudioSurface = LuxuryNoirPalette.surface
val StudioSurfaceElevated = LuxuryNoirPalette.surfaceElevated
val StudioSurfaceHighest = LuxuryNoirPalette.surfaceHighest
val StudioBorder = LuxuryNoirPalette.border
val StudioHairlineGold = LuxuryNoirPalette.hairlineAccent
val StudioGlassTint = LuxuryNoirPalette.glassTint
val StudioHeroTop = LuxuryNoirPalette.heroTop
val StudioHeroBottom = LuxuryNoirPalette.heroBottom
val MuseBlue = LuxuryNoirPalette.primary
val MuseBlueBright = LuxuryNoirPalette.onPrimaryContainer
val MuseBlueContainer = LuxuryNoirPalette.primaryContainer
val ChampagneGold = LuxuryNoirPalette.secondary
val ChampagneGoldBright = LuxuryNoirPalette.onSecondaryContainer
val ChampagneGoldContainer = LuxuryNoirPalette.secondaryContainer
val StudioTextPrimary = LuxuryNoirPalette.textPrimary
val StudioTextSecondary = LuxuryNoirPalette.textSecondary
val StudioTextMuted = LuxuryNoirPalette.textMuted
val StudioError = LuxuryNoirPalette.error
val StudioErrorSurface = LuxuryNoirPalette.errorSurface
val StudioSuccess = LuxuryNoirPalette.success
val StudioSuccessContainer = LuxuryNoirPalette.successContainer
val VelvetCrimsonTop = LuxuryNoirPalette.feltTop
val VelvetCrimsonMid = LuxuryNoirPalette.feltMid
val VelvetCrimsonBottom = LuxuryNoirPalette.feltBot
val StudioKeybedBg = LuxuryNoirPalette.keybedBg
val RightHandGold = LuxuryNoirPalette.rightHand
val RightHandGoldHighlight = LuxuryNoirPalette.rightHandHighlight
val LeftHandBlue = LuxuryNoirPalette.leftHand
val LeftHandBlueHighlight = LuxuryNoirPalette.leftHandHighlight
