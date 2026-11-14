package com.example.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// OuchLive's violet identity. The same accent family is used in light and dark mode.
val Violet300 = Color(0xFFC4B5FD)
val Violet400 = Color(0xFFA78BFA)
val Violet500 = Color(0xFF8B5CF6)
val Violet600 = Color(0xFF7C3AED)
val Violet700 = Color(0xFF6D28D9)
val Violet900 = Color(0xFF2E1065)
val Purple500 = Color(0xFFA855F7)
val Fuchsia600 = Color(0xFFC026D3)
val Danger = Color(0xFFE5484D)
val Success = Color(0xFF22C55E)

// Light: clean off-white / slate surfaces with high-contrast dark text.
val LightBackground = Color(0xFFF6F6FB)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFEEEDF5)
val LightOutline = Color(0xFFCBC8D9)
val LightOnSurface = Color(0xFF16141F)
val LightOnSurfaceVariant = Color(0xFF55526A)
val LightPeerBubble = Color(0xFFFFFFFF)

// Dark: deep charcoal / obsidian surfaces with crisp light text and luminous violet accents.
val DarkBackground = Color(0xFF0D0C12)
val DarkSurface = Color(0xFF16151D)
val DarkSurfaceVariant = Color(0xFF221F2C)
val DarkOutline = Color(0xFF3A3648)
val DarkOnSurface = Color(0xFFF1EFF8)
val DarkOnSurfaceVariant = Color(0xFFB4AFC7)
val DarkPeerBubble = Color(0xFF26232F)

/** The signature gradient: primary buttons, selected chips, my chat bubbles' accents. */
val VioletGradient = Brush.linearGradient(listOf(Violet600, Purple500))
val VioletGradientVertical = Brush.verticalGradient(listOf(Violet700, Violet500))
