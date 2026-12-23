package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val NebulaColorScheme = darkColorScheme(
    primary = NebulaGold,
    onPrimary = NebulaGoldInk,
    primaryContainer = NebulaSurface2,
    onPrimaryContainer = NebulaGoldLight,
    secondary = NebulaGoldLight,
    onSecondary = NebulaGoldInk,
    secondaryContainer = NebulaSurface3,
    onSecondaryContainer = NebulaText,
    tertiary = NebulaGreen,
    onTertiary = NebulaBg,
    background = NebulaBg,
    onBackground = NebulaText,
    surface = NebulaSurface,
    onSurface = NebulaText,
    surfaceVariant = NebulaSurface2,
    onSurfaceVariant = NebulaMuted,
    outline = NebulaLine,
    outlineVariant = NebulaLine,
    error = NebulaRed,
    onError = NebulaBg
)

private val NebulaShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun NebulaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NebulaColorScheme,
        typography = NebulaTypography,
        shapes = NebulaShapes,
        content = content
    )
}
