package com.mnemo.app.feature.voice.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mnemo.app.feature.voice.core.VoiceManager
import com.mnemo.app.feature.voice.core.VoiceState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewModel managing interactions and state for the Phase 1 Offline Voice testing screen.
 */
class VoiceTestViewModel(
    private val voiceManager: VoiceManager,
    private val context: Context
) : ViewModel() {

    private val _uiState = MutableStateFlow(VoiceTestUiState())
    val uiState: StateFlow<VoiceTestUiState> = _uiState.asStateFlow()

    private var activeListeningJob: Job? = null

    init {
        refreshHardwareDiagnostics()

        viewModelScope.launch {
            voiceManager.voiceState.collect { state ->
                _uiState.update { it.copy(voiceState = state) }
            }
        }

        viewModelScope.launch {
            voiceManager.errorMessage.collect { error ->
                if (error != null) {
                    _uiState.update { it.copy(errorMessage = error) }
                }
            }
        }
    }

    fun refreshHardwareDiagnostics() {
        val hasMicPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        val isModelAvailable = voiceManager.modelLoader.isModelAvailable()
        val modelPath = voiceManager.modelLoader.getDetectedModelPath()
        val isTtsAvailable = voiceManager.speaker.isAvailable()
        val voiceName = voiceManager.speaker.getSelectedVoiceName()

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

        if (!_uiState.value.isModelAvailable) {
            _uiState.update {
                it.copy(
                    errorMessage = "Vosk offline model not found. Place model in app internal storage (files/vosk-model) or bundle in assets/model-en-us.",
                    voiceState = VoiceState.ERROR
                )
            }
            return
        }

        clearError()
        _uiState.update { it.copy(statusMessage = "Listening for offline speech...") }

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

    fun stopListening() {
        activeListeningJob?.cancel()
        activeListeningJob = null
        viewModelScope.launch {
            voiceManager.stopListening()
            _uiState.update { it.copy(statusMessage = "Listening stopped.") }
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

        viewModelScope.launch {
            try {
                voiceManager.speak(trimmed)
                _uiState.update { it.copy(statusMessage = "Speech playback completed.") }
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
        voiceManager.stopSpeaking()
        _uiState.update { it.copy(statusMessage = "Speech stopped.") }
    }

    fun clearTranscript() {
        _uiState.update { it.copy(recognizedText = "", statusMessage = null) }
    }

    fun clearError() {
        voiceManager.clearError()
        _uiState.update { it.copy(errorMessage = null) }
    }

    override fun onCleared() {
        super.onCleared()
        activeListeningJob?.cancel()
        voiceManager.release()
    }
}
