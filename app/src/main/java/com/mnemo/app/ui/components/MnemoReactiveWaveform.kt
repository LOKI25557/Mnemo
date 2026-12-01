package com.mnemo.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mnemo.app.feature.voice.core.VoiceState
import kotlin.math.PI
import kotlin.math.sin

/**
 * Reactive multi-layer overlapping sinusoidal ribbon waveform driven by real voice state
 * and microphone/playback amplitude telemetry (`0f..1f`).
 */
@Composable
fun MnemoReactiveWaveform(
    voiceState: VoiceState,
    amplitude: Float,
    modifier: Modifier = Modifier,
    height: Dp = 64.dp
) {
    val smoothedAmp by animateFloatAsState(
        targetValue = when (voiceState) {
            VoiceState.IDLE -> 0.14f
            VoiceState.LISTENING -> amplitude.coerceIn(0.24f, 1.0f)
            VoiceState.PROCESSING, VoiceState.THINKING -> 0.48f
            VoiceState.SPEAKING -> amplitude.coerceIn(0.32f, 0.95f)
            VoiceState.ERROR -> 0.10f
        },
        animationSpec = tween(durationMillis = 120),
        label = "waveformAmp"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "wavePhase")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (voiceState) {
                    VoiceState.LISTENING, VoiceState.SPEAKING -> 1300
                    VoiceState.PROCESSING, VoiceState.THINKING -> 900
                    else -> 2800
                },
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavePhaseValue"
    )

    val layers = if (voiceState == VoiceState.ERROR) {
        listOf(
            WaveLayerSpec(Color(0xFFF43F5E), 0.35f, 1.6f, 0f, 0.7f),
            WaveLayerSpec(Color(0xFFF59E0B), 0.28f, 2.2f, 1.1f, 0.5f)
        )
    } else {
        listOf(
            WaveLayerSpec(Color(0xFF58C6E7), 0.38f, 1.4f, 0.0f, 1.00f), // Cyan
            WaveLayerSpec(Color(0xFF5271E8), 0.45f, 1.9f, 1.3f, 0.85f), // Primary Blue
            WaveLayerSpec(Color(0xFFA99AF5), 0.36f, 2.3f, 2.5f, 0.72f), // Lavender
            WaveLayerSpec(Color(0xFFF472B6), 0.24f, 2.8f, 3.8f, 0.55f)  // Soft Pink
        )
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
    ) {
        val w = size.width
        val h = size.height
        val centerY = h / 2f
        val maxDisplacement = (h * 0.42f) * smoothedAmp
        val steps = 48

        for (layer in layers) {
            val fillPath = Path()
            val strokePath = Path()
            fillPath.moveTo(0f, centerY)
            strokePath.moveTo(0f, centerY)

            for (i in 0..steps) {
                val t = i.toFloat() / steps.toFloat()
                val x = t * w
                // Taper smoothly at left & right edges for floating clean silhouette
                val envelope = sin(t * PI).toFloat()
                val angle = (t * 2f * PI.toFloat() * layer.frequency) + phase + layer.phaseOffset
                val dy = sin(angle) * maxDisplacement * layer.amplitudeScale * envelope
                val y = centerY + dy
                fillPath.lineTo(x, y)
                strokePath.lineTo(x, y)
            }

            // Mirror bottom contour cleanly for ribbon body
            for (i in steps downTo 0) {
                val t = i.toFloat() / steps.toFloat()
                val x = t * w
                val envelope = sin(t * PI).toFloat()
                val angle = (t * 2f * PI.toFloat() * layer.frequency) + phase + layer.phaseOffset
                val dy = sin(angle) * maxDisplacement * layer.amplitudeScale * envelope * 0.65f
                fillPath.lineTo(x, centerY - dy)
            }
            fillPath.close()

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        layer.color.copy(alpha = layer.alpha),
                        layer.color.copy(alpha = layer.alpha * 0.35f)
                    )
                )
            )
            drawPath(
                path = strokePath,
                color = layer.color.copy(alpha = (layer.alpha + 0.3f).coerceAtMost(0.95f)),
                style = Stroke(width = 2.dp.toPx())
            )
        }
    }
}

private data class WaveLayerSpec(
    val color: Color,
    val alpha: Float,
    val frequency: Float,
    val phaseOffset: Float,
    val amplitudeScale: Float
)
