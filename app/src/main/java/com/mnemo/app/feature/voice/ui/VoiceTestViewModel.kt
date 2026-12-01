package com.mnemo.app.feature.voice.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mnemo.app.feature.voice.core.VoiceManager
import com.mnemo.app.feature.voice.core.VoiceState
import com.mnemo.app.feature.voice.core.toUiMode
import com.mnemo.app.feature.voice.stt.VoskModelLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewModel managing interactions and state for the Offline Voice Assistant screen
 * (Phase 1 offline STT/TTS + Phase 2 Mnemo AssistantEngine voice pipeline).
 */
class VoiceTestViewModel(
    private val voiceManager: VoiceManager,
    private val context: Context
) : ViewModel() {

    private val _uiState = MutableStateFlow(VoiceTestUiState())
    val uiState: StateFlow<VoiceTestUiState> = _uiState.asStateFlow()

    private var activeListeningJob: Job? = null
    private var activePipelineJob: Job? = null

    init {
        refreshHardwareDiagnostics()

        viewModelScope.launch {
            voiceManager.voiceState.collect { state ->
                _uiState.update {
                    it.copy(
                        voiceState = state,
                        voiceUiMode = state.toUiMode(),
                        voiceUiState = it.voiceUiState.copy(mode = state.toUiMode())
                    )
                }
            }
        }

        viewModelScope.launch {
            voiceManager.audioLevel.collect { level ->
                _uiState.update {
                    it.copy(
                        audioLevel = level,
                        voiceUiState = it.voiceUiState.copy(level = level)
                    )
                }
            }
        }

        viewModelScope.launch {
            voiceManager.modelLoadState.collect { loadState ->
                _uiState.update { it.copy(modelLoadState = loadState) }
                if (loadState == VoskModelLoader.ModelLoadState.READY) {
                    refreshHardwareDiagnostics()
                }
            }
        }

        viewModelScope.launch {
            voiceManager.extractionProgress.collect { progress ->
                _uiState.update { it.copy(extractionProgress = progress) }
            }
        }

        viewModelScope.launch {
            voiceManager.errorMessage.collect { error ->
                if (error != null) {
                    _uiState.update { it.copy(errorMessage = error) }
                }
            }
        }

        // Pre-extract/load bundled Vosk model off the main thread on first open
        if (voiceManager.isModelAvailable()) {
            viewModelScope.launch {
                try {
                    _uiState.update { it.copy(statusMessage = "Preparing offline Vosk speech model...") }
                    voiceManager.preloadModel()
                    refreshHardwareDiagnostics()
                    _uiState.update { it.copy(statusMessage = "Offline speech model ready.") }
                } catch (e: Exception) {
                    _uiState.update {
                        it.copy(
                            errorMessage = e.message ?: "Failed to load offline Vosk model.",
                            statusMessage = null
                        )
                    }
                }
            }
        }
    }

    fun refreshHardwareDiagnostics() {
        val hasMicPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        val isModelAvailable = voiceManager.isModelAvailable()
        val modelPath = voiceManager.getDetectedModelPath()
        val isTtsAvailable = voiceManager.speaker.isAvailable()
        val voiceName = voiceManager.getSelectedVoiceName()

        _uiState.update {
            it.copy(
                isMicPermissionGranted = hasMicPermission,
                isModelAvailable = isModelAvailable,
                modelLocation = modelPath,
                isTtsAvailable = isTtsAvailable,
                ttsVoiceName = voiceName
            )
        }
    }

    fun onPermissionResult(isGranted: Boolean) {
        _uiState.update { it.copy(isMicPermissionGranted = isGranted) }
        if (!isGranted) {
            _uiState.update {
                it.copy(
                    errorMessage = "Microphone permission is required for speech-to-text. Please grant permission in settings.",
                    voiceState = VoiceState.ERROR
                )
            }
        } else {
            clearError()
            refreshHardwareDiagnostics()
        }
    }

    fun setAutoAskMnemoEnabled(enabled: Boolean) {
        _uiState.update { it.copy(isAutoAskMnemoEnabled = enabled) }
    }

    fun startListening() {
        if (!_uiState.value.isMicPermissionGranted) {
            _uiState.update {
                it.copy(
                    errorMessage = "Microphone permission not granted. Cannot start speech recognition.",
                    voiceState = VoiceState.ERROR
                )
            }
            return
        }

        if (!_uiState.value.isModelAvailable && !voiceManager.recognizer.isAvailable()) {
            _uiState.update {
                it.copy(
                    errorMessage = "Speech engine not ready. Grant mic access or wait for offline model extraction.",
                    voiceState = VoiceState.ERROR
                )
            }
            return
        }

        clearError()
        _uiState.update {
            it.copy(
                recognizedText = "",
                statusMessage = "Listening for offline speech..."
            )
        }

        activeListeningJob?.cancel()
        activeListeningJob = viewModelScope.launch {
            try {
                voiceManager.startListening().collect { transcript ->
                    _uiState.update { current ->
                        current.copy(
                            recognizedText = transcript,
                            statusMessage = "Speech detected."
                        )
                    }
                }
            } catch (_: CancellationException) {
                // Normal cancellation when user stops listening
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        errorMessage = e.message ?: "Speech recognition encountered an error.",
                        statusMessage = null
                    )
                }
            }
        }
    }

    fun stopListening(submitToMnemo: Boolean = _uiState.value.isAutoAskMnemoEnabled) {
        val job = activeListeningJob
        viewModelScope.launch {
            if (job != null && job.isActive) {
                voiceManager.requestFinishListening()
                val completed = kotlinx.coroutines.withTimeoutOrNull(3_500L) {
                    job.join()
                    true
                } ?: false
                if (!completed) {
                    job.cancel()
                    voiceManager.stopListening()
                }
            } else {
                voiceManager.stopListening()
            }
            activeListeningJob = null
            val transcript = _uiState.value.recognizedText.trim()
            if (submitToMnemo && transcript.isNotBlank()) {
                askMnemoWithTranscript(transcript)
            } else {
                _uiState.update {
                    it.copy(
                        statusMessage = if (transcript.isBlank()) {
                            "Listening stopped (no speech detected)."
                        } else {
                            "Listening stopped."
                        }
                    )
                }
            }
        }
    }

    fun askMnemoWithTranscript(transcript: String = _uiState.value.recognizedText) {
        val cleanQuery = transcript.trim()
        if (cleanQuery.isBlank()) {
            _uiState.update {
                it.copy(
                    statusMessage = "No speech recognized. Please speak a question first."
                )
            }
            return
        }

        clearError()
        activePipelineJob?.cancel()
        activePipelineJob = viewModelScope.launch {
            try {
                _uiState.update {
                    it.copy(statusMessage = "Thinking with Mnemo on-device...")
                }
                val result = voiceManager.processVoiceQuery(
                    query = cleanQuery,
                    speakResponse = true
                )
                _uiState.update {
                    it.copy(
                        assistantResponse = result.message,
                        answerSources = result.sources.take(3).map { s -> "${s.sourceType.name}: ${s.title}" },
                        statusMessage = if (result.isSuccess) {
                            "Mnemo response completed."
                        } else {
                            result.error?.message ?: "Mnemo could not complete the request."
                        }
                    )
                }
            } catch (_: CancellationException) {
                _uiState.update { it.copy(statusMessage = "Voice interaction cancelled.") }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        errorMessage = e.message ?: "Voice assistant interaction failed.",
                        statusMessage = null
                    )
                }
            }
        }
    }

    fun onInputTextChanged(newText: String) {
        _uiState.update { it.copy(inputText = newText) }
    }

    fun speakText(textToSpeak: String = _uiState.value.inputText) {
        val trimmed = textToSpeak.trim()
        if (trimmed.isEmpty()) {
            _uiState.update {
                it.copy(
                    errorMessage = "Please enter non-empty text to synthesize.",
                    voiceState = VoiceState.ERROR
                )
            }
            return
        }

        clearError()
        _uiState.update { it.copy(statusMessage = "Synthesizing text aloud offline...") }

        activePipelineJob?.cancel()
        activePipelineJob = viewModelScope.launch {
            try {
                voiceManager.speak(trimmed)
                _uiState.update { it.copy(statusMessage = "Speech playback completed.") }
            } catch (_: CancellationException) {
                _uiState.update { it.copy(statusMessage = "Speech stopped.") }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        errorMessage = e.message ?: "Text-to-speech encountered an error.",
                        statusMessage = null
                    )
                }
            }
        }
    }

    fun stopSpeaking() {
        activePipelineJob?.cancel()
        activePipelineJob = null
        voiceManager.stopSpeaking()
        _uiState.update { it.copy(statusMessage = "Speech stopped.") }
    }

    fun stopAll() {
        activeListeningJob?.cancel()
        activeListeningJob = null
        activePipelineJob?.cancel()
        activePipelineJob = null
        viewModelScope.launch {
            voiceManager.stopAll()
        }
    }

    fun clearTranscript() {
        _uiState.update {
            it.copy(
                recognizedText = "",
                assistantResponse = "",
                statusMessage = null
            )
        }
    }

    fun clearError() {
        voiceManager.clearError()
        _uiState.update { it.copy(errorMessage = null) }
    }

    override fun onCleared() {
        super.onCleared()
        activeListeningJob?.cancel()
        activePipelineJob?.cancel()
        viewModelScope.launch {
            voiceManager.stopAll()
        }
    }
}
