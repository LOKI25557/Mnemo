package com.mnemo.app.feature.voice.provider

import android.content.Context
import com.mnemo.app.feature.voice.core.VoiceManager
import com.mnemo.app.feature.voice.tts.OfflineTtsManager
import com.mnemo.core.model.speech.SpeechSpeaker
import com.mnemo.intelligence.AssistantEngine

/**
 * Flavor-resolved provider bundle supplying network monitoring, optional cloud TTS,
 * and optional Conversational AI agent session management.
 */
data class FlavorVoiceDependencies(
    val networkMonitor: NetworkAvailabilityMonitor,
    val cloudSpeaker: SpeechSpeaker?,
    val conversationalAgentBridge: ConversationalAgentBridge
)

interface VoiceProviderFactory {
    fun createDependencies(
        context: Context,
        consentManager: VoiceConsentManager,
        privacyGateway: VoicePrivacyGateway,
        offlineTtsManager: OfflineTtsManager,
        assistantEngine: AssistantEngine,
        voiceManagerProvider: () -> VoiceManager
    ): FlavorVoiceDependencies
}
