package com.mnemo.app.feature.voice.ui

import com.mnemo.app.feature.voice.core.VoiceState
import com.mnemo.app.feature.voice.core.VoiceUiMode
import com.mnemo.app.feature.voice.core.VoiceUiState
import com.mnemo.app.feature.voice.stt.VoskModelLoader

/**
 * UI State for the Mnemo Voice Assistant & Speech Studio screen.
 */
data class VoiceTestUiState(
    val voiceState: VoiceState = VoiceState.IDLE,
    val voiceUiState: VoiceUiState = VoiceUiState(),
    val audioLevel: Float = 0f,
    val voiceUiMode: VoiceUiMode = VoiceUiMode.IDLE,
    val modelLoadState: VoskModelLoader.ModelLoadState = VoskModelLoader.ModelLoadState.NOT_LOADED,
    val extractionProgress: Float = 0f,
    val recognizedText: String = "",
    val assistantResponse: String = "",
    val answerSources: List<String> = emptyList(),
    val inputText: String = "Hello Mnemo, summarize my recent updates.",
    val isMicPermissionGranted: Boolean = false,
    val isModelAvailable: Boolean = false,
    val modelLocation: String? = null,
    val isTtsAvailable: Boolean = false,
    val ttsVoiceName: String? = null,
    val isAutoAskMnemoEnabled: Boolean = true,
    val errorMessage: String? = null,
    val statusMessage: String? = null
)
