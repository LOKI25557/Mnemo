package com.mnemo.app.feature.voice

import com.mnemo.app.feature.voice.core.AudioLevelMeter
import com.mnemo.app.feature.voice.core.VoiceState
import com.mnemo.app.feature.voice.core.VoiceUiMode
import com.mnemo.app.feature.voice.core.toUiMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioLevelMeterTest {

    @Test
    fun computeRmsLevel_silenceIsZeroAndEmptySafe() {
        assertEquals(0f, AudioLevelMeter.computeRmsLevel(ShortArray(640)), 0.0001f)
        assertEquals(0f, AudioLevelMeter.computeRmsLevel(ShortArray(0)), 0.0001f)
        assertEquals(0f, AudioLevelMeter.computeRmsLevel(ShortArray(320), 0), 0.0001f)
    }

    @Test
    fun computeRmsLevel_fullScaleClampsToOne() {
        val fullScale = ShortArray(640) { Short.MAX_VALUE }
        assertEquals(1f, AudioLevelMeter.computeRmsLevel(fullScale), 0.0001f)

        val negativeFullScale = ShortArray(640) { Short.MIN_VALUE }
        assertEquals(1f, AudioLevelMeter.computeRmsLevel(negativeFullScale), 0.0001f)
    }

    @Test
    fun computeRmsLevel_moderateSignalScalesWithoutClipping() {
        // Peak 1638 (~0.05 amplitude) -> * 5 = ~0.25
        val moderate = ShortArray(640) { 1638 }
        val level = AudioLevelMeter.computeRmsLevel(moderate)
        assertEquals(0.25f, level, 0.02f)
    }

    @Test
    fun smoothLevel_risesFasterThanItFalls() {
        val fromLow = AudioLevelMeter.smoothLevel(current = 0.0f, target = 1.0f)
        val deltaRise = fromLow - 0.0f

        val fromHigh = AudioLevelMeter.smoothLevel(current = 1.0f, target = 0.0f)
        val deltaFall = 1.0f - fromHigh

        assertEquals(0.35f, deltaRise, 0.0001f)
        assertEquals(0.12f, deltaFall, 0.0001f)
        assertTrue("Attack smoothing must be faster than decay smoothing", deltaRise > deltaFall)
    }

    @Test
    fun voiceStateMapsToExpectedUiMode() {
        assertEquals(VoiceUiMode.IDLE, VoiceState.IDLE.toUiMode())
        assertEquals(VoiceUiMode.IDLE, VoiceState.ERROR.toUiMode())
        assertEquals(VoiceUiMode.LISTENING, VoiceState.LISTENING.toUiMode())
        assertEquals(VoiceUiMode.LISTENING, VoiceState.PROCESSING.toUiMode())
        assertEquals(VoiceUiMode.THINKING, VoiceState.THINKING.toUiMode())
        assertEquals(VoiceUiMode.SPEAKING, VoiceState.SPEAKING.toUiMode())
    }
}
