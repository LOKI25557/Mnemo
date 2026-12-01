package com.mnemo.app.feature.chat

import com.mnemo.app.background.ingestion.MemoryIngestionPipeline
import com.mnemo.core.model.privacy.PrivacyAction
import com.mnemo.core.security.MnemoPrivacyShield

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mnemo.app.feature.voice.core.VoiceManager
import com.mnemo.app.feature.voice.core.VoiceState
import com.mnemo.app.feature.voice.provider.ConversationalAgentBridge
import com.mnemo.app.feature.voice.provider.ConversationalConnectionState
import com.mnemo.app.feature.voice.provider.HybridSpeechRouter
import com.mnemo.app.feature.voice.provider.VoiceConsentManager
import com.mnemo.app.feature.voice.provider.VoiceMode
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.repository.MemoryRepository
import com.mnemo.intelligence.AssistantEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

class ChatViewModel(
    private val assistantEngine: AssistantEngine,
    private val memoryRepository: MemoryRepository,
    private val voiceManager: VoiceManager? = null,
    private val voiceConsentManager: VoiceConsentManager? = null,
    private val hybridSpeechRouter: HybridSpeechRouter? = null,
    private val conversationalAgentBridge: ConversationalAgentBridge? = null,
    private val memoryIngestionPipeline: MemoryIngestionPipeline? = null,
    private val privacyShield: MnemoPrivacyShield = MnemoPrivacyShield()
) : ViewModel() {

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    private var listeningJob: Job? = null
    private var speakingJob: Job? = null

    init {
        _uiState.update { state ->
            state.copy(
                messages = listOf(
                    ChatMessage(
                        sender = MessageSender.ASSISTANT,
                        text = "Hello! I am Mnemo, your personal memory assistant. Your memories and queries stay encrypted on this device.\n\n" +
                            "Ask me about your contacts, calendar, call history, messages, files, or saved memories — by typing or tapping the mic."
                    )
                ),
                suggestedFollowUps = listOf(
                    "What is on my schedule today?",
                    "Show recent missed calls",
                    "Search my saved memories"
                )
            )
        }

        voiceManager?.let { vm ->
            viewModelScope.launch {
                vm.voiceState.collect { state ->
                    _uiState.update { it.copy(voiceState = state) }
                }
            }
            viewModelScope.launch {
                vm.partialTranscript.collect { partial ->
                    _uiState.update { it.copy(partialTranscript = partial) }
                }
            }
            viewModelScope.launch {
                vm.audioLevel.collect { level ->
                    _uiState.update { it.copy(audioLevel = level) }
                }
            }
            viewModelScope.launch {
                vm.errorMessage.collect { err ->
                    if (err != null) {
                        _uiState.update { it.copy(errorMessage = err) }
                    }
                }
            }
        }

        voiceConsentManager?.let { cm ->
            viewModelScope.launch {
                cm.state.collect { prefs ->
                    val label = when (prefs.voiceMode) {
                        VoiceMode.PRIVATE_OFFLINE -> "Offline Voice"
                        VoiceMode.ENHANCED_ELEVENLABS -> "ElevenLabs Voice"
                        VoiceMode.CONVERSATIONAL_AGENT -> "ElevenLabs Live Agent"
                    }
                    _uiState.update {
                        it.copy(
                            voiceMode = prefs.voiceMode,
                            voiceModeLabel = label,
                            isAutoSpeakEnabled = prefs.autoSpeakResponses,
                            isCloudVoiceActive = prefs.voiceMode != VoiceMode.PRIVATE_OFFLINE,
                            hasConvAiConsent = prefs.hasConvAiConsent
                        )
                    }
                }
            }
        }

        hybridSpeechRouter?.let { router ->
            viewModelScope.launch {
                router.routeStatus.collect { status ->
                    _uiState.update {
                        it.copy(
                            isCloudVoiceActive = status.isCloudActive,
                            voiceModeLabel = status.providerLabel,
                            lastFallbackReason = status.fallbackReason
                        )
                    }
                }
            }
        }

        conversationalAgentBridge?.let { bridge ->
            viewModelScope.launch {
                bridge.sessionState.collect { convState ->
                    _uiState.update { it.copy(conversationalState = convState) }
                }
            }
        }
    }

    fun onInputTextChanged(newText: String) {
        _uiState.update { it.copy(inputText = newText) }
    }

    fun setAutoSpeakEnabled(enabled: Boolean) {
        _uiState.update { it.copy(isAutoSpeakEnabled = enabled) }
        if (!enabled) {
            stopSpeaking()
        }
    }

    fun sendQuickQuery(query: String) {
        if (query.isBlank() || _uiState.value.isLoading) return
        _uiState.update { it.copy(inputText = query) }
        sendMessage(speakResponse = false)
    }

    fun sendMessage(speakResponse: Boolean = false) {
        val rawQuery = _uiState.value.inputText.trim()
        if (rawQuery.isBlank() || _uiState.value.isLoading) return
        submitQueryInternal(rawQuery, speakResponse)
    }

    fun retryLastQuery() {
        val failed = _uiState.value.lastFailedQuery ?: return
        if (_uiState.value.isLoading) return
        submitQueryInternal(failed, speakResponse = false)
    }

    private fun submitQueryInternal(rawQuery: String, speakResponse: Boolean) {
        val userMessage = ChatMessage(
            sender = MessageSender.USER,
            text = rawQuery
        )

        _uiState.update { state ->
            state.copy(
                messages = state.messages + userMessage,
                inputText = "",
                isLoading = true,
                errorMessage = null,
                lastFailedQuery = null,
                partialTranscript = ""
            )
        }

        viewModelScope.launch {
            try {
                if (isGreeting(rawQuery)) {
                    val reply = "Hello! I am Mnemo, your private personal memory assistant. How can I help you today?"
                    val greetingMessage = ChatMessage(
                        sender = MessageSender.ASSISTANT,
                        text = reply
                    )
                    _uiState.update { state ->
                        state.copy(
                            messages = state.messages + greetingMessage,
                            isLoading = false
                        )
                    }
                    if (speakResponse && _uiState.value.isAutoSpeakEnabled) {
                        speakTextInternal(reply)
                    }
                } else if (isMemorySaveIntent(rawQuery)) {
                    val memoryContent = extractMemoryContent(rawQuery)
                    val titleCandidate = memoryContent.take(40).ifBlank { "User Memory" }
                    val evaluation = privacyShield.evaluate(
                        text = memoryContent,
                        title = titleCandidate,
                        sourceType = DataSourceType.MESSAGE
                    )
                    if (evaluation.action == PrivacyAction.DISCARD_SECRET) {
                        val redirectMsg = privacyShield.buildSecretRedirectionMessage(evaluation.reasons)
                        val warnMessage = ChatMessage(
                            sender = MessageSender.ASSISTANT,
                            text = redirectMsg
                        )
                        _uiState.update { state ->
                            state.copy(
                                messages = state.messages + warnMessage,
                                isLoading = false
                            )
                        }
                    } else {
                        val memoryItem = MemoryItem(
                            id = "mem_${UUID.randomUUID().toString().take(8)}",
                            sourceType = DataSourceType.MESSAGE,
                            title = titleCandidate,
                            content = memoryContent,
                            timestamp = System.currentTimeMillis()
                        )
                        if (memoryIngestionPipeline != null) {
                            memoryIngestionPipeline.ingestItems(
                                items = listOf(memoryItem),
                                sourceType = DataSourceType.MESSAGE,
                                action = "CHAT_QUICK_SAVE"
                            )
                        } else {
                            memoryRepository.insert(memoryItem)
                        }

                        val targetLabel = if (evaluation.action == PrivacyAction.STORE_PRIVATE_VAULT) {
                            "Private Memory Vault"
                        } else {
                            "Temporary General Memory"
                        }
                        val reply = "Memory saved to encrypted $targetLabel:\n\n\"${memoryItem.content}\""
                        val assistantMessage = ChatMessage(
                            sender = MessageSender.ASSISTANT,
                            text = reply,
                            sources = listOf(memoryItem.toSourceReference())
                        )
                        _uiState.update { state ->
                            state.copy(
                                messages = state.messages + assistantMessage,
                                isLoading = false
                            )
                        }
                        if (speakResponse && _uiState.value.isAutoSpeakEnabled) {
                            speakTextInternal(reply)
                        }
                    }
                } else {
                    val result = assistantEngine.processQuery(rawQuery)

                    val finalMessage = if (result.sources.isEmpty()) {
                        val searchPhrase = extractSearchPhrase(rawQuery)
                        val fallbackItems = if (searchPhrase.isNotBlank() && searchPhrase != rawQuery.lowercase(Locale.ROOT)) {
                            memoryRepository.search(searchPhrase)
                        } else emptyList()

                        if (fallbackItems.isNotEmpty()) {
                            val summary = buildString {
                                append("Found ${fallbackItems.size} item(s) related to \"$rawQuery\":\n\n")
                                fallbackItems.take(3).forEachIndexed { index, item ->
                                    append("${index + 1}. ")
                                    if (item.personName != null) {
                                        append("${item.personName} — ")
                                    }
                                    append("${item.title}: ${item.content.take(120)}\n")
                                }
                            }.trim()

                            ChatMessage(
                                sender = MessageSender.ASSISTANT,
                                text = summary,
                                sources = fallbackItems.map { it.toSourceReference() },
                                dataItems = fallbackItems
                            )
                        } else {
                            ChatMessage(
                                sender = MessageSender.ASSISTANT,
                                text = result.message,
                                sources = result.sources,
                                dataItems = result.data,
                                isError = !result.isSuccess,
                                isConfirmationRequired = result.requiresConfirmation
                            )
                        }
                    } else {
                        ChatMessage(
                            sender = MessageSender.ASSISTANT,
                            text = result.message,
                            sources = result.sources,
                            dataItems = result.data,
                            isError = !result.isSuccess,
                            isConfirmationRequired = result.requiresConfirmation
                        )
                    }

                    _uiState.update { state ->
                        state.copy(
                            messages = state.messages + finalMessage,
                            isLoading = false,
                            lastFailedQuery = if (!result.isSuccess && finalMessage.sources.isEmpty()) rawQuery else null,
                            errorMessage = if (!result.isSuccess && finalMessage.sources.isEmpty()) result.error?.message else null,
                            pendingClarificationItems = if (result.requiresConfirmation) result.data else emptyList()
                        )
                    }

                    if (speakResponse && _uiState.value.isAutoSpeakEnabled && finalMessage.text.isNotBlank()) {
                        speakTextInternal(finalMessage.text)
                    }
                }
            } catch (e: Exception) {
                val errorMsg = e.message ?: "Failed to process query on device"
                val assistantMessage = ChatMessage(
                    sender = MessageSender.ASSISTANT,
                    text = "Unable to process command: $errorMsg",
                    isError = true
                )
                _uiState.update { state ->
                    state.copy(
                        messages = state.messages + assistantMessage,
                        isLoading = false,
                        lastFailedQuery = rawQuery,
                        errorMessage = errorMsg
                    )
                }
            }
        }
    }

    fun startVoiceListening() {
        val prefs = voiceConsentManager?.state?.value
        if (prefs?.voiceMode == VoiceMode.CONVERSATIONAL_AGENT &&
            prefs.hasConvAiConsent &&
            _uiState.value.conversationalState.isSupportedInFlavor
        ) {
            val connState = _uiState.value.conversationalState.connectionState
            if (connState == ConversationalConnectionState.CONNECTED ||
                connState == ConversationalConnectionState.CONNECTING
            ) {
                stopConversationalAgent()
            } else {
                startConversationalAgent(textOnly = false)
            }
            return
        }

        val vm = voiceManager ?: return
        listeningJob?.cancel()
        speakingJob?.cancel()
        vm.stopSpeaking()

        _uiState.update { it.copy(errorMessage = null, partialTranscript = "") }

        listeningJob = viewModelScope.launch {
            // Mutual exclusion: never capture mic simultaneously with ElevenLabs Conversational AI
            if (_uiState.value.conversationalState.connectionState != ConversationalConnectionState.DISCONNECTED) {
                conversationalAgentBridge?.endSession()
            }
            var latestTranscript = ""
            try {
                vm.startListeningEvents().collect { event ->
                    val current = vm.finalTranscript.value.ifBlank { event.text }
                    latestTranscript = current
                    _uiState.update { it.copy(partialTranscript = vm.partialTranscript.value.ifBlank { event.text }) }
                }
                val finalQuery = latestTranscript.ifBlank { vm.finalTranscript.value }.trim()
                if (finalQuery.isNotBlank()) {
                    submitQueryInternal(finalQuery, speakResponse = true)
                }
            } catch (_: CancellationException) {
                // User cancelled listening
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = e.message ?: "Offline voice recognition failed.") }
            }
        }
    }

    fun enableAndStartConversationalAgent(textOnly: Boolean = false) {
        voiceConsentManager?.enableElevenLabsFirst(VoiceMode.CONVERSATIONAL_AGENT)
        startConversationalAgent(textOnly = textOnly)
    }

    fun switchVoiceMode(mode: VoiceMode) {
        if (mode == VoiceMode.PRIVATE_OFFLINE) {
            voiceConsentManager?.switchToOfflineVoice()
            stopConversationalAgent()
        } else {
            voiceConsentManager?.enableElevenLabsFirst(mode)
        }
    }

    fun startConversationalAgent(textOnly: Boolean = false) {
        val bridge = conversationalAgentBridge ?: return
        listeningJob?.cancel()
        listeningJob = null
        speakingJob?.cancel()
        speakingJob = null
        viewModelScope.launch {
            voiceManager?.stopAll()
            bridge.startSession(textOnly = textOnly)
        }
    }

    fun stopConversationalAgent() {
        val bridge = conversationalAgentBridge ?: return
        viewModelScope.launch {
            bridge.endSession()
        }
    }

    fun toggleConversationalMute() {
        val bridge = conversationalAgentBridge ?: return
        viewModelScope.launch {
            bridge.toggleMute()
        }
    }

    fun sendConversationalText(message: String) {
        conversationalAgentBridge?.sendTextMessage(message)
    }

    fun clearConversationalError() {
        conversationalAgentBridge?.clearError()
    }

    fun stopVoiceListeningAndSubmit() {
        val vm = voiceManager ?: return
        val job = listeningJob
        viewModelScope.launch {
            if (job != null && job.isActive) {
                vm.requestFinishListening()
                val completed = kotlinx.coroutines.withTimeoutOrNull(3_500L) {
                    job.join()
                    true
                } ?: false
                if (completed) {
                    listeningJob = null
                    return@launch
                }
                job.cancel()
            }
            listeningJob = null
            val transcript = vm.stopListening()
            if (transcript.isNotBlank()) {
                submitQueryInternal(transcript, speakResponse = true)
            } else {
                _uiState.update { it.copy(partialTranscript = "") }
            }
        }
    }

    fun cancelVoiceSession() {
        listeningJob?.cancel()
        listeningJob = null
        speakingJob?.cancel()
        speakingJob = null
        viewModelScope.launch {
            voiceManager?.stopAll()
            _uiState.update { it.copy(partialTranscript = "") }
        }
    }

    fun speakMessage(text: String) {
        if (text.isBlank()) return
        speakTextInternal(text)
    }

    fun stopSpeaking() {
        speakingJob?.cancel()
        speakingJob = null
        voiceManager?.stopSpeaking()
    }

    private fun speakTextInternal(text: String) {
        val vm = voiceManager ?: return
        speakingJob?.cancel()
        speakingJob = viewModelScope.launch {
            try {
                vm.speak(text)
            } catch (_: CancellationException) {
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = e.message ?: "Speech playback failed.") }
            }
        }
    }

    fun saveDirectMemory(
        title: String,
        content: String,
        sourceType: DataSourceType = DataSourceType.MESSAGE,
        approveForFutureCloud: Boolean = false
    ) {
        if (title.isBlank() && content.isBlank()) return

        viewModelScope.launch {
            try {
                val resolvedTitle = title.ifBlank { "Memory Note" }
                val resolvedContent = content.ifBlank { title }
                val evaluation = privacyShield.evaluate(
                    text = resolvedContent,
                    title = resolvedTitle,
                    sourceType = sourceType,
                    isApprovedForCloud = approveForFutureCloud
                )
                if (evaluation.action == PrivacyAction.DISCARD_SECRET) {
                    val warnMessage = ChatMessage(
                        sender = MessageSender.ASSISTANT,
                        text = privacyShield.buildSecretRedirectionMessage(evaluation.reasons)
                    )
                    _uiState.update { state ->
                        state.copy(messages = state.messages + warnMessage)
                    }
                    return@launch
                }

                val item = MemoryItem(
                    id = "mem_${UUID.randomUUID().toString().take(8)}",
                    sourceType = sourceType,
                    title = resolvedTitle,
                    content = resolvedContent,
                    timestamp = System.currentTimeMillis(),
                    metadata = buildMap {
                        put("manual_entry", "true")
                        if (approveForFutureCloud && evaluation.action == PrivacyAction.STORE_TEMPORARY_LOCAL) {
                            put("approved_for_future_cloud", "true")
                        }
                    }
                )
                if (memoryIngestionPipeline != null) {
                    memoryIngestionPipeline.ingestItems(
                        items = listOf(item),
                        sourceType = sourceType,
                        action = "CHAT_MANUAL_SAVE"
                    )
                } else {
                    memoryRepository.insert(item)
                }

                val targetLabel = if (evaluation.action == PrivacyAction.STORE_PRIVATE_VAULT) {
                    "Private Memory Vault"
                } else {
                    "Temporary General Memory"
                }
                val assistantMessage = ChatMessage(
                    sender = MessageSender.ASSISTANT,
                    text = "Saved to $targetLabel: \"${item.title}\"\n${item.content}",
                    sources = listOf(item.toSourceReference())
                )
                _uiState.update { state ->
                    state.copy(messages = state.messages + assistantMessage)
                }
            } catch (e: Exception) {
                _uiState.update { state ->
                    state.copy(errorMessage = "Could not save memory: ${e.message}")
                }
            }
        }
    }

    fun clearError() {
        voiceManager?.clearError()
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun clearChat() {
        cancelVoiceSession()
        _uiState.update { state ->
            state.copy(
                messages = listOf(
                    ChatMessage(
                        sender = MessageSender.ASSISTANT,
                        text = "Chat history cleared. You can ask any new question."
                    )
                ),
                lastFailedQuery = null,
                pendingClarificationItems = emptyList()
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        listeningJob?.cancel()
        speakingJob?.cancel()
        viewModelScope.launch {
            voiceManager?.stopAll()
            conversationalAgentBridge?.endSession()
        }
    }

    private fun isGreeting(query: String): Boolean {
        val clean = query.trim().lowercase(Locale.ROOT).trimEnd('.', '!', '?')
        return clean == "hello" || clean == "hi" || clean == "hey" ||
            clean == "hello mnemo" || clean == "hi mnemo" || clean == "hey mnemo" ||
            clean == "good morning" || clean == "good afternoon" || clean == "good evening"
    }

    private fun isMemorySaveIntent(query: String): Boolean {
        val lower = query.lowercase(Locale.ROOT).trim()
        return lower.startsWith("remember:") ||
            lower.startsWith("remember that ") ||
            lower.startsWith("save memory:") ||
            lower.startsWith("save:") ||
            lower.startsWith("note:")
    }

    private fun extractMemoryContent(query: String): String {
        val prefixes = listOf("remember:", "remember that ", "save memory:", "save:", "note:")
        for (prefix in prefixes) {
            if (query.startsWith(prefix, ignoreCase = true)) {
                return query.substring(prefix.length).trim()
            }
        }
        return query.trim()
    }

    private fun extractSearchPhrase(query: String): String {
        var text = query.trim().trimEnd('.', '?', '!')
        val prefixes = listOf(
            "find my ", "find ", "search for my ", "search for ", "search ",
            "where is my ", "where is ", "what is my ", "what is ",
            "show me my ", "show me ", "show ",
            "do you remember my ", "do you remember ",
            "tell me about my ", "tell me about "
        )
        for (prefix in prefixes) {
            if (text.startsWith(prefix, ignoreCase = true)) {
                text = text.substring(prefix.length).trim()
                break
            }
        }
        return text.trim()
    }
}
