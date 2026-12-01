package com.mnemo.app.feature.chat

import com.mnemo.app.feature.voice.core.VoiceState
import com.mnemo.app.feature.voice.provider.ConversationalSessionState
import com.mnemo.app.feature.voice.provider.VoiceMode
import com.mnemo.core.model.MemoryItem

data class ChatUiState(
    val messages: List<ChatMessage> = emptyList(),
    val inputText: String = "",
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val voiceState: VoiceState = VoiceState.IDLE,
    val partialTranscript: String = "",
    val audioLevel: Float = 0f,
    val isAutoSpeakEnabled: Boolean = true,
    val voiceMode: VoiceMode = VoiceMode.PRIVATE_OFFLINE,
    val voiceModeLabel: String = "Offline Voice",
    val isCloudVoiceActive: Boolean = false,
    val lastFallbackReason: String? = null,
    val lastFailedQuery: String? = null,
    val suggestedFollowUps: List<String> = emptyList(),
    val pendingClarificationItems: List<MemoryItem> = emptyList(),
    val hasConvAiConsent: Boolean = false,
    val conversationalState: ConversationalSessionState = ConversationalSessionState()
)
