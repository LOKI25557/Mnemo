package com.mnemo.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val MnemoLightColorScheme = lightColorScheme(
    primary = MnemoBluePrimary,
    onPrimary = Color.White,
    primaryContainer = MnemoSoftBlueContainer,
    onPrimaryContainer = Color(0xFF18296B),
    secondary = MnemoCyanAccent,
    onSecondary = Color(0xFF062C3B),
    secondaryContainer = Color(0xFFE5F7FD),
    onSecondaryContainer = Color(0xFF0A394A),
    tertiary = MnemoLavenderAccent,
    onTertiary = Color.White,
    tertiaryContainer = MnemoSoftLavenderContainer,
    onTertiaryContainer = Color(0xFF2D2268),
    background = MnemoCanvasLight,
    onBackground = MnemoTextPrimaryLight,
    surface = MnemoSurfaceLight,
    onSurface = MnemoTextPrimaryLight,
    surfaceVariant = MnemoSurfaceElevatedLight,
    onSurfaceVariant = MnemoTextSecondaryLight,
    outline = MnemoBorderLight,
    outlineVariant = MnemoBorderLight,
    error = Rose500,
    onError = Color.White
)

private val MnemoDarkColorScheme = darkColorScheme(
    primary = Color(0xFF7B95F8),
    onPrimary = Color(0xFF0F172A),
    primaryContainer = Color(0xFF25377C),
    onPrimaryContainer = Color(0xFFE8EDFF),
    secondary = MnemoCyanAccent,
    onSecondary = Color(0xFF062C3B),
    secondaryContainer = Color(0xFF18364A),
    onSecondaryContainer = Color(0xFFD6F3FC),
    tertiary = MnemoLavenderAccent,
    background = Color(0xFF10131C),
    onBackground = Color(0xFFF3F6FC),
    surface = Color(0xFF181C28),
    onSurface = Color(0xFFF3F6FC),
    surfaceVariant = Color(0xFF222838),
    onSurfaceVariant = Color(0xFF9BA5B9),
    outline = Color(0xFF2D3548),
    outlineVariant = Color(0xFF262D3F),
    error = Rose500,
    onError = Color.White
)

@Composable
fun MnemoTheme(
    darkTheme: Boolean = false,
    followSystemTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val useDark = if (followSystemTheme) isSystemInDarkTheme() else darkTheme
    val colorScheme = if (useDark) MnemoDarkColorScheme else MnemoLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
