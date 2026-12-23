package com.example.tvlight.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val StandardCrimsonCharcoalColorScheme = darkColorScheme(
    primary = TvElectricCyan,
    onPrimary = TvOnPrimaryDark,
    primaryContainer = Color(0xFF332900),
    onPrimaryContainer = TvTextPrimary,
    secondary = TvGoldenFocus,
    onSecondary = TvOnPrimaryDark,
    secondaryContainer = TvSurfaceCard,
    onSecondaryContainer = TvTextPrimary,
    tertiary = TvCoralAlert,
    onTertiary = Color.White,
    background = TvDarkBlueBackground,
    onBackground = TvTextPrimary,
    surface = TvSurfaceNavy,
    onSurface = TvTextPrimary,
    surfaceVariant = TvSurfaceCard,
    onSurfaceVariant = TvTextSecondary,
    outline = TvBrightSky,
    outlineVariant = Color(0xFF3E3832)
)

private val UltraContrastCrimsonCharcoalColorScheme = darkColorScheme(
    primary = Color(0xFFFFEA00),
    onPrimary = Color(0xFF000000),
    primaryContainer = Color(0xFF3B080D),
    onPrimaryContainer = Color(0xFFFFFFFF),
    secondary = Color(0xFFFFD000),
    onSecondary = Color(0xFF000000),
    secondaryContainer = Color(0xFF1A1A1A),
    onSecondaryContainer = Color(0xFFFFFFFF),
    tertiary = Color(0xFFFF3B30),
    onTertiary = Color(0xFF000000),
    background = TvUltraDarkBackground,
    onBackground = Color(0xFFFFFFFF),
    surface = TvUltraCard,
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF202020),
    onSurfaceVariant = Color(0xFFFFFFFF),
    outline = Color(0xFFFFEA00),
    outlineVariant = Color(0xFFFF3B30)
)

@Composable
fun TvLightTheme(
    highContrast: Boolean = false,
    largeText: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (highContrast) {
        UltraContrastCrimsonCharcoalColorScheme
    } else {
        StandardCrimsonCharcoalColorScheme
    }
    val scale = if (largeText) 1.16f else 1.0f

    MaterialTheme(
        colorScheme = colorScheme,
        typography = buildTvTypography(scale),
        content = content
    )
}
