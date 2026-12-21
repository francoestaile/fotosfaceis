package com.francoestaile.fotosfaceis.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB300),
    onPrimary = Color(0xFF1B1D22),
    primaryContainer = Color(0xFF4A3800),
    onPrimaryContainer = Color(0xFFFFE08A),
    secondary = Color(0xFF8FD3C7),
    onSecondary = Color(0xFF0B2B27),
    background = Color(0xFF0E0F12),
    onBackground = Color(0xFFECEDEF),
    surface = Color(0xFF16181D),
    onSurface = Color(0xFFECEDEF),
    surfaceVariant = Color(0xFF23262E),
    onSurfaceVariant = Color(0xFFC4C7CF),
    outline = Color(0xFF8B909A),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF2B0A0A),
)

@Composable
fun FotosFaceisTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        content = content,
    )
}
