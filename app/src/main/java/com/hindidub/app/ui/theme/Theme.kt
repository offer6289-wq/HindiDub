package com.hindidub.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgDark = Color(0xFF0B0F14)
val SurfaceDark = Color(0xFF141B24)
val SurfaceElevated = Color(0xFF1C2633)
val BorderSubtle = Color(0xFF283546)
val AccentSaffron = Color(0xFFFF9F43)
val AccentSaffronDark = Color(0xFF2A1C0E)
val AccentTeal = Color(0xFF2DD4BF)
val AccentTealSoft = Color(0xFF0E2926)
val TextPrimary = Color(0xFFF1F5F9)
val TextSecondary = Color(0xFF94A3B8)
val ErrorRed = Color(0xFFFF6B6B)
val ErrorBg = Color(0xFF2C1417)

private val HindiDubDarkColors = darkColorScheme(
    primary = AccentSaffron,
    onPrimary = Color(0xFF1A1004),
    primaryContainer = AccentSaffronDark,
    onPrimaryContainer = AccentSaffron,
    secondary = AccentTeal,
    onSecondary = Color(0xFF05201D),
    secondaryContainer = AccentTealSoft,
    onSecondaryContainer = AccentTeal,
    background = BgDark,
    onBackground = TextPrimary,
    surface = SurfaceDark,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = BorderSubtle,
    error = ErrorRed,
    onError = Color(0xFF24090B),
    errorContainer = ErrorBg,
    onErrorContainer = ErrorRed
)

@Composable
fun HindiDubTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = HindiDubDarkColors,
        content = content
    )
}
