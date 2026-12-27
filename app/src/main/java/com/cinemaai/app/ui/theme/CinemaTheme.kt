package com.cinemaai.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val CinemaBg = Color(0xFF080A0D)
val CinemaSurface = Color(0xFF101319)
val CinemaSurfaceElev = Color(0xFF171B24)
val CinemaSurfaceDeep = Color(0xFF0C0F14)
val CinemaBorder = Color(0x18FFFFFF)
val CinemaBorderStrong = Color(0x2BFFFFFF)
val CinemaAccent = Color(0xFFE8A838)
val CinemaAccentBright = Color(0xFFF6C461)
val CinemaAccentDim = Color(0x28E8A838)
val CinemaText = Color(0xFFF4F5F7)
val CinemaMuted = Color(0xFF94A0B2)
val CinemaSuccess = Color(0xFF34D399)
val CinemaWarning = Color(0xFFFBBF24)
val CinemaDanger = Color(0xFFF87171)

private val CinemaColorScheme = darkColorScheme(
    primary = CinemaAccent,
    onPrimary = Color(0xFF101216),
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
