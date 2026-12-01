package com.multitrack.streamplayer.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkStreamColors = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF06131F),
    primaryContainer = Color(0xFF0C2D48),
    onPrimaryContainer = Color(0xFFBAE6FD),
    secondary = Color(0xFF94A3B8),
    onSecondary = Color(0xFF0F172A),
    background = Color(0xFF0B0E14),
    onBackground = Color(0xFFE6EDF3),
    surface = Color(0xFF131822),
    onSurface = Color(0xFFE6EDF3),
    surfaceVariant = Color(0xFF1C2331),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF2B3548),
    error = Color(0xFFF87171),
    onError = Color(0xFF2B0A0A)
)

@Composable
fun MultiTrackStreamTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkStreamColors,
        content = content
    )
}
