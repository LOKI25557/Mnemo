package com.mnemo.app.feature.voice.provider

import android.content.Context
import com.mnemo.app.feature.voice.agent.ElevenLabsConversationManager
import com.mnemo.app.feature.voice.core.AudioLevelMeter
import com.mnemo.app.feature.voice.core.VoiceManager
import com.mnemo.app.feature.voice.stt.AndroidPlatformSpeechRecognizer
import com.mnemo.app.feature.voice.stt.ElevenLabsSttManager
import com.mnemo.app.feature.voice.tts.ElevenLabsApiClient
import com.mnemo.app.feature.voice.tts.ElevenLabsAudioPlayer
import com.mnemo.app.feature.voice.tts.ElevenLabsTtsManager
import com.mnemo.app.feature.voice.tts.OfflineTtsManager
import com.mnemo.intelligence.AssistantEngine

/**
 * Hybrid flavor implementation of [VoiceProviderFactory].
 * Wires network monitoring, ElevenLabs TTS, and ElevenLabs Conversational AI SDK.
 */
class FlavorVoiceProviderFactory : VoiceProviderFactory {
    override fun createDependencies(
        context: Context,
        consentManager: VoiceConsentManager,
        privacyGateway: VoicePrivacyGateway,
        offlineTtsManager: OfflineTtsManager,
        assistantEngine: AssistantEngine,
        audioLevelMeter: AudioLevelMeter,
        voiceManagerProvider: () -> VoiceManager
    ): FlavorVoiceDependencies {
        val networkMonitor = AndroidNetworkAvailabilityMonitor(context)
        val apiClient = ElevenLabsApiClient(consentManager)
        val audioPlayer = ElevenLabsAudioPlayer(context)
        val cloudSpeaker = ElevenLabsTtsManager(
            apiClient = apiClient,
            audioPlayer = audioPlayer,
            consentManager = consentManager
        )
        val cloudRecognizer = ElevenLabsSttManager(
            context = context,
            apiClient = apiClient,
            consentManager = consentManager,
            audioLevelMeter = audioLevelMeter
        )
        val platformRecognizer = AndroidPlatformSpeechRecognizer(
            context = context,
            audioLevelMeter = audioLevelMeter
        )
        val conversationBridge = ElevenLabsConversationManager(
            context = context,
            assistantEngine = assistantEngine,
            consentManager = consentManager,
            networkMonitor = networkMonitor,
            apiClient = apiClient,
            privacyGateway = privacyGateway,
            voiceManagerProvider = voiceManagerProvider
        )
        return FlavorVoiceDependencies(
            networkMonitor = networkMonitor,
            cloudSpeaker = cloudSpeaker,
            cloudRecognizer = cloudRecognizer,
            platformRecognizer = platformRecognizer,
            conversationalAgentBridge = conversationBridge
        )
    }
}
