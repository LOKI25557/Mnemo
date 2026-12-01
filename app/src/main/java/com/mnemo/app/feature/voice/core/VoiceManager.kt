package com.mnemo.app.feature.voice.core

import android.content.Context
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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * High-level coordinator for offline voice interactions (STT -> Loki AssistantEngine -> TTS).
 * Maintains [VoiceState], enforces mutual exclusion between listening and speaking,
 * and encapsulates all voice lifecycle operations within the voice feature module.
 */
class VoiceManager(
    private val context: Context,
    val modelLoader: VoskModelLoader = VoskModelLoader(context),
    val recognizer: SpeechRecognizer = VoskSpeechRecognizer(context, modelLoader),
    val speaker: SpeechSpeaker = OfflineTtsManager(context),
    private val assistantEngine: AssistantEngine? = null
) {
    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val coordinationMutex = Mutex()
    private val queryMutex = Mutex()

    private val _voiceState = MutableStateFlow(VoiceState.IDLE)
    val voiceState: StateFlow<VoiceState> = _voiceState.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    val modelLoadState: StateFlow<VoskModelLoader.ModelLoadState> = modelLoader.loadState

    fun isModelAvailable(): Boolean = modelLoader.isModelAvailable()

    fun getDetectedModelPath(): String? = modelLoader.getDetectedModelPath()

    fun getSelectedVoiceName(): String? = (speaker as? OfflineTtsManager)?.getSelectedVoiceName()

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
    suspend fun startListening(): Flow<String> = coordinationMutex.withLock {
        speaker.stop()

        _errorMessage.value = null
        _voiceState.value = VoiceState.LISTENING

        recognizer.startListening()
            .onStart {
                _voiceState.value = VoiceState.LISTENING
            }
            .onEach {
                _voiceState.value = VoiceState.PROCESSING
            }
            .catch { exception ->
                if (exception is CancellationException) {
                    if (_voiceState.value == VoiceState.LISTENING || _voiceState.value == VoiceState.PROCESSING) {
                        _voiceState.value = VoiceState.IDLE
                    }
                    throw exception
                }
                _voiceState.value = VoiceState.ERROR
                _errorMessage.value = exception.message ?: "Voice recognition failed."
                throw exception
            }
            .onCompletion { cause ->
                if (cause == null && (_voiceState.value == VoiceState.LISTENING || _voiceState.value == VoiceState.PROCESSING)) {
                    _voiceState.value = VoiceState.IDLE
                }
            }
    }

    /**
     * Stops active microphone capture.
     */
    suspend fun stopListening() {
        coordinationMutex.withLock {
            recognizer.stopListening()
            if (_voiceState.value == VoiceState.LISTENING || _voiceState.value == VoiceState.PROCESSING) {
                _voiceState.value = VoiceState.IDLE
            }
        }
    }

    /**
     * Phase 2 Pipeline: Sends recognized [query] to Loki's [AssistantEngine],
     * transitions through [VoiceState.THINKING] -> [VoiceState.SPEAKING],
     * speaks the response via offline TTS, and returns the [AssistantResult].
     */
    suspend fun processVoiceQuery(
        query: String,
        speakResponse: Boolean = true
    ): AssistantResult = queryMutex.withLock {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) {
            _voiceState.value = VoiceState.IDLE
            return@withLock AssistantResult.success(
                message = "No speech detected. Please try speaking again.",
                sources = emptyList()
            )
        }

        val engine = assistantEngine
            ?: throw IllegalStateException("Loki AssistantEngine is not connected to VoiceManager.")

        coordinationMutex.withLock {
            recognizer.stopListening()
            speaker.stop()
            _errorMessage.value = null
            _voiceState.value = VoiceState.THINKING
        }

        try {
            val result = engine.processQuery(cleanQuery)

            if (speakResponse && result.message.isNotBlank()) {
                _voiceState.value = VoiceState.SPEAKING
                speaker.speak(result.message)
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
     * Synthesizes and speaks text using strictly offline Android TextToSpeech.
     * Halts any active microphone recording before speech starts.
     */
    suspend fun speak(text: String) {
        coordinationMutex.withLock {
            recognizer.stopListening()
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
            modelLoader.release()
            managerScope.cancel()
        }
    }
}
