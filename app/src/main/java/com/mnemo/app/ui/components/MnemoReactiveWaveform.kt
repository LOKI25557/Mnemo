package com.mnemo.app.ui.components

import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mnemo.app.feature.voice.core.VoiceState
import com.mnemo.app.feature.voice.core.toUiMode
import com.mnemo.app.ui.theme.LocalRibbonColors
import com.mnemo.app.ui.theme.Rose500

/**
 * Delegates to [RibbonWave] so every waveform surface in Mnemo shares the unified
 * Lilac Dawn multi-strand canvas renderer and lifecycle-aware 60 fps loop.
 */
@Composable
fun MnemoReactiveWaveform(
    voiceState: VoiceState,
    amplitude: Float,
    modifier: Modifier = Modifier,
    height: Dp = 64.dp,
    lineCount: Int = 18,
    strokeWidth: Dp = 1.2.dp
) {
    val palette = if (voiceState == VoiceState.ERROR) {
        LocalRibbonColors.current.copy(core = Rose500, glow = Rose500.copy(alpha = 0.7f))
    } else {
        LocalRibbonColors.current
    }
    RibbonWave(
        level = amplitude,
        mode = voiceState.toUiMode(),
        colors = palette,
        modifier = modifier.height(height),
        lineCount = lineCount,
        strokeWidth = strokeWidth
    )
}
