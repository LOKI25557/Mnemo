package com.mnemo.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val ObsidianDarkColorScheme = darkColorScheme(
    primary = VioletGlow,
    onPrimary = ObsidianCanvas,
    primaryContainer = VioletHero,
    onPrimaryContainer = Color.White,
    secondary = LavenderPastel,
    onSecondary = ObsidianCanvas,
    secondaryContainer = Color(0xFF2B273A),
    onSecondaryContainer = LavenderSoft,
    tertiary = LavenderPastel,
    background = ObsidianCanvas,
    onBackground = ObsidianTextPrimary,
    surface = ObsidianSurface,
    onSurface = ObsidianTextPrimary,
    surfaceVariant = ObsidianSurfaceElevated,
    onSurfaceVariant = ObsidianTextSecondary,
    outline = ObsidianBorder,
    outlineVariant = Color(0xFF2A2A32)
)

private val LavenderLightColorScheme = lightColorScheme(
    primary = VioletHero,
    onPrimary = Color.White,
    primaryContainer = LavenderSoft,
    onPrimaryContainer = Color(0xFF1D103D),
    secondary = VioletPrimary,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDE9FE),
    onSecondaryContainer = Color(0xFF2E1065),
    background = Color(0xFFF8F7FC),
    onBackground = Color(0xFF141318),
    surface = Color.White,
    onSurface = Color(0xFF141318),
    surfaceVariant = Color(0xFFEEEBF8),
    onSurfaceVariant = Color(0xFF5B586B),
    outline = Color(0xFFDCD8EE),
    outlineVariant = Color(0xFFE7E4F4)
)

@Composable
fun MnemoTheme(
    darkTheme: Boolean = true,
    followSystemTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val useDark = if (followSystemTheme) isSystemInDarkTheme() else darkTheme
    val colorScheme = if (useDark) ObsidianDarkColorScheme else LavenderLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
