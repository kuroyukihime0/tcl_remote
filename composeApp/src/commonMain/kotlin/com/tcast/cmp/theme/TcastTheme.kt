package com.tcast.cmp.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object TcastRadii {
    val xs = 10.dp
    val sm = 14.dp
    val md = 20.dp
    val lg = 24.dp
    val sheet = 28.dp
}

@Immutable
data class DsmgrExtendedColors(
    val isDark: Boolean,
    val headerTint: Color,
    val sheetCanvas: Color,
    val cardSurface: Color,
    val cardBorder: Color,
    val subtleSurface: Color,
    val dockSurface: Color,
    val railSurface: Color,
    val primaryBlue: Color,
    val accentCyan: Color,
    val accentPurple: Color,
    val buttonPrimary: Color,
    val buttonCyan: Color,
    val buttonAmber: Color,
    val buttonPurple: Color,
    val buttonDanger: Color,
    val semanticGreen: Color,
    val semanticAmber: Color,
    val semanticSky: Color,
    val semanticViolet: Color,
    val semanticPink: Color,
    val semanticRed: Color,
    val accentBadgeAlpha: Float,
    val terminalCanvas: Color,
    val terminalSurface: Color,
    val terminalBorder: Color,
    val textPrimary: Color,
    val textSecondary: Color
)

private val LightExtendedColors = DsmgrExtendedColors(
    isDark = false,
    headerTint = Color(0xFFE9F0FD),
    sheetCanvas = Color(0xFFF5F7FC),
    cardSurface = Color(0xFFFFFFFF),
    cardBorder = Color(0xFFE7EEF8),
    subtleSurface = Color(0xFFEEF3FB),
    dockSurface = Color(0xFFFFFFFF),
    railSurface = Color(0xFFF0F4FC),
    primaryBlue = Color(0xFF1D4ED8),
    accentCyan = Color(0xFF0E7490),
    accentPurple = Color(0xFF6D28D9),
    buttonPrimary = Color(0xFF1D4ED8),
    buttonCyan = Color(0xFF0E7490),
    buttonAmber = Color(0xFFB45309),
    buttonPurple = Color(0xFF6D28D9),
    buttonDanger = Color(0xFFDC2626),
    semanticGreen = Color(0xFF059669),
    semanticAmber = Color(0xFFB45309),
    semanticSky = Color(0xFF0284C7),
    semanticViolet = Color(0xFF7C3AED),
    semanticPink = Color(0xFFDB2777),
    semanticRed = Color(0xFFDC2626),
    accentBadgeAlpha = 0.12f,
    terminalCanvas = Color(0xFF0B1020),
    terminalSurface = Color(0xFF121A2F),
    terminalBorder = Color(0xFF1E2B48),
    textPrimary = Color(0xFF0F172A),
    textSecondary = Color(0xFF64748B)
)

private val DarkExtendedColors = DsmgrExtendedColors(
    isDark = true,
    headerTint = Color(0xFF0F1B33),
    sheetCanvas = Color(0xFF0B1120),
    cardSurface = Color(0xFF131D31),
    cardBorder = Color(0xFF1F2F4C),
    subtleSurface = Color(0xFF18253E),
    dockSurface = Color(0xFF142038),
    railSurface = Color(0xFF0E172A),
    primaryBlue = Color(0xFF60A5FA),
    accentCyan = Color(0xFF22D3EE),
    accentPurple = Color(0xFFA78BFA),
    // High-contrast filled button surfaces in dark mode (WCAG AA >= 4.5:1 with white text)
    buttonPrimary = Color(0xFF2563EB),
    buttonCyan = Color(0xFF0E7490),
    buttonAmber = Color(0xFFB45309),
    buttonPurple = Color(0xFF7C3AED),
    buttonDanger = Color(0xFFDC2626),
    semanticGreen = Color(0xFF34D399),
    semanticAmber = Color(0xFFFBBF24),
    semanticSky = Color(0xFF38BDF8),
    semanticViolet = Color(0xFFA78BFA),
    semanticPink = Color(0xFFF472B6),
    semanticRed = Color(0xFFF87171),
    accentBadgeAlpha = 0.18f,
    terminalCanvas = Color(0xFF0B1020),
    terminalSurface = Color(0xFF121A2F),
    terminalBorder = Color(0xFF1E2B48),
    textPrimary = Color(0xFFF1F5F9),
    textSecondary = Color(0xFF94A3B8)
)

val LocalDsmgrColors = staticCompositionLocalOf { LightExtendedColors }

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF1D4ED8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = Color(0xFF0E7490),
    onSecondary = Color.White,
    tertiary = Color(0xFF6D28D9),
    onTertiary = Color.White,
    background = Color(0xFFF5F7FC),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFEEF3FB),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFCBD5E1)
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF60A5FA),
    onPrimary = Color(0xFF082046),
    primaryContainer = Color(0xFF1E3A5F),
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = Color(0xFF22D3EE),
    onSecondary = Color(0xFF042F3B),
    tertiary = Color(0xFFA78BFA),
    onTertiary = Color(0xFF230E4D),
    background = Color(0xFF0B1120),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF131D31),
    onSurface = Color(0xFFF1F5F9),
    surfaceContainerHigh = Color(0xFF131D31),
    surfaceVariant = Color(0xFF18253E),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF3B4F73)
)

@Composable
fun TcastTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val extended = if (darkTheme) DarkExtendedColors else LightExtendedColors
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    CompositionLocalProvider(LocalDsmgrColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}

object TcastThemeTokens {
    val colors: DsmgrExtendedColors
        @Composable get() = LocalDsmgrColors.current
}
