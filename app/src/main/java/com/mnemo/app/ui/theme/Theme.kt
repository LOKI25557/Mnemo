package com.mnemo.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class RibbonColors(
    val core: Color,
    val mid: Color,
    val glow: Color
)

val LilacDawnRibbonColors = RibbonColors(
    core = LilacCoreViolet,
    mid = LilacOrchid,
    glow = LilacPinkGlow
)

val LocalRibbonColors = staticCompositionLocalOf { LilacDawnRibbonColors }

private val MnemoLightColorScheme = lightColorScheme(
    primary = LilacCoreViolet,
    onPrimary = Color.White,
    primaryContainer = LilacLavenderContainer,
    onPrimaryContainer = Color(0xFF2D1B69),
    secondary = LilacOrchid,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF2E6FF),
    onSecondaryContainer = Color(0xFF3E1866),
    tertiary = LilacPinkGlow,
    onTertiary = Color.White,
    tertiaryContainer = LilacPinkContainer,
    onTertiaryContainer = Color(0xFF5D1737),
    background = LilacBackground,
    onBackground = LilacInk,
    surface = LilacSurface,
    onSurface = LilacInk,
    surfaceVariant = LilacSurfaceElevated,
    onSurfaceVariant = LilacMutedText,
    outline = LilacOutline,
    outlineVariant = LilacOutline,
    error = Rose500,
    onError = Color.White
)

private val MnemoDarkColorScheme = darkColorScheme(
    primary = Color(0xFF9D85FF),
    onPrimary = Color(0xFF1A103D),
    primaryContainer = Color(0xFF362473),
    onPrimaryContainer = Color(0xFFECE6FF),
    secondary = LilacOrchid,
    onSecondary = Color(0xFF2B1045),
    secondaryContainer = Color(0xFF47216B),
    onSecondaryContainer = Color(0xFFF4E6FF),
    tertiary = LilacPinkGlow,
    onTertiary = Color(0xFF421027),
    background = Color(0xFF141122),
    onBackground = Color(0xFFF4F1FF),
    surface = Color(0xFF1D1830),
    onSurface = Color(0xFFF4F1FF),
    surfaceVariant = Color(0xFF282142),
    onSurfaceVariant = Color(0xFFB3ABD0),
    outline = Color(0xFF39305C),
    outlineVariant = Color(0xFF2F274D),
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

    CompositionLocalProvider(LocalRibbonColors provides LilacDawnRibbonColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
