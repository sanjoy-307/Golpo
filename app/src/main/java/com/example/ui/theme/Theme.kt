package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightColors = lightColorScheme(
    primary = StudioMarigoldDark,
    onPrimary = Color.White,
    primaryContainer = StudioMarigoldSoft,
    onPrimaryContainer = Color(0xFF3E1C00),
    secondary = StudioIndigoBright,
    onSecondary = Color.White,
    secondaryContainer = StudioIndigoSoft,
    onSecondaryContainer = StudioIndigo,
    tertiary = StudioTeal,
    onTertiary = Color.White,
    tertiaryContainer = StudioTealSoft,
    onTertiaryContainer = Color(0xFF00382F),
    background = CreamBackground,
    onBackground = InkOnLight,
    surface = WarmSurface,
    onSurface = InkOnLight,
    surfaceVariant = WarmSurfaceVariant,
    onSurfaceVariant = MutedOnLight,
    outline = OutlineLight,
    error = StudioCoral,
    onError = Color.White
)

private val DarkColors = darkColorScheme(
    primary = StudioMarigold,
    onPrimary = Color(0xFF2D1200),
    primaryContainer = Color(0xFF5A2D06),
    onPrimaryContainer = StudioMarigoldSoft,
    secondary = Color(0xFFA9A0FF),
    onSecondary = Color(0xFF1E145A),
    secondaryContainer = Color(0xFF2F286E),
    onSecondaryContainer = StudioIndigoSoft,
    tertiary = Color(0xFF4CD6C2),
    onTertiary = Color(0xFF003730),
    tertiaryContainer = Color(0xFF0D4E44),
    onTertiaryContainer = StudioTealSoft,
    background = NightBackground,
    onBackground = InkOnDark,
    surface = NightSurface,
    onSurface = InkOnDark,
    surfaceVariant = NightSurfaceVariant,
    onSurfaceVariant = MutedOnDark,
    outline = OutlineDark,
    error = Color(0xFFFF7A8A),
    onError = Color(0xFF4A0010)
)

val GolpokarShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun GolpokarTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors
    MaterialTheme(
        colorScheme = colorScheme,
        typography = GolpokarTypography,
        shapes = GolpokarShapes,
        content = content
    )
}
