package com.vortex.lifeline.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Deep-ocean palette: dark teal gradient, frosted glass, neon green accent. */
object Ocean {
    val Deep = Color(0xFF06151E)
    val Mid = Color(0xFF0A2A38)
    val Teal = Color(0xFF0E4757)
    val Green = Color(0xFF00E676)
    val Red = Color(0xFFFF5252)
    val Amber = Color(0xFFFFC53D)
    val Cyan = Color(0xFF4DD0E1)
    val GlassFill = Color(0x1AFFFFFF)
    val GlassEdge = Color(0x2EFFFFFF)
    val Dim = Color(0xB3FFFFFF)
}

private val scheme = darkColorScheme(
    primary = Ocean.Green,
    onPrimary = Color(0xFF002111),
    secondary = Ocean.Cyan,
    background = Ocean.Deep,
    onBackground = Color.White,
    surface = Ocean.Mid,
    onSurface = Color.White,
    surfaceVariant = Color(0xFF123A48),
    onSurfaceVariant = Ocean.Dim,
    error = Ocean.Red,
    outline = Color(0x66FFFFFF),
    outlineVariant = Color(0x33FFFFFF),
    secondaryContainer = Color(0x4000E676),
    onSecondaryContainer = Color.White,
    surfaceContainerHigh = Color(0xFF0F3140),
    surfaceContainerHighest = Color(0xFF123A48),
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(24.dp),
    large = RoundedCornerShape(28.dp),
)

@Composable
fun LifeLineTheme(content: @Composable () -> Unit) {
    // Always dark: the look depends on the ocean gradient, and it is easier on the eyes at night.
    MaterialTheme(colorScheme = scheme, shapes = shapes, content = content)
}
