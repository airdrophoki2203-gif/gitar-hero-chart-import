package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val BeatMp3ColorScheme = darkColorScheme(
    primary = NeonCyan,
    onPrimary = StageObsidian,
    primaryContainer = NeonCyanDim,
    onPrimaryContainer = TextPrimary,
    secondary = NeonMagenta,
    onSecondary = TextPrimary,
    secondaryContainer = Color(0xFF4F0E2E),
    onSecondaryContainer = TextPrimary,
    tertiary = NeonViolet,
    onTertiary = TextPrimary,
    background = StageObsidian,
    onBackground = TextPrimary,
    surface = StageAbyss,
    onSurface = TextPrimary,
    surfaceVariant = StageSurface,
    onSurfaceVariant = TextSecondary,
    outline = StageBorder,
    outlineVariant = StageSurfaceHigh,
    error = LaneRed,
    onError = TextPrimary,
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun BeatMp3Theme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = BeatMp3ColorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
