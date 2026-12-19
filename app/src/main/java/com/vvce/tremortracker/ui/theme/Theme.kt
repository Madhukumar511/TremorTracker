package com.vvce.tremortracker.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

@Immutable
data class TremorColors(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceInset: Color,
    val border: Color,
    val borderStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val brandBlue: Color,
    val brandGreen: Color,
    val heroStart: Color,
    val heroEnd: Color,
    val restingStart: Color,
    val restingEnd: Color,
    val restingPill: Color,
    val posturalStart: Color,
    val posturalEnd: Color,
    val posturalPill: Color,
    val navBar: Color,
    val userBubbleStart: Color,
    val userBubbleEnd: Color
)

private val LightTremorColors = TremorColors(
    isDark = false,
    background = LightBg,
    surface = LightSurface,
    surfaceElevated = LightSurfaceElevated,
    surfaceInset = LightSurfaceInset,
    border = LightBorder,
    borderStrong = LightBorderStrong,
    textPrimary = Slate900,
    textSecondary = Slate700,
    textMuted = Slate500,
    brandBlue = ClinicalBlue,
    brandGreen = ClinicalGreen,
    heroStart = Color(0xFFEAF2FF),
    heroEnd = Color(0xFFE7FBF3),
    restingStart = Color(0xFFF4F8FF),
    restingEnd = Color(0xFFE7F0FE),
    restingPill = Color(0xFFDBEAFE),
    posturalStart = Color(0xFFF2FDF8),
    posturalEnd = Color(0xFFE2F9EE),
    posturalPill = Color(0xFFD1FAE5),
    navBar = LightSurface,
    userBubbleStart = ClinicalBlueDark,
    userBubbleEnd = ClinicalBlue
)

private val DarkTremorColors = TremorColors(
    isDark = true,
    background = Slate950,
    surface = Slate900,
    surfaceElevated = Slate850,
    surfaceInset = Slate950,
    border = Slate800,
    borderStrong = Slate700,
    textPrimary = Slate50,
    textSecondary = Slate200,
    textMuted = Slate400,
    brandBlue = ElectricCyan,
    brandGreen = SignalEmerald,
    heroStart = Color(0xFF0F1E36),
    heroEnd = Color(0xFF0D2824),
    restingStart = Color(0xFF0F1D32),
    restingEnd = Color(0xFF12243E),
    restingPill = Color(0xFF1A365D),
    posturalStart = Color(0xFF0D231E),
    posturalEnd = Color(0xFF102E27),
    posturalPill = Color(0xFF134E4A),
    navBar = Slate900,
    userBubbleStart = ClinicalTealDark,
    userBubbleEnd = ClinicalTeal
)

private val LocalTremorColors = staticCompositionLocalOf { LightTremorColors }

object TremorTheme {
    val colors: TremorColors
        @Composable
        @ReadOnlyComposable
        get() = LocalTremorColors.current
}

private val LightColorScheme = lightColorScheme(
    primary = ClinicalBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Slate900,
    secondary = ClinicalTeal,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE2E8F0),
    onSecondaryContainer = Slate900,
    tertiary = ClinicalGreen,
    background = LightBg,
    onBackground = Slate900,
    surface = LightSurface,
    onSurface = Slate900,
    surfaceVariant = LightSurfaceInset,
    onSurfaceVariant = Slate700,
    outline = LightBorderStrong
)

private val DarkColorScheme = darkColorScheme(
    primary = ClinicalTealLight,
    onPrimary = Slate950,
    primaryContainer = ClinicalTealDark,
    onPrimaryContainer = Slate50,
    secondary = ElectricCyan,
    onSecondary = Slate950,
    secondaryContainer = Slate800,
    onSecondaryContainer = Slate50,
    tertiary = SignalCoral,
    background = Slate950,
    onBackground = Slate50,
    surface = Slate900,
    onSurface = Slate50,
    surfaceVariant = Slate800,
    onSurfaceVariant = Slate300,
    outline = Slate700
)

@Composable
fun TremorTrackerTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val tremorColors = if (darkTheme) DarkTremorColors else LightTremorColors

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(LocalTremorColors provides tremorColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
