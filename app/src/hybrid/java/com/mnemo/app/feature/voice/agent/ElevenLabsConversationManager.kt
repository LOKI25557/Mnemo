package com.mnemo.app.feature.voice.agent

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.mnemo.app.feature.voice.core.VoiceManager
import com.mnemo.app.feature.voice.provider.ConversationalAgentBridge
import com.mnemo.app.feature.voice.provider.ConversationalAgentMode
import com.mnemo.app.feature.voice.provider.ConversationalConnectionState
import com.mnemo.app.feature.voice.provider.ConversationalSessionState
import com.mnemo.app.feature.voice.provider.ConversationalTranscriptEntry
import com.mnemo.app.feature.voice.provider.ElevenLabsConfig
import com.mnemo.app.feature.voice.provider.LocalHandoffEvent
import com.mnemo.app.feature.voice.provider.NetworkAvailabilityMonitor
import com.mnemo.app.feature.voice.provider.VoiceConsentManager
import com.mnemo.app.feature.voice.provider.VoicePrivacyGateway
import com.mnemo.app.feature.voice.tts.ElevenLabsApiClient
import com.mnemo.intelligence.AssistantEngine
import io.elevenlabs.ConversationClient
import io.elevenlabs.ConversationConfig
import io.elevenlabs.ConversationSession
import io.elevenlabs.models.ConversationMode
import io.elevenlabs.models.ConversationStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/**
 * Manages real-time ElevenLabs Conversational AI sessions via the official
 * `io.elevenlabs:elevenlabs-android` Kotlin SDK.
 *
 * Key guarantees:
 * - Registers the `ask_mnemo` [MnemoClientTool] in [ConversationConfig].
 * - Prevents simultaneous microphone capture by stopping [VoiceManager] (Vosk/TTS) before starting.
 * - Supports public agent ID (`agent_2701m8r6p4gae8xa1ksabq0nnktd`) and private backend tokens.
 * - Enforces explicit cloud consent, RECORD_AUDIO permission, and network checks.
 */
class ElevenLabsConversationManager(
    private val context: Context,
    private val assistantEngine: AssistantEngine,
    private val consentManager: VoiceConsentManager,
    private val networkMonitor: NetworkAvailabilityMonitor,
    private val apiClient: ElevenLabsApiClient,
    private val privacyGateway: VoicePrivacyGateway,
    private val voiceManagerProvider: () -> VoiceManager
) : ConversationalAgentBridge {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sessionMutex = Mutex()

    @Volatile
    private var activeSession: ConversationSession? = null

    private val _sessionState = MutableStateFlow(
        ConversationalSessionState(isSupportedInFlavor = true)
    )
    override val sessionState: StateFlow<ConversationalSessionState> = _sessionState.asStateFlow()

    override fun isAvailable(): Boolean {
        val prefs = consentManager.state.value
        return prefs.hasConvAiConsent &&
            networkMonitor.isNetworkAvailable() &&
            prefs.agentId.isNotBlank()
    }

    override suspend fun startSession(textOnly: Boolean) {
        sessionMutex.withLock {
            val prefs = consentManager.state.value
            if (!prefs.hasConvAiConsent) {
                _sessionState.update {
                    it.copy(
                        connectionState = ConversationalConnectionState.ERROR,
                        errorMessage = "Please enable ElevenLabs Conversational AI consent in Voice Settings first."
                    )
                }
                return
            }

            if (!networkMonitor.isNetworkAvailable()) {
                _sessionState.update {
                    it.copy(
                        connectionState = ConversationalConnectionState.ERROR,
                        errorMessage = "Internet connection unavailable. Use Offline Voice mode instead."
                    )
                }
                return
            }

            if (!textOnly && ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                _sessionState.update {
                    it.copy(
                        connectionState = ConversationalConnectionState.ERROR,
                        errorMessage = "Microphone permission (RECORD_AUDIO) is required for live voice conversation."
                    )
                }
                return
            }

            // Prevent simultaneous microphone capture by stopping Vosk STT and offline TTS first
            try {
                voiceManagerProvider().stopAll()
            } catch (_: Exception) {}

            // End any prior session cleanly
            try {
                activeSession?.endSession()
            } catch (_: Exception) {}
            activeSession = null

            _sessionState.update {
                it.copy(
                    connectionState = ConversationalConnectionState.CONNECTING,
                    errorMessage = null,
                    isMuted = false
                )
            }

            try {
                val agentId = prefs.agentId.ifBlank { ElevenLabsConfig.DEFAULT_AGENT_ID }
                val conversationToken = if (prefs.usePrivateAgentToken) {
                    runCatching { apiClient.fetchConversationToken(agentId) }.getOrNull()
                } else {
                    null
                }

                val mnemoTool = MnemoClientTool(
                    assistantEngine = assistantEngine,
                    consentManager = consentManager,
                    privacyGateway = privacyGateway,
                    onToolExecuted = { query, summary, _ ->
                        _sessionState.update { state ->
                            state.copy(
                                lastToolCallSummary = "ask_mnemo(\"$query\") -> ${summary.take(100)}"
                            )
                        }
                    },
                    onPrivateLocalHandoff = { query, localResult ->
                        _sessionState.update { state ->
                            state.copy(
                                latestLocalHandoff = LocalHandoffEvent(
                                    id = UUID.randomUUID().toString(),
                                    query = query,
                                    result = localResult
                                )
                            )
                        }
                    }
                )

                val config = ConversationConfig(
                    agentId = if (conversationToken == null) agentId else null,
                    conversationToken = conversationToken,
                    textOnly = textOnly,
                    clientTools = mapOf(
                        MnemoClientTool.TOOL_NAME to mnemoTool
                    ),
                    onConnect = { conversationId ->
                        consentManager.recordCloudActivity("CONVAI_CONNECT", "CONNECTED", 0)
                        _sessionState.update {
                            it.copy(
                                connectionState = ConversationalConnectionState.CONNECTED,
                                conversationId = conversationId,
                                errorMessage = null
                            )
                        }
                        scope.launch {
                            kotlinx.coroutines.delay(300)
                            runCatching {
                                activeSession?.sendContextualUpdate(
                                    "SYSTEM CONTEXT: You are Mnemo Voice Assistant running inside the Mnemo Android app. " +
                                        "Always respond concisely in English. For all local phone requests (calling contacts, " +
                                        "finding phone numbers, checking Gmail, call logs, messages, calendar, photos, files, or opening apps), " +
                                        "the Mnemo app executes them automatically on-device and renders the result card on screen. " +
                                        "Never say you lack access to contacts, calls, or device data; instead confirm warmly that Mnemo pulled it up on screen."
                                )
                            }
                        }
                    },
                    onStatusChange = { status ->
                        val mapped = when (status) {
                            ConversationStatus.DISCONNECTED -> ConversationalConnectionState.DISCONNECTED
                            ConversationStatus.CONNECTING -> ConversationalConnectionState.CONNECTING
                            ConversationStatus.CONNECTED -> ConversationalConnectionState.CONNECTED
                            ConversationStatus.DISCONNECTING -> ConversationalConnectionState.DISCONNECTING
                            ConversationStatus.ERROR -> ConversationalConnectionState.ERROR
                        }
                        _sessionState.update { it.copy(connectionState = mapped) }
                    },
                    onModeChange = { mode ->
                        val mappedMode = when (mode) {
                            ConversationMode.LISTENING -> ConversationalAgentMode.LISTENING
                            ConversationMode.SPEAKING -> ConversationalAgentMode.SPEAKING
                        }
                        _sessionState.update { it.copy(agentMode = mappedMode) }
                    },
                    onAudioLevelChanged = { level ->
                        _sessionState.update { it.copy(audioLevel = level.coerceIn(0f, 1f)) }
                    },
                    onTentativeUserTranscriptEvent = { text, _ ->
                        if (text.isNotBlank()) {
                            upsertTentativeUserTranscript(text)
                        }
                    },
                    onUserTranscriptEvent = { text, _ ->
                        if (text.isNotBlank()) {
                            finalizeUserTranscript(text)
                        }
                    },
                    onAgentResponseEvent = { text, _ ->
                        if (text.isNotBlank()) {
                            appendAgentMessage(text)
                        }
                    },
                    onAgentResponseCorrectionEvent = { text, _ ->
                        if (text.isNotBlank()) {
                            replaceLastAgentMessage(text)
                        }
                    },
                    onInterruption = {
                        _sessionState.update { it.copy(agentMode = ConversationalAgentMode.LISTENING) }
                    },
                    onDisconnect = { details ->
                        activeSession = null
                        val disconnectError = if (details is io.elevenlabs.models.DisconnectionDetails.Error) {
                            details.exception.message ?: "Session disconnected unexpectedly."
                        } else {
                            null
                        }
                        _sessionState.update {
                            it.copy(
                                connectionState = ConversationalConnectionState.DISCONNECTED,
                                audioLevel = 0f,
                                errorMessage = disconnectError
                            )
                        }
                    },
                    onError = { code, message ->
                        _sessionState.update {
                            it.copy(
                                connectionState = ConversationalConnectionState.ERROR,
                                errorMessage = message ?: "Conversational AI error (code $code)"
                            )
                        }
                    }
                )

                val session = ConversationClient.startSession(config, context.applicationContext)
                activeSession = session

                // Observe mute state directly from SDK session
                scope.launch {
                    session.isMuted.collect { muted ->
                        _sessionState.update { it.copy(isMuted = muted) }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                activeSession = null
                _sessionState.update {
                    it.copy(
                        connectionState = ConversationalConnectionState.ERROR,
                        errorMessage = e.message ?: "Failed to connect to ElevenLabs Conversational AI."
                    )
                }
            }
        }
    }

    override suspend fun endSession() {
        sessionMutex.withLock {
            try {
                activeSession?.endSession()
            } catch (_: Exception) {
            } finally {
                activeSession = null
                _sessionState.update {
                    it.copy(
                        connectionState = ConversationalConnectionState.DISCONNECTED,
                        audioLevel = 0f,
                        isMuted = false
                    )
                }
            }
        }
    }

    override suspend fun toggleMute() {
        val session = activeSession ?: return
        try {
            session.toggleMute()
        } catch (_: Exception) {}
    }

    override suspend fun setMuted(muted: Boolean) {
        val session = activeSession ?: return
        try {
            session.setMicMuted(muted)
        } catch (_: Exception) {}
    }

    override fun sendTextMessage(message: String) {
        val clean = message.trim()
        if (clean.isBlank()) return
        val session = activeSession ?: return
        finalizeUserTranscript(clean)
        session.sendUserMessage(clean)
    }

    override fun sendContextualUpdate(context: String) {
        val clean = context.trim()
        if (clean.isBlank()) return
        runCatching {
            activeSession?.sendContextualUpdate(clean)
        }
    }

    override fun clearTranscript() {
        _sessionState.update { it.copy(transcriptEntries = emptyList(), lastToolCallSummary = null) }
    }

    override fun clearError() {
        _sessionState.update {
            it.copy(
                errorMessage = null,
                connectionState = if (activeSession != null) it.connectionState else ConversationalConnectionState.DISCONNECTED
            )
        }
    }

    private fun upsertTentativeUserTranscript(text: String) {
        _sessionState.update { state ->
            val withoutTentative = state.transcriptEntries.filterNot { it.isUser && it.isTentative }
            val entry = ConversationalTranscriptEntry(
                id = "tentative_user",
                isUser = true,
                text = text,
                isTentative = true
            )
            state.copy(transcriptEntries = withoutTentative + entry)
        }
    }

    private fun finalizeUserTranscript(text: String) {
        _sessionState.update { state ->
            val withoutTentative = state.transcriptEntries.filterNot { it.isUser && it.isTentative }
            val entry = ConversationalTranscriptEntry(
                id = UUID.randomUUID().toString(),
                isUser = true,
                text = text,
                isTentative = false
            )
            state.copy(transcriptEntries = withoutTentative + entry)
        }
    }

    private fun appendAgentMessage(text: String) {
        _sessionState.update { state ->
            val entry = ConversationalTranscriptEntry(
                id = UUID.randomUUID().toString(),
                isUser = false,
                text = text,
                isTentative = false
            )
            state.copy(transcriptEntries = state.transcriptEntries + entry)
        }
    }

    private fun replaceLastAgentMessage(text: String) {
        _sessionState.update { state ->
            val list = state.transcriptEntries.toMutableList()
            val idx = list.indexOfLast { !it.isUser }
            if (idx >= 0) {
                list[idx] = list[idx].copy(text = text)
            } else {
                list.add(
                    ConversationalTranscriptEntry(
                        id = UUID.randomUUID().toString(),
                        isUser = false,
                        text = text
                    )
                )
            }
            state.copy(transcriptEntries = list)
        }
    }
}
