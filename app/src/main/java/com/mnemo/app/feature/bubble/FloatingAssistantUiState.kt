package com.mnemo.app.feature.bubble

import com.mnemo.app.feature.voice.core.VoiceState
import com.mnemo.app.feature.voice.stt.VoskModelLoader
import com.mnemo.core.model.AssistantError
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.SourceReference

/**
 * UI state for the floating overlay assistant panel.
 */
data class FloatingAssistantUiState(
    val isExpanded: Boolean = false,
    val queryInput: String = "",
    val isLoading: Boolean = false,
    val lastSubmittedQuery: String? = null,
    val responseMessage: String? = null,
    val sources: List<SourceReference> = emptyList(),
    val dataItems: List<MemoryItem> = emptyList(),
    val requiresConfirmation: Boolean = false,
    val error: AssistantError? = null,
    val voiceState: VoiceState = VoiceState.IDLE,
    val partialTranscript: String = "",
    val audioLevel: Float = 0f,
    val micStatusHint: String? = null,
    val voiceModeLabel: String = "Offline • On-Device",
    val isCloudVoiceActive: Boolean = false,
    val modelLoadState: VoskModelLoader.ModelLoadState = VoskModelLoader.ModelLoadState.NOT_LOADED,
    val modelProfileLabel: String = "en-US",
    val correctedTranscriptPreview: String? = null,
    val pendingCorrectionPrompt: String? = null,
    val pendingCorrectionAlias: String? = null,
    val pendingCorrectionTarget: String? = null,
    val pendingCorrectionTargetId: String? = null,
    val pendingCorrectionPhone: String? = null,
    val pendingCorrectionContextType: String = "CONTACT",
    val pendingCorrectionRawQuery: String? = null,
    val pendingCorrectionRewrittenQuery: String? = null,
    val isPermissionMissing: Boolean = false
) {
    val hasResult: Boolean
        get() = responseMessage != null || error != null

    val isListening: Boolean
        get() = voiceState == VoiceState.LISTENING || voiceState == VoiceState.PROCESSING

    val isSpeaking: Boolean
        get() = voiceState == VoiceState.SPEAKING
}
