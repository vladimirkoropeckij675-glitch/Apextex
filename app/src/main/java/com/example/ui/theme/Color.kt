package com.example.ui.theme

import androidx.compose.ui.graphics.Color

const val DEFAULT_APEX_RED_ARGB: Int = 0xFFE5192B.toInt()

// Core Obsidian Black studio surfaces
val ObsidianVoid = Color(0xFF09090B)
val ObsidianSurface = Color(0xFF101014)
val ObsidianSurfaceLow = Color(0xFF141419)
val ObsidianSurfaceContainer = Color(0xFF191920)
val ObsidianSurfaceHigh = Color(0xFF21212A)
val ObsidianSurfaceHighest = Color(0xFF2B2B36)
val ObsidianOutline = Color(0xFF343442)
val ObsidianOutlineVariant = Color(0xFF24242E)

// Crisp typography tones
val InkPrimary = Color(0xFFF6F6F9)
val InkSecondary = Color(0xFFB4B4C2)
val InkMuted = Color(0xFF7B7B8B)

// Semantic feedback tones
val SignalSuccess = Color(0xFF22C55E)
val SignalWarning = Color(0xFFF59E0B)
val SignalError = Color(0xFFFF4557)

data class AccentPreset(
  val name: String,
  val argb: Int,
)

val APEX_ACCENT_PRESETS =
  listOf(
    AccentPreset("Apex Crimson", DEFAULT_APEX_RED_ARGB),
    AccentPreset("Blood Ember", 0xFFFF3D00.toInt()),
    AccentPreset("Cyber Cyan", 0xFF00D4FF.toInt()),
    AccentPreset("Venom Green", 0xFF00E676.toInt()),
    AccentPreset("Solar Gold", 0xFFFFB300.toInt()),
    AccentPreset("Ultra Violet", 0xFFA855F7.toInt()),
    AccentPreset("Hyper Magenta", 0xFFFF1E8E.toInt()),
    AccentPreset("Cobalt Pulse", 0xFF2979FF.toInt()),
  )
