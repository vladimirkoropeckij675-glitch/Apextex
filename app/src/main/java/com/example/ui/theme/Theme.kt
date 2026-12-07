package com.example.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

val ApexShapes =
  Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp),
  )

/**
 * Generates an obsidian-black Material 3 dark color scheme dynamically driven by any custom accent color.
 * Default accent is ApexMods Crimson Red (#E5192B).
 */
fun buildApexColorScheme(accentColorArgb: Int): ColorScheme {
  val accent = Color(accentColorArgb)
  val onAccent = if (accent.luminance() > 0.46f) ObsidianVoid else Color.White

  val primaryContainer = lerp(ObsidianSurfaceContainer, accent, 0.24f)
  val onPrimaryContainer = lerp(accent, Color.White, 0.72f)

  val secondary = lerp(accent, Color.White, 0.22f)
  val onSecondary = if (secondary.luminance() > 0.46f) ObsidianVoid else Color.White
  val secondaryContainer = lerp(ObsidianSurfaceHigh, accent, 0.16f)
  val onSecondaryContainer = lerp(accent, Color.White, 0.80f)

  val tertiary = lerp(accent, Color(0xFFFF8A65), 0.35f)
  val onTertiary = if (tertiary.luminance() > 0.46f) ObsidianVoid else Color.White

  val tintedSurface = lerp(ObsidianSurface, accent, 0.025f)
  val tintedSurfaceContainer = lerp(ObsidianSurfaceContainer, accent, 0.045f)
  val tintedSurfaceHigh = lerp(ObsidianSurfaceHigh, accent, 0.065f)
  val tintedOutline = lerp(ObsidianOutline, accent, 0.18f)

  return darkColorScheme(
    primary = accent,
    onPrimary = onAccent,
    primaryContainer = primaryContainer,
    onPrimaryContainer = onPrimaryContainer,
    secondary = secondary,
    onSecondary = onSecondary,
    secondaryContainer = secondaryContainer,
    onSecondaryContainer = onSecondaryContainer,
    tertiary = tertiary,
    onTertiary = onTertiary,
    background = ObsidianVoid,
    onBackground = InkPrimary,
    surface = tintedSurface,
    onSurface = InkPrimary,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLowest = ObsidianVoid,
    surfaceContainerLow = ObsidianSurfaceLow,
    surfaceContainer = tintedSurfaceContainer,
    surfaceContainerHigh = tintedSurfaceHigh,
    surfaceContainerHighest = ObsidianSurfaceHighest,
    outline = tintedOutline,
    outlineVariant = ObsidianOutlineVariant,
    error = SignalError,
    onError = Color.White,
  )
}

@Composable
fun ApexTexTheme(
  accentColorArgb: Int = DEFAULT_APEX_RED_ARGB,
  content: @Composable () -> Unit,
) {
  val colorScheme = remember(accentColorArgb) { buildApexColorScheme(accentColorArgb) }
  MaterialTheme(
    colorScheme = colorScheme,
    typography = ApexTypography,
    shapes = ApexShapes,
    content = content,
  )
}
