package com.mnemo.app.feature.voice.ui

import com.mnemo.app.feature.voice.core.VoiceState
import com.mnemo.app.feature.voice.stt.VoskModelLoader

/**
 * UI State for the Offline Voice Assistant & Phase 1/2/3 testing screen.
 */
data class VoiceTestUiState(
    val voiceState: VoiceState = VoiceState.IDLE,
    val modelLoadState: VoskModelLoader.ModelLoadState = VoskModelLoader.ModelLoadState.NOT_LOADED,
    val extractionProgress: Float = 0f,
    val recognizedText: String = "",
    val assistantResponse: String = "",
    val inputText: String = "Hello Mnemo, this is completely offline voice synthesis.",
    val isMicPermissionGranted: Boolean = false,
    val isModelAvailable: Boolean = false,
    val modelLocation: String? = null,
    val isTtsAvailable: Boolean = false,
    val ttsVoiceName: String? = null,
    val isAutoAskMnemoEnabled: Boolean = true,
    val errorMessage: String? = null,
    val statusMessage: String? = null
)
