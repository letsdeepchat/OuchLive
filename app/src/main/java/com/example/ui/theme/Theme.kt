package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

private val DarkScheme = darkColorScheme(
    primary = Violet500,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF3B1F7A),
    onPrimaryContainer = Color(0xFFEDE7FF),
    secondary = Violet400,
    onSecondary = Violet900,
    secondaryContainer = Color(0xFF2C2440),
    onSecondaryContainer = Color(0xFFE6DEFF),
    tertiary = Fuchsia600,
    onTertiary = Color.White,
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainerLowest = Color(0xFF0A090E),
    surfaceContainerLow = Color(0xFF131219),
    surfaceContainer = DarkSurface,
    surfaceContainerHigh = Color(0xFF1C1A24),
    surfaceContainerHighest = DarkSurfaceVariant,
    outline = DarkOutline,
    outlineVariant = Color(0xFF2B2836),
    error = Danger,
    onError = Color.White
)

private val LightScheme = lightColorScheme(
    primary = Violet600,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEDE7FF),
    onPrimaryContainer = Violet900,
    secondary = Violet500,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE9E3FB),
    onSecondaryContainer = Violet900,
    tertiary = Fuchsia600,
    onTertiary = Color.White,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFAFAFD),
    surfaceContainer = Color(0xFFF3F2F8),
    surfaceContainerHigh = Color(0xFFEDECF4),
    surfaceContainerHighest = LightSurfaceVariant,
    outline = LightOutline,
    outlineVariant = Color(0xFFE2E0EC),
    error = Danger,
    onError = Color.White
)

/** Colours that Material's scheme has no slot for. */
@Immutable
data class OuchColors(
    val dark: Boolean,
    val peerBubble: Color,
    val onPeerBubble: Color,
    val chatBackground: Color
)

val LocalOuchColors = staticCompositionLocalOf {
    OuchColors(false, LightPeerBubble, LightOnSurface, LightBackground)
}

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val extra = if (darkTheme) {
        OuchColors(true, DarkPeerBubble, DarkOnSurface, Color(0xFF0B0A10))
    } else {
        OuchColors(false, LightPeerBubble, LightOnSurface, Color(0xFFF1EFF7))
    }
    CompositionLocalProvider(LocalOuchColors provides extra) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkScheme else LightScheme,
            typography = Typography,
            content = content
        )
    }
}
