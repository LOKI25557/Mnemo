package com.mnemo.app.feature.voice.core

import android.content.Context
import com.mnemo.app.feature.voice.provider.HybridSttRouter
import com.mnemo.app.feature.voice.stt.SpeechTranscriptEvent
import com.mnemo.app.feature.voice.stt.VoskModelLoader
import com.mnemo.app.feature.voice.stt.VoskSpeechRecognizer
import com.mnemo.app.feature.voice.tts.OfflineTtsManager
import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.speech.SpeechRecognizer
import com.mnemo.core.model.speech.SpeechSpeaker
import com.mnemo.intelligence.AssistantEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

/**
 * High-level coordinator for voice interactions (STT -> Mnemo AssistantEngine -> TTS).
 * Maintains [VoiceState] (`IDLE -> LISTENING -> PROCESSING -> THINKING -> SPEAKING -> IDLE`),
 * enforces mutual exclusion between listening and speaking, exposes live partial/final transcripts,
 * and handles timeouts, cancellation, and cleanup cleanly.
 */
class VoiceManager(
    private val context: Context,
    val modelLoader: VoskModelLoader = VoskModelLoader(context),
    val recognizer: SpeechRecognizer = VoskSpeechRecognizer(context, modelLoader),
    val speaker: SpeechSpeaker = OfflineTtsManager(context),
    private val assistantEngine: AssistantEngine? = null,
    private val queryTimeoutMs: Long = DEFAULT_QUERY_TIMEOUT_MS,
    private val audioLevelMeter: AudioLevelMeter = AudioLevelMeter()
) {
    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val coordinationMutex = Mutex()
    private val queryMutex = Mutex()

    private val _voiceState = MutableStateFlow(VoiceState.IDLE)
    val voiceState: StateFlow<VoiceState> = _voiceState.asStateFlow()

    val audioLevel: StateFlow<Float> = audioLevelMeter.level

    val voiceUiState: StateFlow<VoiceUiState> = combine(_voiceState, audioLevelMeter.level) { state, level ->
        VoiceUiState(
            mode = state.toUiMode(),
            level = level
        )
    }.stateIn(managerScope, SharingStarted.Eagerly, VoiceUiState())

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private val _finalTranscript = MutableStateFlow("")
    val finalTranscript: StateFlow<String> = _finalTranscript.asStateFlow()

    private val _latestAlternatives = MutableStateFlow<List<String>>(emptyList())
    val latestAlternatives: StateFlow<List<String>> = _latestAlternatives.asStateFlow()

    val modelLoadState: StateFlow<VoskModelLoader.ModelLoadState> = modelLoader.loadState
    val extractionProgress: StateFlow<Float> = modelLoader.extractionProgress

    fun isModelAvailable(): Boolean = modelLoader.isModelAvailable()

    fun getDetectedModelPath(): String? = modelLoader.getDetectedModelPath()

    fun getSelectedVoiceName(): String? = when (speaker) {
        is OfflineTtsManager -> speaker.getSelectedVoiceName()
        is com.mnemo.app.feature.voice.provider.HybridSpeechRouter -> speaker.getOfflineVoiceName()
        else -> null
    }

    /**
     * Pre-loads/extracts the Vosk acoustic model on Dispatchers.IO so first listening starts immediately.
     */
    suspend fun preloadModel() {
        modelLoader.loadModel()
    }

    /**
     * Starts voice capture via local Vosk recognizer.
     * Guarantees any active speech synthesis is stopped before microphone recording begins.
     */
    suspend fun startListening(): Flow<String> = startListeningEvents().map { it.text }

    /**
     * Starts voice capture emitting [SpeechTranscriptEvent] with partial vs final distinction.
     */
    suspend fun startListeningEvents(): Flow<SpeechTranscriptEvent> = coordinationMutex.withLock {
        val wasSpeaking = _voiceState.value == VoiceState.SPEAKING
        speaker.stop()
        recognizer.stopListening()
        if (wasSpeaking) {
            kotlinx.coroutines.delay(120L)
        }

        _errorMessage.value = null
        _partialTranscript.value = ""
        _finalTranscript.value = ""
        _latestAlternatives.value = emptyList()
        _voiceState.value = VoiceState.LISTENING

        val eventFlow: Flow<SpeechTranscriptEvent> = when (recognizer) {
            is VoskSpeechRecognizer -> recognizer.startListeningEvents()
            is HybridSttRouter -> recognizer.startListeningEvents()
            else -> recognizer.startListening().map { text ->
                SpeechTranscriptEvent(text = text, isFinal = true)
            }
        }

        var listenWallMs = System.currentTimeMillis()
        var listenNanos = System.nanoTime()
        return eventFlow
            .onStart {
                listenWallMs = System.currentTimeMillis()
                listenNanos = System.nanoTime()
                _voiceState.value = VoiceState.LISTENING
                com.mnemo.core.model.telemetry.MnemoTelemetry.record(
                    operationName = "VOICE_LISTEN_START",
                    eventType = com.mnemo.core.model.telemetry.TelemetryEventType.LOCAL_OPERATION,
                    startedAtWallMs = listenWallMs,
                    startedNanos = listenNanos,
                    success = true
                )
            }
            .onEach { event ->
                _voiceState.value = VoiceState.PROCESSING
                if (event.alternatives.isNotEmpty()) {
                    _latestAlternatives.value = (_latestAlternatives.value + event.alternatives).distinct()
                }
                if (event.isFinal) {
                    val accumulated = buildString {
                        if (_finalTranscript.value.isNotBlank()) {
                            append(_finalTranscript.value)
                            append(' ')
                        }
                        append(event.text)
                    }.trim()
                    _finalTranscript.value = accumulated
                    _partialTranscript.value = accumulated
                } else {
                    val combined = buildString {
                        if (_finalTranscript.value.isNotBlank()) {
                            append(_finalTranscript.value)
                            append(' ')
                        }
                        append(event.text)
                    }.trim()
                    _partialTranscript.value = combined
                }
            }
            .catch { exception ->
                audioLevelMeter.reset()
                if (exception is CancellationException) {
                    if (_voiceState.value == VoiceState.LISTENING || _voiceState.value == VoiceState.PROCESSING) {
                        _voiceState.value = VoiceState.IDLE
                    }
                    throw exception
                }
                _voiceState.value = VoiceState.ERROR
                _errorMessage.value = exception.message ?: "Voice recognition failed."
                com.mnemo.core.model.telemetry.MnemoTelemetry.record(
                    operationName = "SPEECH_RECOGNITION",
                    eventType = com.mnemo.core.model.telemetry.TelemetryEventType.LOCAL_OPERATION,
                    startedAtWallMs = listenWallMs,
                    startedNanos = listenNanos,
                    success = false,
                    errorCategory = exception.javaClass.simpleName
                )
                throw exception
            }
            .onCompletion { cause ->
                audioLevelMeter.reset()
                if (cause == null) {
                    val hasTranscript = (_finalTranscript.value.isNotBlank() || _partialTranscript.value.isNotBlank())
                    com.mnemo.core.model.telemetry.MnemoTelemetry.record(
                        operationName = "SPEECH_RECOGNITION",
                        eventType = com.mnemo.core.model.telemetry.TelemetryEventType.LOCAL_OPERATION,
                        startedAtWallMs = listenWallMs,
                        startedNanos = listenNanos,
                        success = hasTranscript,
                        errorCategory = if (hasTranscript) "NONE" else "NO_SPEECH"
                    )
                }
                if (cause == null && (_voiceState.value == VoiceState.LISTENING || _voiceState.value == VoiceState.PROCESSING)) {
                    _voiceState.value = VoiceState.IDLE
                }
            }
    }

    fun requestFinishListening() {
        when (recognizer) {
            is HybridSttRouter -> recognizer.requestFinishAndFlush()
            is VoskSpeechRecognizer -> recognizer.requestFinishAndFlush()
        }
    }

    /**
     * Stops active microphone capture and returns the accumulated recognized transcript.
     */
    suspend fun stopListening(): String {
        return coordinationMutex.withLock {
            audioLevelMeter.reset()
            recognizer.stopListening()
            if (_voiceState.value == VoiceState.LISTENING || _voiceState.value == VoiceState.PROCESSING) {
                _voiceState.value = VoiceState.IDLE
            }
            _finalTranscript.value.ifBlank { _partialTranscript.value }.trim()
        }
    }

    /**
     * Sends recognized [query] to Mnemo's [AssistantEngine],
     * transitions through [VoiceState.THINKING] -> [VoiceState.SPEAKING],
     * speaks the response via the active [SpeechSpeaker], and returns the [AssistantResult].
     */
    suspend fun processVoiceQuery(
        query: String,
        speakResponse: Boolean = true
    ): AssistantResult = queryMutex.withLock {
        val cleanQuery = normalizeSpokenTranscript(query)
        if (cleanQuery.isBlank()) {
            _voiceState.value = VoiceState.IDLE
            return@withLock AssistantResult.success(
                message = "No speech detected. Please try speaking again.",
                sources = emptyList()
            )
        }

        val engine = assistantEngine
            ?: throw IllegalStateException("Mnemo AssistantEngine is not connected to VoiceManager.")

        coordinationMutex.withLock {
            recognizer.stopListening()
            speaker.stop()
            _errorMessage.value = null
            _voiceState.value = VoiceState.THINKING
        }

        try {
            val result = withTimeout(queryTimeoutMs) {
                engine.processQuery(cleanQuery)
            }

            if (speakResponse && result.message.isNotBlank()) {
                _voiceState.value = VoiceState.SPEAKING
                try {
                    speaker.speak(result.message)
                } catch (ttsError: CancellationException) {
                    throw ttsError
                } catch (ttsError: Exception) {
                    // Preserve the AssistantResult while surfacing the TTS error cleanly
                    _errorMessage.value = ttsError.message ?: "Speech output unavailable."
                }
            }

            if (_voiceState.value == VoiceState.THINKING || _voiceState.value == VoiceState.SPEAKING) {
                _voiceState.value = VoiceState.IDLE
            }
            result
        } catch (e: CancellationException) {
            speaker.stop()
            if (_voiceState.value == VoiceState.THINKING || _voiceState.value == VoiceState.SPEAKING) {
                _voiceState.value = VoiceState.IDLE
            }
            throw e
        } catch (e: Exception) {
            _voiceState.value = VoiceState.ERROR
            _errorMessage.value = e.message ?: "Voice assistant query failed."
            throw e
        }
    }

    /**
     * Synthesizes and speaks text using the configured [SpeechSpeaker].
     * Halts any active microphone recording before speech starts.
     */
    suspend fun speak(text: String) {
        coordinationMutex.withLock {
            recognizer.stopListening()
            speaker.stop()
            _errorMessage.value = null
            _voiceState.value = VoiceState.SPEAKING
        }

        try {
            speaker.speak(text)
        } catch (e: CancellationException) {
            speaker.stop()
            if (_voiceState.value == VoiceState.SPEAKING) {
                _voiceState.value = VoiceState.IDLE
            }
            throw e
        } catch (e: Exception) {
            _voiceState.value = VoiceState.ERROR
            _errorMessage.value = e.message ?: "Text-to-speech failed."
            throw e
        } finally {
            if (_voiceState.value == VoiceState.SPEAKING) {
                _voiceState.value = VoiceState.IDLE
            }
        }
    }

    /**
     * Stops active speech playback immediately.
     */
    fun stopSpeaking() {
        speaker.stop()
        if (_voiceState.value == VoiceState.SPEAKING) {
            _voiceState.value = VoiceState.IDLE
        }
    }

    /**
     * Stops both speech recognition and speech synthesis.
     */
    suspend fun stopAll() {
        coordinationMutex.withLock {
            audioLevelMeter.reset()
            speaker.stop()
            recognizer.stopListening()
            _voiceState.value = VoiceState.IDLE
        }
    }

    /**
     * Clears any active error state.
     */
    fun clearError() {
        _errorMessage.value = null
        if (_voiceState.value == VoiceState.ERROR) {
            _voiceState.value = VoiceState.IDLE
        }
    }

    /**
     * Releases all native voice resources.
     */
    fun release() {
        managerScope.launch {
            stopAll()
            (speaker as? OfflineTtsManager)?.shutdown()
            (speaker as? com.mnemo.app.feature.voice.provider.HybridSpeechRouter)?.shutdown()
            modelLoader.release()
            managerScope.cancel()
        }
    }

    companion object {
        const val DEFAULT_QUERY_TIMEOUT_MS = 15_000L

        fun normalizeSpokenTranscript(raw: String): String {
            var q = raw.trim().replace(Regex("\\s+"), " ")
            if (q.isEmpty()) return ""
            q = q.replace(Regex("^(?:hey|ok|okay)\\s+mnemo\\b[:,]?\\s*", RegexOption.IGNORE_CASE), "")
            q = q.replace(Regex("^(?:called|cold|col|carl)\\s+([A-Za-z])", RegexOption.IGNORE_CASE)) { m ->
                "call ${m.groupValues[1]}"
            }
            q = q.replace(Regex("\\bcall\\s+ma['’]?am\\b", RegexOption.IGNORE_CASE), "call mom")
            q = q.replace(Regex("\\bcall\\s+(?:comments?\\s+)?(?:dad\\s+)?call\\s+dead\\b", RegexOption.IGNORE_CASE), "call dad")
            q = q.replace(Regex("\\bcall\\s+dead\\b", RegexOption.IGNORE_CASE), "call dad")
            q = q.replace(Regex("\\bdad\\s+do\\b|\\bdadoo\\b", RegexOption.IGNORE_CASE), "dadu")
            q = q.replace(Regex("\\brecent\\s+call\\b", RegexOption.IGNORE_CASE), "recent calls")
            return q.trim()
        }
    }
}
