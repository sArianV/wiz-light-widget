package com.sarianv.wizlight.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Mismos colores oscuros y acento amarillo que la app de escritorio. */
object WizColors {
    val Background = Color(0xFF1E1E20)
    val Card = Color(0xFF2C2C2E)
    val Popup = Color(0xFF242424)
    val Track = Color(0xFF3A3A3C)
    val Accent = Color(0xFFFFC857)
    val AccentSoft = Color(0xFFFFD98C)
    val TextPrimary = Color(0xFFF5F5F7)
    val TextMuted = Color(0xFF8A8A8E)
    val Danger = Color(0xFFFF6B6B)
}

private val DarkScheme = darkColorScheme(
    primary = WizColors.Accent,
    onPrimary = Color(0xFF1A1A1A),
    background = WizColors.Background,
    onBackground = WizColors.TextPrimary,
    surface = WizColors.Card,
    onSurface = WizColors.TextPrimary,
    surfaceVariant = WizColors.Track,
    onSurfaceVariant = WizColors.TextMuted,
    outline = WizColors.Track,
    error = WizColors.Danger,
)

@Composable
fun WizTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkScheme, content = content)
}
