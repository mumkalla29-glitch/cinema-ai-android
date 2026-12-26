package com.cinemaai.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val CinemaBg = Color(0xFF0B0D10)
val CinemaSurface = Color(0xFF12161C)
val CinemaSurfaceElev = Color(0xFF181D26)
val CinemaBorder = Color(0x18FFFFFF)
val CinemaBorderStrong = Color(0x28FFFFFF)
val CinemaAccent = Color(0xFFE8A838)
val CinemaAccentBright = Color(0xFFF5BC54)
val CinemaText = Color(0xFFF3F4F6)
val CinemaMuted = Color(0xFF9AA5B5)
val CinemaSuccess = Color(0xFF34D399)
val CinemaDanger = Color(0xFFF87171)

private val CinemaColorScheme = darkColorScheme(
    primary = CinemaAccent,
    onPrimary = Color(0xFF111317),
    background = CinemaBg,
    onBackground = CinemaText,
    surface = CinemaSurface,
    onSurface = CinemaText,
    surfaceVariant = CinemaSurfaceElev,
    onSurfaceVariant = CinemaMuted,
    error = CinemaDanger,
    outline = CinemaBorderStrong
)

@Composable
fun CinemaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CinemaColorScheme,
        content = content
    )
}
