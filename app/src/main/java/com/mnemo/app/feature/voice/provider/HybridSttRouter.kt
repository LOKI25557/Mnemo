package com.mnemo.app.feature.voice.provider

import com.mnemo.app.feature.voice.stt.SpeechTranscriptEvent
import com.mnemo.app.feature.voice.stt.VoskSpeechRecognizer
import com.mnemo.core.model.speech.SpeechRecognizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * Routes STT between local [VoskSpeechRecognizer] (default Private Voice mode) and
 * optional [cloudRecognizer] (ElevenLabs Scribe in opt-in Enhanced Voice mode),
 * guaranteeing seamless fallback to local Vosk if cloud STT is unavailable or fails.
 */
class HybridSttRouter(
    private val offlineRecognizer: SpeechRecognizer,
    private val cloudRecognizer: SpeechRecognizer?,
    private val consentManager: VoiceConsentManager,
    private val networkMonitor: NetworkAvailabilityMonitor,
    private val privacyGateway: VoicePrivacyGateway = VoicePrivacyGateway(),
    private val isHybridFlavor: Boolean = false
) : SpeechRecognizer {

    override fun isAvailable(): Boolean =
        offlineRecognizer.isAvailable() || (isHybridFlavor && cloudRecognizer?.isAvailable() == true)

    fun startListeningEvents(): Flow<SpeechTranscriptEvent> {
        val prefs = consentManager.state.value
        val decision = privacyGateway.evaluateForCloudStt(
            preferences = prefs,
            isNetworkAvailable = networkMonitor.isNetworkAvailable(),
            isHybridFlavor = isHybridFlavor
        )

        if (cloudRecognizer != null && decision is PrivacyDecision.Allowed && cloudRecognizer.isAvailable()) {
            return flow {
                var emitted = false
                try {
                    cloudRecognizer.startListening().collect { text ->
                        if (text.isNotBlank()) {
                            emitted = true
                            emit(SpeechTranscriptEvent(text = text, isFinal = true))
                        }
                    }
                    if (!emitted) {
                        emitAll(offlineEventsFlow())
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    // Recover captured PCM immediately via offline Vosk before starting a new stream
                    val pcmMethod = cloudRecognizer.javaClass.methods.firstOrNull { it.name == "consumeLastCapturedPcm" }
                    val capturedPcm = runCatching { pcmMethod?.invoke(cloudRecognizer) as? ByteArray }.getOrNull()
                    if (capturedPcm != null && offlineRecognizer is VoskSpeechRecognizer) {
                        val recovered = runCatching { offlineRecognizer.transcribePcm(capturedPcm) }.getOrDefault("")
                        if (recovered.isNotBlank()) {
                            emitted = true
                            emit(SpeechTranscriptEvent(text = recovered, isFinal = true))
                            return@flow
                        }
                    }
                    if (!emitted) {
                        emitAll(offlineEventsFlow())
                    }
                }
            }
        }
        return offlineEventsFlow()
    }

    override fun startListening(): Flow<String> = startListeningEvents().map { it.text }

    fun requestFinishAndFlush() {
        runCatching {
            cloudRecognizer?.javaClass?.methods?.firstOrNull { it.name == "requestFinishAndFlush" }?.invoke(cloudRecognizer)
        }
        if (offlineRecognizer is VoskSpeechRecognizer) {
            offlineRecognizer.requestFinishAndFlush()
        }
    }

    override suspend fun stopListening() {
        try {
            cloudRecognizer?.stopListening()
        } catch (_: Exception) {}
        try {
            offlineRecognizer.stopListening()
        } catch (_: Exception) {}
    }

    private fun offlineEventsFlow(): Flow<SpeechTranscriptEvent> =
        if (offlineRecognizer is VoskSpeechRecognizer) {
            offlineRecognizer.startListeningEvents()
        } else {
            offlineRecognizer.startListening().map { SpeechTranscriptEvent(it, isFinal = true) }
        }
}
