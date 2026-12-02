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
    private val isHybridFlavor: Boolean = false,
    private val platformRecognizer: SpeechRecognizer? = null
) : SpeechRecognizer {

    override fun isAvailable(): Boolean =
        offlineRecognizer.isAvailable() ||
            (isHybridFlavor && (cloudRecognizer?.isAvailable() == true || platformRecognizer?.isAvailable() == true))

    fun isCloudSttRejected(): Boolean {
        val method = cloudRecognizer?.javaClass?.methods?.firstOrNull { it.name == "isCloudPermissionDenied" }
        return (runCatching { method?.invoke(cloudRecognizer) as? Boolean }.getOrNull()) == true
    }

    fun startListeningEvents(): Flow<SpeechTranscriptEvent> {
        val prefs = consentManager.state.value
        val online = networkMonitor.isNetworkAvailable()
        val decision = privacyGateway.evaluateForCloudStt(
            preferences = prefs,
            isNetworkAvailable = online,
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
                        emitAll(hybridOrOfflineFallbackFlow(prefs.voiceMode, online))
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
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
                        emitAll(hybridOrOfflineFallbackFlow(prefs.voiceMode, online))
                    }
                }
            }
        }
        return hybridOrOfflineFallbackFlow(prefs.voiceMode, online)
    }

    override fun startListening(): Flow<String> = startListeningEvents().map { it.text }

    fun requestFinishAndFlush() {
        runCatching {
            cloudRecognizer?.javaClass?.methods?.firstOrNull { it.name == "requestFinishAndFlush" }?.invoke(cloudRecognizer)
        }
        runCatching {
            platformRecognizer?.javaClass?.methods?.firstOrNull { it.name == "requestFinishAndFlush" }?.invoke(platformRecognizer)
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
            platformRecognizer?.stopListening()
        } catch (_: Exception) {}
        try {
            offlineRecognizer.stopListening()
        } catch (_: Exception) {}
    }

    private fun hybridOrOfflineFallbackFlow(mode: VoiceMode, isOnline: Boolean): Flow<SpeechTranscriptEvent> {
        val plat = platformRecognizer
        if (isHybridFlavor && mode != VoiceMode.PRIVATE_OFFLINE && isOnline && plat != null && plat.isAvailable()) {
            return flow {
                var emitted = false
                try {
                    platformEventsFlow(plat).collect { ev ->
                        if (ev.text.isNotBlank()) emitted = true
                        emit(ev)
                    }
                    if (!emitted) {
                        emitAll(offlineEventsFlow())
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    if (!emitted) {
                        emitAll(offlineEventsFlow())
                    }
                }
            }
        }
        return offlineEventsFlow()
    }

    @Suppress("UNCHECKED_CAST")
    private fun platformEventsFlow(plat: SpeechRecognizer): Flow<SpeechTranscriptEvent> {
        val method = plat.javaClass.methods.firstOrNull { it.name == "startListeningEvents" }
        val customFlow = runCatching { method?.invoke(plat) as? Flow<SpeechTranscriptEvent> }.getOrNull()
        return customFlow ?: plat.startListening().map { SpeechTranscriptEvent(it, isFinal = true) }
    }

    private fun offlineEventsFlow(): Flow<SpeechTranscriptEvent> =
        if (offlineRecognizer is VoskSpeechRecognizer) {
            offlineRecognizer.startListeningEvents()
        } else {
            offlineRecognizer.startListening().map { SpeechTranscriptEvent(it, isFinal = true) }
        }
}
