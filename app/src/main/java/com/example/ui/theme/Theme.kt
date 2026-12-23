package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val KoolTvCinemaColorScheme = darkColorScheme(
    primary = CinemaCrimson,
    onPrimary = Color.White,
    primaryContainer = CinemaCrimsonContainer,
    onPrimaryContainer = CinemaCrimsonOnContainer,
    secondary = ChampagneGold,
    onSecondary = Color.Black,
    secondaryContainer = ChampagneGoldContainer,
    onSecondaryContainer = ChampagneGoldOnContainer,
    tertiary = RoseCoral,
    onTertiary = Color.White,
    background = CharcoalBg,
    onBackground = TextIvory,
    surface = CharcoalSurface,
    onSurface = TextIvory,
    surfaceVariant = CharcoalCard,
    onSurfaceVariant = TextWarmGray,
    surfaceContainerLowest = CharcoalBg,
    surfaceContainerLow = CharcoalSurface,
    surfaceContainer = CharcoalCard,
    surfaceContainerHigh = CharcoalElevated,
    surfaceContainerHighest = Color(0xFF2C2C2C),
    outline = CharcoalBorder,
    outlineVariant = Color(0xFF2B2724),
    error = LivePulseRed,
    onError = Color.White,
    errorContainer = Color(0xFF47080D),
    onErrorContainer = Color(0xFFFFE5E5)
)

private val KoolTvShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun KoolTVTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = KoolTvCinemaColorScheme,
        typography = Typography,
        shapes = KoolTvShapes,
        content = content
    )
}
