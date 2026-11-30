package com.mnemo.app.feature.voice.ui

import com.mnemo.app.feature.voice.core.VoiceState

/**
 * UI State for the Phase 1 Voice testing screen.
 */
data class VoiceTestUiState(
    val voiceState: VoiceState = VoiceState.IDLE,
    val recognizedText: String = "",
    val inputText: String = "Hello Mnemo, this is completely offline voice synthesis.",
    val isMicPermissionGranted: Boolean = false,
    val isModelAvailable: Boolean = false,
    val modelLocation: String? = null,
    val isTtsAvailable: Boolean = false,
    val ttsVoiceName: String? = null,
    val errorMessage: String? = null,
    val statusMessage: String? = null
)
