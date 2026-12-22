package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

val LocalStudioPalette = staticCompositionLocalOf { LuxuryLightPalette }

object StudioTheme {
    val colors: StudioPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalStudioPalette.current
}

private fun StudioPalette.toMaterialColorScheme(): ColorScheme = if (isLight) {
    lightColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = accentPurple,
        onTertiary = onPrimary,
        tertiaryContainer = primaryContainer,
        onTertiaryContainer = accentPurple,
        background = bg,
        onBackground = textPrimary,
        surface = surface,
        onSurface = textPrimary,
        surfaceVariant = surfaceElevated,
        onSurfaceVariant = textSecondary,
        surfaceContainerLowest = surface,
        surfaceContainerLow = bg,
        surfaceContainer = surfaceElevated,
        surfaceContainerHigh = surfaceHighest,
        surfaceContainerHighest = surfaceHighest,
        outline = border,
        outlineVariant = border.copy(alpha = 0.6f),
        error = error,
        onError = onPrimary,
        errorContainer = errorSurface,
        onErrorContainer = error
    )
} else {
    darkColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = accentPurple,
        onTertiary = onPrimary,
        tertiaryContainer = primaryContainer,
        onTertiaryContainer = accentPurple,
        background = bg,
        onBackground = textPrimary,
        surface = surface,
        onSurface = textPrimary,
        surfaceVariant = surfaceElevated,
        onSurfaceVariant = textSecondary,
        surfaceContainerLowest = bg,
        surfaceContainerLow = surface,
        surfaceContainer = surfaceElevated,
        surfaceContainerHigh = surfaceHighest,
        surfaceContainerHighest = surfaceHighest,
        outline = border,
        outlineVariant = border.copy(alpha = 0.55f),
        error = error,
        onError = bg,
        errorContainer = errorSurface,
        onErrorContainer = error
    )
}

// Commercial desktop workstation precision corners (MuseScore / Dorico / DAW)
val StudioShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(10.dp),
    extraLarge = RoundedCornerShape(14.dp)
)

@Composable
fun resolveStudioPalette(
    guiMode: AppGuiMode,
    themeAdaptationMode: ThemeAdaptationMode = ThemeAdaptationMode.LIGHT
): StudioPalette {
    if (guiMode == AppGuiMode.FALLING_NOTE) return FallingNotePalette
    val systemDark = isSystemInDarkTheme()
    return when (themeAdaptationMode) {
        ThemeAdaptationMode.AUTO -> if (systemDark) LuxuryNoirPalette else LuxuryLightPalette
        ThemeAdaptationMode.DARK -> LuxuryNoirPalette
        ThemeAdaptationMode.LIGHT -> LuxuryLightPalette
    }
}

@Composable
fun PianoStudioTheme(
    guiMode: AppGuiMode = AppGuiMode.LUXURY_NOIR,
    themeAdaptationMode: ThemeAdaptationMode = ThemeAdaptationMode.LIGHT,
    content: @Composable () -> Unit
) {
    val palette = resolveStudioPalette(guiMode = guiMode, themeAdaptationMode = themeAdaptationMode)
    CompositionLocalProvider(LocalStudioPalette provides palette) {
        MaterialTheme(
            colorScheme = palette.toMaterialColorScheme(),
            typography = StudioTypography,
            shapes = StudioShapes,
            content = content
        )
    }
}
