package com.mnemo.app.feature.voice.provider

import android.content.Context
import com.mnemo.app.feature.voice.core.AudioLevelMeter
import com.mnemo.app.feature.voice.core.VoiceManager
import com.mnemo.app.feature.voice.tts.OfflineTtsManager
import com.mnemo.intelligence.AssistantEngine

/**
 * Offline flavor implementation of [VoiceProviderFactory].
 * Zero cloud networking classes or ElevenLabs SDK dependencies are compiled into the offline APK.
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
        return FlavorVoiceDependencies(
            networkMonitor = OfflineNetworkAvailabilityMonitor(),
            cloudSpeaker = null,
            conversationalAgentBridge = OfflineOnlyConversationalAgentBridge()
        )
    }
}
