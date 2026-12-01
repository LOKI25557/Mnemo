package com.mnemo.app.feature.voice.tts

import com.mnemo.app.feature.voice.provider.VoiceConsentManager
import com.mnemo.core.model.speech.SpeechSpeaker

/**
 * Cloud [SpeechSpeaker] powered by ElevenLabs TTS (via authenticated proxy or user-supplied key).
 */
class ElevenLabsTtsManager(
    private val apiClient: ElevenLabsApiClient,
    private val audioPlayer: ElevenLabsAudioPlayer,
    private val consentManager: VoiceConsentManager
) : SpeechSpeaker {

    override fun isAvailable(): Boolean = consentManager.isCloudTtsConfigured()

    override suspend fun speak(text: String) {
        val audioBytes = apiClient.synthesizeSpeech(text)
        audioPlayer.playMp3Bytes(audioBytes)
    }

    override fun stop() {
        audioPlayer.stop()
    }
}
