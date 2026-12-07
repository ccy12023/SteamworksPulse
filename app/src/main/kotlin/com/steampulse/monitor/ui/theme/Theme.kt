package com.steampulse.monitor.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val SteamBgDark = Color(0xFF171A21)
val SteamSurfaceDark = Color(0xFF1B2838)
val SteamSurfaceHigh = Color(0xFF243447)
val SteamCardHighlight = Color(0xFF2A475E)
val SteamPrimaryBlue = Color(0xFF66C0F4)
val SteamPositiveGreen = Color(0xFFA4D007)
val SteamWarningAmber = Color(0xFFF59E0B)
val SteamErrorRed = Color(0xFFEF4444)
val SteamTextPrimary = Color(0xFFE5ECF4)
val SteamTextMuted = Color(0xFF8F98A0)

private val SteamDarkColorScheme = darkColorScheme(
    primary = SteamPrimaryBlue,
    onPrimary = Color(0xFF0A141D),
    primaryContainer = SteamCardHighlight,
    onPrimaryContainer = SteamTextPrimary,
    secondary = SteamPositiveGreen,
    onSecondary = Color(0xFF121A02),
    secondaryContainer = Color(0xFF273915),
    onSecondaryContainer = SteamPositiveGreen,
    tertiary = SteamWarningAmber,
    background = SteamBgDark,
    onBackground = SteamTextPrimary,
    surface = SteamSurfaceDark,
    onSurface = SteamTextPrimary,
    surfaceVariant = SteamSurfaceHigh,
    onSurfaceVariant = SteamTextMuted,
    outline = Color(0xFF3A4E63),
    error = SteamErrorRed,
    onError = Color.White
)

@Composable
fun SteamPulseTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = SteamDarkColorScheme,
        typography = Typography,
        content = content
    )
}
