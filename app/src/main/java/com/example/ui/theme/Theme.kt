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

private val DarkColorScheme = darkColorScheme(
    primary = CoralPulse,
    onPrimary = Color.White,
    primaryContainer = CoralContainer,
    onPrimaryContainer = CoralOnContainer,
    secondary = AmberSpark,
    onSecondary = Color(0xFF1A1200),
    secondaryContainer = AmberContainer,
    onSecondaryContainer = AmberOnContainer,
    tertiary = VioletStage,
    onTertiary = Color.White,
    tertiaryContainer = VioletContainer,
    onTertiaryContainer = VioletOnContainer,
    background = StudioObsidian,
    onBackground = TextPrimaryDark,
    surface = StudioSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = StudioSurfaceHigh,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = StudioObsidian,
    surfaceContainerLow = StudioSurface,
    surfaceContainer = StudioSurfaceHigh,
    surfaceContainerHigh = StudioSurfaceHighest,
    outline = StudioOutline,
    outlineVariant = StudioOutline.copy(alpha = 0.55f),
    error = Color(0xFFFF6B6B),
    onError = Color.White
)

private val LightColorScheme = lightColorScheme(
    primary = CoralLight,
    onPrimary = Color.White,
    primaryContainer = CoralLightContainer,
    onPrimaryContainer = CoralLightOnContainer,
    secondary = AmberLight,
    onSecondary = Color.White,
    secondaryContainer = AmberLightContainer,
    onSecondaryContainer = AmberLightOnContainer,
    tertiary = VioletLight,
    onTertiary = Color.White,
    tertiaryContainer = VioletLightContainer,
    onTertiaryContainer = VioletLightOnContainer,
    background = LightCanvas,
    onBackground = TextPrimaryLight,
    surface = LightSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = LightSurfaceHigh,
    onSurfaceVariant = TextSecondaryLight,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = LightCanvas,
    surfaceContainer = LightSurfaceHigh,
    surfaceContainerHigh = Color(0xFFE9E4F2),
    outline = LightOutline,
    outlineVariant = LightOutline.copy(alpha = 0.65f),
    error = Color(0xFFD32F2F),
    onError = Color.White
)

val ReelForgeShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun ReelForgeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = ReelForgeTypography,
        shapes = ReelForgeShapes,
        content = content
    )
}
