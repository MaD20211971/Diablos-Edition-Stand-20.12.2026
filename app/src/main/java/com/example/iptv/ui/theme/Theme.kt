package com.example.iptv.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val IptvCrimsonCharcoalScheme = darkColorScheme(
    primary = GoldPrimary,
    onPrimary = Color.Black,
    primaryContainer = DarkSurfaceElevated,
    onPrimaryContainer = GoldLight,
    secondary = AccentCyan,
    onSecondary = Color.Black,
    secondaryContainer = DarkSurface,
    onSecondaryContainer = TextPrimary,
    tertiary = AccentRose,
    onTertiary = Color.White,
    background = ObsidianBlack,
    onBackground = TextPrimary,
    surface = DarkNavyCard,
    onSurface = TextPrimary,
    surfaceVariant = DarkSurface,
    onSurfaceVariant = TextSecondary,
    outline = BorderSubtle,
    outlineVariant = BorderGlow,
    error = AccentRose,
    onError = Color.White
)

val MaDShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun MyApplicationTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = IptvCrimsonCharcoalScheme,
        typography = Typography,
        shapes = MaDShapes,
        content = content
    )
}

@Composable
fun MaDInternetTVTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = IptvCrimsonCharcoalScheme,
        typography = Typography,
        shapes = MaDShapes,
        content = content
    )
}
