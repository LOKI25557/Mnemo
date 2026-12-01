package com.mnemo.app.feature.voice.provider

import com.mnemo.core.model.speech.SpeechSpeaker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Active TTS route summary for UI transparency ("Offline Voice" vs "ElevenLabs Voice").
 */
data class ActiveSpeechRouteStatus(
    val isCloudActive: Boolean = false,
    val providerLabel: String = "Offline Android TTS",
    val fallbackReason: String? = null
)

/**
 * Routes [SpeechSpeaker] requests between [cloudSpeaker] (ElevenLabs TTS in hybrid builds)
 * and [offlineSpeaker] ([OfflineTtsManager]) according to [VoiceConsentManager],
 * [NetworkAvailabilityMonitor], and [VoicePrivacyGateway].
 *
 * Guarantees automatic local offline fallback whenever cloud speech is unavailable,
 * unconsented, blocked by privacy policy, or fails at runtime.
 */
class HybridSpeechRouter(
    private val offlineSpeaker: SpeechSpeaker,
    private val cloudSpeaker: SpeechSpeaker?,
    private val consentManager: VoiceConsentManager,
    private val networkMonitor: NetworkAvailabilityMonitor,
    private val privacyGateway: VoicePrivacyGateway = VoicePrivacyGateway(),
    private val isHybridFlavor: Boolean = false
) : SpeechSpeaker {

    private val _routeStatus = MutableStateFlow(ActiveSpeechRouteStatus())
    val routeStatus: StateFlow<ActiveSpeechRouteStatus> = _routeStatus.asStateFlow()

    @Volatile
    private var rejectedTtsCredSignature: String? = null

    private fun currentCredSignature(): String =
        "${consentManager.getDirectApiKey().hashCode()}:${consentManager.state.value.proxyBaseUrl}"

    override fun isAvailable(): Boolean {
        return offlineSpeaker.isAvailable() || (isHybridFlavor && cloudSpeaker?.isAvailable() == true)
    }

    override suspend fun speak(text: String) {
        val prefs = consentManager.state.value
        val sig = currentCredSignature()
        val keyRejectedForTts = rejectedTtsCredSignature != null && rejectedTtsCredSignature == sig
        val decision = privacyGateway.evaluateForCloudTts(
            text = text,
            preferences = prefs,
            isNetworkAvailable = networkMonitor.isNetworkAvailable(),
            isHybridFlavor = isHybridFlavor
        )

        if (!keyRejectedForTts && cloudSpeaker != null && decision is PrivacyDecision.Allowed && cloudSpeaker.isAvailable()) {
            try {
                _routeStatus.value = ActiveSpeechRouteStatus(
                    isCloudActive = true,
                    providerLabel = "ElevenLabs Voice",
                    fallbackReason = null
                )
                cloudSpeaker.speak(decision.sanitizedText)
                consentManager.recordCloudActivity("TTS", "SUCCESS", decision.sanitizedText.length)
                return
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: ElevenLabsError.InvalidCredentials) {
                rejectedTtsCredSignature = sig
                consentManager.recordCloudActivity("TTS", "KEY_SCOPE_FALLBACK", decision.sanitizedText.length)
                if (!prefs.autoFallbackToOffline) throw e
                _routeStatus.value = ActiveSpeechRouteStatus(
                    isCloudActive = false,
                    providerLabel = "Offline Android TTS (Fallback)",
                    fallbackReason = "API key lacks text_to_speech scope — using Offline TTS."
                )
            } catch (e: Exception) {
                consentManager.recordCloudActivity("TTS", "ERROR_FALLBACK", decision.sanitizedText.length)
                if (!prefs.autoFallbackToOffline) {
                    _routeStatus.value = ActiveSpeechRouteStatus(
                        isCloudActive = false,
                        providerLabel = "ElevenLabs Error",
                        fallbackReason = e.message
                    )
                    throw e
                }
                _routeStatus.value = ActiveSpeechRouteStatus(
                    isCloudActive = false,
                    providerLabel = "Offline Android TTS (Fallback)",
                    fallbackReason = e.message ?: "Cloud voice failed; fell back to offline TTS."
                )
            }
        } else {
            val reason = (decision as? PrivacyDecision.Blocked)?.reason
            _routeStatus.value = ActiveSpeechRouteStatus(
                isCloudActive = false,
                providerLabel = "Offline Android TTS",
                fallbackReason = if (prefs.voiceMode == VoiceMode.ENHANCED_ELEVENLABS) reason else null
            )
        }

        offlineSpeaker.speak(text)
    }

    override fun stop() {
        try {
            cloudSpeaker?.stop()
        } catch (_: Exception) {}
        try {
            offlineSpeaker.stop()
        } catch (_: Exception) {}
    }

    fun getLastOfflineFallbackReason(): String? = _routeStatus.value.fallbackReason

    fun getOfflineVoiceName(): String? {
        return (offlineSpeaker as? com.mnemo.app.feature.voice.tts.OfflineTtsManager)?.getSelectedVoiceName()
    }

    fun shutdown() {
        stop()
        (offlineSpeaker as? com.mnemo.app.feature.voice.tts.OfflineTtsManager)?.shutdown()
    }
}
