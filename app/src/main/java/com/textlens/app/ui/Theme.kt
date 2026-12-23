package com.textlens.app.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object Palette {
    val Background = Color(0xFFF7F8FA)
    val Surface = Color(0xFFFFFFFF)
    val SurfaceMuted = Color(0xFFEFF1F5)
    val Outline = Color(0xFFE3E6EC)
    val Ink = Color(0xFF1F2937)
    val InkMuted = Color(0xFF6B7280)
    val Accent = Color(0xFF4F6BED)
    val AccentSoft = Color(0xFFE8ECFD)
    val Edited = Color(0xFF10B981)
    val Selected = Color(0xFFF59E0B)
}

private val colors = lightColorScheme(
    primary = Palette.Ink,
    onPrimary = Color.White,
    primaryContainer = Palette.SurfaceMuted,
    onPrimaryContainer = Palette.Ink,
    secondary = Palette.Accent,
    onSecondary = Color.White,
    secondaryContainer = Palette.AccentSoft,
    onSecondaryContainer = Palette.Accent,
    tertiary = Palette.Accent,
    background = Palette.Background,
    onBackground = Palette.Ink,
    surface = Palette.Surface,
    onSurface = Palette.Ink,
    surfaceVariant = Palette.SurfaceMuted,
    onSurfaceVariant = Palette.InkMuted,
    surfaceContainerLowest = Palette.Surface,
    surfaceContainerLow = Palette.Surface,
    surfaceContainer = Palette.Surface,
    surfaceContainerHigh = Palette.Surface,
    surfaceContainerHighest = Palette.SurfaceMuted,
    outline = Palette.Outline,
    outlineVariant = Palette.Outline,
    inverseSurface = Palette.Ink,
    inverseOnSurface = Color.White,
)

private val base = Typography()

private val typography = base.copy(
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 24.sp, letterSpacing = (-0.2).sp),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 20.sp, letterSpacing = (-0.2).sp),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
    bodyMedium = base.bodyMedium.copy(lineHeight = 21.sp),
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

val ChipTextStyle = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium)

/** Light, minimal theme used everywhere (independent of the system wallpaper colors). */
@Composable
fun TextLensTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = typography, shapes = shapes, content = content)
}
