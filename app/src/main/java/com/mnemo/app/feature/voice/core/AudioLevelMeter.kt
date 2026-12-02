package com.mnemo.app.feature.voice.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.sqrt

/**
 * UI-facing voice assistant mode mapped from the active voice pipeline.
 */
enum class VoiceUiMode {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING
}

fun VoiceState.toUiMode(): VoiceUiMode = when (this) {
    VoiceState.IDLE, VoiceState.ERROR -> VoiceUiMode.IDLE
    VoiceState.LISTENING, VoiceState.PROCESSING -> VoiceUiMode.LISTENING
    VoiceState.THINKING -> VoiceUiMode.THINKING
    VoiceState.SPEAKING -> VoiceUiMode.SPEAKING
}

/**
 * Lightweight snapshot combining current [VoiceUiMode] and normalized loudness level (`0f..1f`).
 */
data class VoiceUiState(
    val mode: VoiceUiMode = VoiceUiMode.IDLE,
    val level: Float = 0f
)

/**
 * Real-time in-memory PCM16 microphone loudness meter.
 * Never logs, stores, or transmits any audio data.
 */
class AudioLevelMeter {
    private val _level = MutableStateFlow(0f)
    val level: StateFlow<Float> = _level.asStateFlow()

    fun updateFromPcm(samples: ShortArray, sampleCount: Int = samples.size) {
        _level.value = computeRmsLevel(samples, sampleCount)
    }

    fun setNormalizedLevel(level: Float) {
        _level.value = level.coerceIn(0f, 1f)
    }

    fun reset() {
        _level.value = 0f
    }

    companion object {
        const val PCM_SHORT_MAX = 32768.0
        const val RMS_GAIN = 5.0
        const val RISE_SMOOTHING = 0.35f
        const val FALL_SMOOTHING = 0.12f

        /**
         * Normalizes signed 16-bit PCM mono samples to -1..1, computes chunk RMS,
         * scales by 5x, and clamps to `0f..1f`.
         */
        fun computeRmsLevel(samples: ShortArray, sampleCount: Int = samples.size): Float {
            val count = sampleCount.coerceAtMost(samples.size)
            if (count <= 0) return 0f

            var sumSquares = 0.0
            for (i in 0 until count) {
                val normalizedSample = samples[i].toDouble() / PCM_SHORT_MAX
                sumSquares += normalizedSample * normalizedSample
            }
            val rms = sqrt(sumSquares / count.toDouble())
            return (rms * RMS_GAIN).toFloat().coerceIn(0f, 1f)
        }

        /**
         * Asymmetric per-frame exponential smoothing (faster attack, gentler decay).
         */
        fun smoothLevel(current: Float, target: Float): Float {
            val clampedTarget = target.coerceIn(0f, 1f)
            val factor = if (clampedTarget > current) RISE_SMOOTHING else FALL_SMOOTHING
            return (current + (clampedTarget - current) * factor).coerceIn(0f, 1f)
        }
    }
}
