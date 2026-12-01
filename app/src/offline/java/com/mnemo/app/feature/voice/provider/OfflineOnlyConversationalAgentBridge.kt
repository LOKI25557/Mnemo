package com.mnemo.app.feature.voice.provider

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Offline flavor stub for Conversational AI: clearly reports cloud agents are disabled in offline builds.
 */
class OfflineOnlyConversationalAgentBridge : ConversationalAgentBridge {
    private val _sessionState = MutableStateFlow(
        ConversationalSessionState(
            isSupportedInFlavor = false,
            connectionState = ConversationalConnectionState.DISCONNECTED
        )
    )
    override val sessionState: StateFlow<ConversationalSessionState> = _sessionState.asStateFlow()

    override fun isAvailable(): Boolean = false

    override suspend fun startSession(textOnly: Boolean) {
        _sessionState.value = _sessionState.value.copy(
            errorMessage = "ElevenLabs Conversational AI is unavailable in the offline-only build."
        )
    }

    override suspend fun endSession() {}
    override suspend fun toggleMute() {}
    override suspend fun setMuted(muted: Boolean) {}
    override fun sendTextMessage(message: String) {}
    override fun clearTranscript() {}
    override fun clearError() {
        _sessionState.value = _sessionState.value.copy(errorMessage = null)
    }
}
