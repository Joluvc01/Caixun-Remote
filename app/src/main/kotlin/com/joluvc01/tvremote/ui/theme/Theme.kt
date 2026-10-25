package com.joluvc01.tvremote.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8AB4F8),
    onPrimary = Color(0xFF0B1B33),
    primaryContainer = Color(0xFF1F3A5F),
    onPrimaryContainer = Color(0xFFD6E3FF),
    secondary = Color(0xFF7FD1C1),
    onSecondary = Color(0xFF00382F),
    secondaryContainer = Color(0xFF1D4A43),
    onSecondaryContainer = Color(0xFF9DF2E0),
    tertiary = Color(0xFFF2C46B),
    onTertiary = Color(0xFF3D2E00),
    background = Color(0xFF0E1116),
    onBackground = Color(0xFFE3E6EB),
    surface = Color(0xFF141922),
    onSurface = Color(0xFFE3E6EB),
    surfaceVariant = Color(0xFF1E2530),
    onSurfaceVariant = Color(0xFFB8C0CC),
    outline = Color(0xFF3A4350),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)

@Composable
fun CaixunTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        typography = Typography(),
        content = content,
    )
}
