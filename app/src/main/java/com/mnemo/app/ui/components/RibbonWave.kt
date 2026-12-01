package com.mnemo.app.ui.components

import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.mnemo.app.feature.voice.core.AudioLevelMeter
import com.mnemo.app.feature.voice.core.VoiceUiMode
import com.mnemo.app.ui.theme.LilacBackground
import com.mnemo.app.ui.theme.LilacDawnRibbonColors
import com.mnemo.app.ui.theme.LocalRibbonColors
import com.mnemo.app.ui.theme.MnemoTheme
import com.mnemo.app.ui.theme.RibbonColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * Multi-strand Lilac Dawn ribbon waveform reacting in real time to microphone RMS loudness
 * or assistant state (`IDLE`, `LISTENING`, `THINKING`, `SPEAKING`).
 *
 * Performance & Accessibility:
 * - Zero per-frame object allocations (`Path` and gradient `Brush` reused across frames).
 * - Lifecycle-aware `withFrameNanos` loop halts automatically when offscreen.
 * - Adapts line density/sampling automatically if frame times drop below target 60 fps.
 * - Respects system "Remove animations" (`ANIMATOR_DURATION_SCALE == 0f`).
 * - Purely decorative (`clearAndSetSemantics` hides it from TalkBack).
 */
@Composable
fun RibbonWave(
    level: Float,
    mode: VoiceUiMode,
    colors: RibbonColors = LocalRibbonColors.current,
    modifier: Modifier = Modifier,
    lineCount: Int = 18,
    strokeWidth: Dp = 1.2.dp
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestLevel by rememberUpdatedState(level)
    val latestMode by rememberUpdatedState(mode)

    val animationsDisabled = remember(context) {
        try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1.0f
            ) == 0f
        } catch (_: Exception) {
            false
        }
    }

    var waveTime by remember { mutableFloatStateOf(0f) }
    var smoothedLevel by remember { mutableFloatStateOf(0.05f) }
    var lodTier by remember { mutableIntStateOf(0) } // 0=full, 1=reduced step, 2=fewer lines + wider step

    val reusablePath = remember { Path() }
    val horizontalBrush = remember(colors) {
        Brush.horizontalGradient(
            colorStops = arrayOf(
                0.00f to colors.glow,
                0.35f to colors.core,
                0.70f to colors.mid,
                1.00f to colors.glow
            )
        )
    }

    LaunchedEffect(lifecycleOwner, animationsDisabled) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var lastNanos = 0L
            var slowFrames = 0
            var fastFrames = 0

            while (true) {
                withFrameNanos { frameNanos ->
                    if (lastNanos == 0L) {
                        lastNanos = frameNanos
                        return@withFrameNanos
                    }
                    val rawDt = (frameNanos - lastNanos) / 1_000_000_000f
                    lastNanos = frameNanos
                    val dt = rawDt.coerceIn(0f, 0.05f)

                    // Adaptive frame-drop protection targeting 60 fps on mid-range hardware
                    if (rawDt > 0.025f) {
                        slowFrames++
                        fastFrames = 0
                        if (slowFrames >= 6 && lodTier < 2) {
                            lodTier++
                            slowFrames = 0
                        }
                    } else {
                        fastFrames++
                        slowFrames = 0
                        if (fastFrames >= 90 && lodTier > 0) {
                            lodTier--
                            fastFrames = 0
                        }
                    }

                    val baseSpeed = when (latestMode) {
                        VoiceUiMode.IDLE -> 0.35f
                        VoiceUiMode.LISTENING -> 1.0f
                        VoiceUiMode.THINKING -> 0.6f
                        VoiceUiMode.SPEAKING -> 0.9f
                    }
                    val speedMultiplier = if (animationsDisabled) baseSpeed * 0.15f else baseSpeed
                    waveTime += dt * speedMultiplier

                    val targetLevel = when (latestMode) {
                        VoiceUiMode.IDLE -> 0.05f + 0.02f * sin(waveTime * 1.5f)
                        VoiceUiMode.LISTENING -> latestLevel.coerceIn(0.04f, 1f)
                        VoiceUiMode.THINKING -> 0.18f + 0.08f * sin(waveTime * 2.0f)
                        VoiceUiMode.SPEAKING -> 0.25f + 0.20f * abs(sin(waveTime * 3.0f))
                    }
                    smoothedLevel = AudioLevelMeter.smoothLevel(smoothedLevel, targetLevel)
                }
            }
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .clearAndSetSemantics {}
    ) {
        val width = size.width
        val height = size.height
        if (width <= 1f || height <= 1f) return@Canvas

        val midY = height * 0.5f
        val maxAmplitude = (midY - 12.dp.toPx()).coerceAtLeast(4f)
        val motionScale = if (animationsDisabled) 0.35f else 1.0f
        val currentLevel = smoothedLevel * motionScale
        val t = waveTime

        val effectiveLines = when {
            lodTier >= 2 -> (lineCount / 2).coerceAtLeast(5)
            else -> lineCount.coerceAtLeast(2)
        }
        val xStep = when (lodTier) {
            0 -> 3.5f
            1 -> 6.0f
            else -> 9.0f
        }

        val c0 = 0.25f + 0.10f * sin(t * 0.7f)
        val c1 = 0.50f + 0.15f * sin(t * 0.5f + 2f)
        val c2 = 0.78f + 0.10f * sin(t * 0.6f + 4f)
        val baseStrokePx = strokeWidth.toPx()

        for (k in 0 until effectiveLines) {
            val kNorm = k.toFloat() / (effectiveLines - 1).coerceAtLeast(1)
            val s = 0.3f + 0.7f * kNorm
            val p = k * 0.09f
            val alpha = (0.22f + 0.5f * kNorm).coerceIn(0f, 1f)

            reusablePath.reset()
            var x = 0f
            var first = true
            while (x <= width + xStep * 0.5f) {
                val clampedX = if (x > width) width else x
                val u = clampedX / width

                val d0 = u - c0
                val d1 = u - c1
                val d2 = u - c2
                val bumps = exp(-d0 * d0 * 38f) + exp(-d1 * d1 * 38f) + exp(-d2 * d2 * 38f)

                val f = sin(u * 9f + t * 2.2f + p) * 0.5f +
                    sin(u * 17f - t * 3.1f + p * 1.5f) * 0.3f +
                    sin(u * 5f + t * 1.3f - p) * 0.6f

                val edge = sin(PI * u).toFloat().coerceAtLeast(0f).pow(1.5f)
                val y = midY + f * (0.12f + bumps) * maxAmplitude * currentLevel * 0.7f * s * edge

                if (first) {
                    reusablePath.moveTo(clampedX, y)
                    first = false
                } else {
                    reusablePath.lineTo(clampedX, y)
                }
                x += xStep
            }

            drawPath(
                path = reusablePath,
                brush = horizontalBrush,
                alpha = alpha,
                style = Stroke(width = baseStrokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        // Core center glow + bright core line (avoids BlurMaskFilter for 60 fps performance)
        drawLine(
            brush = horizontalBrush,
            start = Offset(0f, midY),
            end = Offset(width, midY),
            strokeWidth = 6.dp.toPx(),
            alpha = 0.15f,
            cap = StrokeCap.Round
        )
        drawLine(
            brush = horizontalBrush,
            start = Offset(0f, midY),
            end = Offset(width, midY),
            strokeWidth = 2.2.dp.toPx(),
            alpha = 0.95f,
            cap = StrokeCap.Round
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun RibbonWaveIdlePreview() {
    MnemoTheme(darkTheme = false) {
        Box(modifier = Modifier.background(LilacBackground).padding(16.dp)) {
            RibbonWave(
                level = 0.05f,
                mode = VoiceUiMode.IDLE,
                colors = LilacDawnRibbonColors,
                modifier = Modifier.height(220.dp)
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun RibbonWaveListeningPreview() {
    MnemoTheme(darkTheme = false) {
        Box(modifier = Modifier.background(LilacBackground).padding(16.dp)) {
            RibbonWave(
                level = 0.7f,
                mode = VoiceUiMode.LISTENING,
                colors = LilacDawnRibbonColors,
                modifier = Modifier.height(220.dp)
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun RibbonWaveThinkingPreview() {
    MnemoTheme(darkTheme = false) {
        Box(modifier = Modifier.background(LilacBackground).padding(16.dp)) {
            RibbonWave(
                level = 0.25f,
                mode = VoiceUiMode.THINKING,
                colors = LilacDawnRibbonColors,
                modifier = Modifier.height(220.dp)
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun RibbonWaveSpeakingPreview() {
    MnemoTheme(darkTheme = false) {
        Box(modifier = Modifier.background(LilacBackground).padding(16.dp)) {
            RibbonWave(
                level = 0.45f,
                mode = VoiceUiMode.SPEAKING,
                colors = LilacDawnRibbonColors,
                modifier = Modifier.height(220.dp)
            )
        }
    }
}
