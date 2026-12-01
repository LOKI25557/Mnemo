package com.mnemo.app.feature.voice.provider

import kotlinx.coroutines.flow.StateFlow

enum class ConversationalConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    DISCONNECTING,
    ERROR
}

enum class ConversationalAgentMode {
    LISTENING,
    SPEAKING
}

data class ConversationalTranscriptEntry(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val isTentative: Boolean = false,
    val timestamp: Long = System.currentTimeMillis(),
    val toolInvoked: String? = null
)

data class ConversationalSessionState(
    val isSupportedInFlavor: Boolean = false,
    val connectionState: ConversationalConnectionState = ConversationalConnectionState.DISCONNECTED,
    val agentMode: ConversationalAgentMode = ConversationalAgentMode.LISTENING,
    val isMuted: Boolean = false,
    val conversationId: String? = null,
    val audioLevel: Float = 0f,
    val lastToolCallSummary: String? = null,
    val transcriptEntries: List<ConversationalTranscriptEntry> = emptyList(),
    val errorMessage: String? = null
)

/**
 * Flavor-agnostic bridge for ElevenLabs Conversational AI sessions.
 * Implemented with the official ElevenLabs Kotlin SDK in `:app` `hybrid` flavor,
 * and as a safe disabled stub in the `offline` flavor.
 */
interface ConversationalAgentBridge {
    val sessionState: StateFlow<ConversationalSessionState>

    fun isAvailable(): Boolean
    suspend fun startSession(textOnly: Boolean = false)
    suspend fun endSession()
    suspend fun toggleMute()
    suspend fun setMuted(muted: Boolean)
    fun sendTextMessage(message: String)
    fun clearTranscript()
    fun clearError()
}
