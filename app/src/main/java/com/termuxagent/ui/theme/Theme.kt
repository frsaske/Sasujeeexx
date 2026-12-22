package com.termuxagent.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

enum class ThemeMode { System, Black, White }

val LocalThemeMode = staticCompositionLocalOf { ThemeMode.Black }

private val InkColors = darkColorScheme(
    primary = InkPrimary,
    onPrimary = InkOnPrimary,
    primaryContainer = InkSurfaceMax,
    onPrimaryContainer = InkOnSurface,
    secondary = InkSecondary,
    onSecondary = InkOnPrimary,
    secondaryContainer = InkSurfaceHi,
    onSecondaryContainer = InkOnSurface,
    tertiary = InkTertiary,
    onTertiary = InkOnPrimary,
    tertiaryContainer = InkSurfaceHi,
    onTertiaryContainer = InkOnSurface,
    background = InkBlack,
    onBackground = InkOnBg,
    surface = InkSurface,
    onSurface = InkOnSurface,
    surfaceVariant = InkSurfaceHi,
    onSurfaceVariant = InkOnSurfaceV,
    surfaceTint = InkOnSurface,
    inverseSurface = Color(0xFFFFFFFF),
    inverseOnSurface = InkBlack,
    error = StatusError,
    onError = InkBlack,
    errorContainer = Color(0xFF3D1010),
    onErrorContainer = StatusError,
    outline = InkBorder,
    outlineVariant = InkBorderSoft,
    scrim = InkBlack,
)

@Composable
fun TermuXagentTheme(
    themeMode: ThemeMode = ThemeMode.Black,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalThemeMode provides ThemeMode.Black) {
        MaterialTheme(
            colorScheme = InkColors,
            typography = TermuXagentTypography,
            content = content
        )
    }
}
