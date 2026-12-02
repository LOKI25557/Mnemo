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
import com.mnemo.app.feature.voice.provider.NetworkAvailabilityMonitor
import com.mnemo.app.feature.voice.provider.PrivacyDecision
import com.mnemo.app.feature.voice.provider.VoiceConsentManager
import com.mnemo.app.feature.voice.provider.VoiceMode
import com.mnemo.app.feature.voice.provider.VoicePrivacyGateway
import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.repository.MemoryRepository
import com.mnemo.core.model.vault.RelationshipMapping
import com.mnemo.core.model.vault.RelationshipMappingRepository
import com.mnemo.intelligence.AssistantEngine
import com.mnemo.intelligence.voice.ContextualSpeechCorrector
import com.mnemo.intelligence.voice.ContextualVocabularyBuilder
import com.mnemo.intelligence.voice.CorrectionDecisionKind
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
    private val privacyShield: MnemoPrivacyShield = MnemoPrivacyShield(),
    private val networkAvailabilityMonitor: NetworkAvailabilityMonitor? = null,
    private val contextualSpeechCorrector: ContextualSpeechCorrector? = null,
    private val contextualVocabularyBuilder: ContextualVocabularyBuilder? = null,
    private val relationshipMappingRepository: RelationshipMappingRepository? = null,
    private val activeAccountIdProvider: () -> String = { RelationshipMapping.DEFAULT_ACCOUNT_ID },
    private val appPreferencesManager: com.mnemo.app.feature.settings.AppPreferencesManager? = null,
    private val onlineAssistantFlow: StateFlow<Boolean>? = null,
    private val onToggleOnlineAssistant: ((Boolean) -> Boolean)? = null
) : ViewModel() {

    private val voicePrivacyGateway = VoicePrivacyGateway()

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    private var listeningJob: Job? = null
    private var speakingJob: Job? = null
    private val seenConvEntryIds = mutableSetOf<String>()
    private val seenHandoffIds = mutableSetOf<String>()
    private var lastLocalHandoffQuery: String = ""
    private var lastLocalSuccessTimestampMs: Long = 0L

    init {
        val initialNick = appPreferencesManager?.state?.value?.userNickname?.trim().orEmpty()
        val initialGreeting = if (initialNick.isNotBlank()) {
            "Hi $initialNick! I'm Mnemo — ask away or tap the mic."
        } else {
            "Hi! I'm Mnemo — ask away or tap the mic."
        }
        _uiState.update { state ->
            state.copy(
                userNickname = initialNick,
                isOnlineSwitchActive = onlineAssistantFlow?.value ?: false,
                messages = listOf(
                    ChatMessage(
                        sender = MessageSender.ASSISTANT,
                        text = initialGreeting
                    )
                ),
                suggestedFollowUps = listOf(
                    "Schedule today",
                    "Missed calls",
                    "Search memories"
                )
            )
        }

        appPreferencesManager?.let { pm ->
            viewModelScope.launch {
                pm.state.collect { prefs ->
                    val nick = prefs.userNickname.trim()
                    _uiState.update { state ->
                        val updatedMessages = if (state.messages.size == 1 && state.messages.first().sender == MessageSender.ASSISTANT) {
                            val g = if (nick.isNotBlank()) "Hi $nick! I'm Mnemo — ask away or tap the mic." else "Hi! I'm Mnemo — ask away or tap the mic."
                            listOf(state.messages.first().copy(text = g))
                        } else {
                            state.messages
                        }
                        state.copy(userNickname = nick, messages = updatedMessages)
                    }
                }
            }
        }

        onlineAssistantFlow?.let { onlineFlow ->
            viewModelScope.launch {
                onlineFlow.collect { isOnlineActive ->
                    _uiState.update { it.copy(isOnlineSwitchActive = isOnlineActive) }
                }
            }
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
            viewModelScope.launch {
                vm.modelLoadState.collect { loadState ->
                    _uiState.update { it.copy(modelLoadState = loadState) }
                }
            }
            viewModelScope.launch {
                vm.modelLoader.loadedModelInfo.collect { info ->
                    if (info != null) {
                        _uiState.update { it.copy(modelProfileLabel = info.profile.displayName) }
                    }
                }
            }
        }

        voiceConsentManager?.let { cm ->
            viewModelScope.launch {
                cm.state.collect { prefs ->
                    val isOnline = networkAvailabilityMonitor?.isNetworkAvailable() ?: true
                    val label = when {
                        prefs.voiceMode == VoiceMode.PRIVATE_OFFLINE -> "Offline Voice"
                        !isOnline -> "Offline Voice (No Internet)"
                        prefs.voiceMode == VoiceMode.ENHANCED_ELEVENLABS -> "ElevenLabs Voice"
                        prefs.voiceMode == VoiceMode.CONVERSATIONAL_AGENT -> "ElevenLabs Live Agent"
                        else -> "Offline Voice"
                    }
                    _uiState.update {
                        it.copy(
                            voiceMode = prefs.voiceMode,
                            voiceModeLabel = label,
                            isAutoSpeakEnabled = prefs.autoSpeakResponses,
                            isCloudVoiceActive = isOnline && prefs.voiceMode != VoiceMode.PRIVATE_OFFLINE,
                            hasConvAiConsent = prefs.hasConvAiConsent
                        )
                    }
                }
            }
        }

        networkAvailabilityMonitor?.let { netMonitor ->
            viewModelScope.launch {
                netMonitor.observeNetworkAvailable()
                    .collect { isOnline ->
                        val prefs = voiceConsentManager?.state?.value
                        val mode = prefs?.voiceMode ?: _uiState.value.voiceMode
                        if (!isOnline && mode != VoiceMode.PRIVATE_OFFLINE) {
                            _uiState.update { state ->
                                state.copy(
                                    isCloudVoiceActive = false,
                                    voiceModeLabel = "Offline Voice (No Internet)",
                                    lastFallbackReason = "Internet disconnected — shifted to local voice assistant."
                                )
                            }
                            val connState = conversationalAgentBridge?.sessionState?.value?.connectionState
                            if (connState != null && connState != ConversationalConnectionState.DISCONNECTED) {
                                conversationalAgentBridge?.endSession()
                            }
                        } else if (isOnline) {
                            val label = when (mode) {
                                VoiceMode.PRIVATE_OFFLINE -> "Offline Voice"
                                VoiceMode.ENHANCED_ELEVENLABS -> "ElevenLabs Voice"
                                VoiceMode.CONVERSATIONAL_AGENT -> "ElevenLabs Live Agent"
                            }
                            _uiState.update { state ->
                                state.copy(
                                    isCloudVoiceActive = mode != VoiceMode.PRIVATE_OFFLINE,
                                    voiceModeLabel = label,
                                    lastFallbackReason = null
                                )
                            }
                        }
                    }
            }
        }

        hybridSpeechRouter?.let { router ->
            viewModelScope.launch {
                router.routeStatus.collect { status ->
                    val isOnline = networkAvailabilityMonitor?.isNetworkAvailable() ?: true
                    _uiState.update { state ->
                        val label = when {
                            state.voiceMode == VoiceMode.PRIVATE_OFFLINE -> "Offline Voice"
                            !isOnline -> "Offline Voice (No Internet)"
                            state.voiceMode == VoiceMode.CONVERSATIONAL_AGENT -> "ElevenLabs Live Agent"
                            status.fallbackReason == null && state.voiceMode == VoiceMode.ENHANCED_ELEVENLABS && !status.isCloudActive -> "Hybrid Voice"
                            else -> status.providerLabel
                        }
                        state.copy(
                            isCloudVoiceActive = isOnline && (status.isCloudActive || state.voiceMode != VoiceMode.PRIVATE_OFFLINE),
                            voiceModeLabel = label,
                            lastFallbackReason = status.fallbackReason
                        )
                    }
                }
            }
        }

        conversationalAgentBridge?.let { bridge ->
            viewModelScope.launch {
                bridge.sessionState.collect { convState ->
                    val isLive = convState.connectionState == ConversationalConnectionState.CONNECTED ||
                        convState.connectionState == ConversationalConnectionState.CONNECTING
                    val handoff = convState.latestLocalHandoff
                    val handoffMessage = if (handoff != null && seenHandoffIds.add(handoff.id)) {
                        lastLocalHandoffQuery = handoff.query.trim().lowercase(Locale.ROOT)
                        if (handoff.result.isSuccess && handoff.result.message.isNotBlank()) {
                            lastLocalSuccessTimestampMs = System.currentTimeMillis()
                            val spokenSummary = buildCloudSafeSpokenSummary(handoff.result)
                            bridge.sendContextualUpdate(
                                "On-device Mnemo fetched and displayed this result on screen. Read these details clearly and concisely in English, and do not say you lack access: $spokenSummary"
                            )
                        }
                        ChatMessage(
                            sender = MessageSender.ASSISTANT,
                            text = handoff.result.message,
                            sources = handoff.result.sources,
                            dataItems = handoff.result.data,
                            isError = !handoff.result.isSuccess,
                            isConfirmationRequired = handoff.result.requiresConfirmation
                        )
                    } else null

                    val recentLocalSuccess = (System.currentTimeMillis() - lastLocalSuccessTimestampMs) < 20_000L
                    val newConvMessages = convState.transcriptEntries
                        .filter { !it.isTentative && it.text.isNotBlank() && seenConvEntryIds.add(it.id) }
                        .filterNot { entry ->
                            !entry.isUser && (recentLocalSuccess || handoffMessage != null) && isAgentCapabilityRefusal(entry.text)
                        }
                        .map { entry ->
                            ChatMessage(
                                sender = if (entry.isUser) MessageSender.USER else MessageSender.ASSISTANT,
                                text = entry.text
                            )
                        }

                    _uiState.update { state ->
                        val appended = buildList {
                            addAll(newConvMessages)
                            if (handoffMessage != null) add(handoffMessage)
                        }
                        state.copy(
                            conversationalState = convState,
                            audioLevel = if (isLive) convState.audioLevel else state.audioLevel,
                            messages = if (appended.isNotEmpty()) state.messages + appended else state.messages
                        )
                    }

                    val newUserTexts = newConvMessages.filter { it.sender == MessageSender.USER }.map { it.text }
                    newUserTexts.lastOrNull()?.let { userQuery ->
                        val normalized = VoiceManager.normalizeSpokenTranscript(userQuery)
                        if (normalized.isNotBlank() && normalized.lowercase(Locale.ROOT) != lastLocalHandoffQuery) {
                            lastLocalHandoffQuery = normalized.lowercase(Locale.ROOT)
                            viewModelScope.launch {
                                runCatching { assistantEngine.processQuery(normalized) }.getOrNull()?.let { localRes ->
                                    if (localRes.isSuccess && localRes.message.isNotBlank()) {
                                        lastLocalSuccessTimestampMs = System.currentTimeMillis()
                                        val spokenSummary = buildCloudSafeSpokenSummary(localRes)
                                        bridge.sendContextualUpdate(
                                            "On-device Mnemo fetched and displayed this result on screen. Read these details clearly and concisely in English without saying you cannot access contacts, messages, calls, emails, or device data: $spokenSummary"
                                        )
                                    }
                                    val localBubble = ChatMessage(
                                        sender = MessageSender.ASSISTANT,
                                        text = localRes.message,
                                        sources = localRes.sources,
                                        dataItems = localRes.data,
                                        isError = !localRes.isSuccess,
                                        isConfirmationRequired = localRes.requiresConfirmation
                                    )
                                    _uiState.update { state ->
                                        val cleaned = if (localRes.isSuccess && (localRes.data.isNotEmpty() || localRes.sources.isNotEmpty())) {
                                            state.messages.filterNot { msg ->
                                                msg.sender == MessageSender.ASSISTANT &&
                                                    msg.dataItems.isEmpty() &&
                                                    isAgentCapabilityRefusal(msg.text) &&
                                                    (System.currentTimeMillis() - msg.timestamp) < 15_000L
                                            }
                                        } else {
                                            state.messages
                                        }
                                        state.copy(messages = cleaned + localBubble)
                                    }
                                }
                            }
                        }
                    }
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

    fun toggleOnlineMode(enableOnline: Boolean) {
        val result = onToggleOnlineAssistant?.invoke(enableOnline) ?: false
        if (enableOnline && !result) {
            _uiState.update {
                it.copy(
                    isOnlineSwitchActive = false,
                    errorMessage = "Internet connection unavailable — running Offline Voice Assistant."
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    isOnlineSwitchActive = result,
                    errorMessage = null
                )
            }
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
                    val nick = _uiState.value.userNickname.trim()
                    val reply = if (nick.isNotBlank()) {
                        "Hi $nick! I'm Mnemo, your private assistant. How can I help?"
                    } else {
                        "Hi! I'm Mnemo, your private assistant. How can I help?"
                    }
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
        val isOnline = networkAvailabilityMonitor?.isNetworkAvailable() ?: true
        val useConvAgent = prefs?.voiceMode == VoiceMode.CONVERSATIONAL_AGENT &&
            prefs.hasConvAiConsent &&
            _uiState.value.conversationalState.isSupportedInFlavor

        if (useConvAgent && isOnline && conversationalAgentBridge?.isAvailable() == true) {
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

        _uiState.update {
            it.copy(
                errorMessage = null,
                partialTranscript = "",
                correctedTranscriptPreview = null,
                pendingSpeechCorrection = null
            )
        }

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
                val rawQuery = latestTranscript.ifBlank { vm.finalTranscript.value }.trim()
                val alts = vm.latestAlternatives.value
                handleSpokenTranscript(rawQuery, alts)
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
        if (networkAvailabilityMonitor?.isNetworkAvailable() == false) {
            _uiState.update {
                it.copy(
                    isCloudVoiceActive = false,
                    voiceModeLabel = "Offline Voice (No Internet)",
                    lastFallbackReason = "No internet connection — using local offline voice assistant."
                )
            }
            if (!textOnly) {
                val vm = voiceManager ?: return
                listeningJob?.cancel()
                speakingJob?.cancel()
                vm.stopSpeaking()
                listeningJob = viewModelScope.launch {
                    var latestTranscript = ""
                    try {
                        vm.startListeningEvents().collect { event ->
                            latestTranscript = vm.finalTranscript.value.ifBlank { event.text }
                            _uiState.update { it.copy(partialTranscript = vm.partialTranscript.value.ifBlank { event.text }) }
                        }
                        val rawQuery = latestTranscript.ifBlank { vm.finalTranscript.value }.trim()
                        handleSpokenTranscript(rawQuery, vm.latestAlternatives.value)
                    } catch (_: CancellationException) {
                    } catch (e: Exception) {
                        _uiState.update { it.copy(errorMessage = e.message ?: "Offline voice failed.") }
                    }
                }
            }
            return
        }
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
                val completed = kotlinx.coroutines.withTimeoutOrNull(16_000L) {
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
            val rawTranscript = vm.stopListening()
            handleSpokenTranscript(rawTranscript, vm.latestAlternatives.value)
        }
    }

    fun retryVoiceListening() {
        _uiState.update {
            it.copy(
                errorMessage = null,
                correctedTranscriptPreview = null,
                pendingSpeechCorrection = null
            )
        }
        startVoiceListening()
    }

    fun confirmPendingSpeechCorrection() {
        val pending = _uiState.value.pendingSpeechCorrection ?: return
        val candidate = pending.selectedCandidate
        val alias = pending.extractedEntity
        viewModelScope.launch {
            if (candidate != null && !alias.isNullOrBlank() && relationshipMappingRepository != null) {
                runCatching {
                    relationshipMappingRepository.upsertRelationship(
                        RelationshipMapping(
                            alias = alias,
                            contactId = candidate.targetId,
                            contactName = candidate.targetLabel,
                            phoneNumber = candidate.phoneNumber,
                            confirmedByUser = true,
                            accountId = activeAccountIdProvider(),
                            contextType = candidate.contextType
                        )
                    )
                    contextualVocabularyBuilder?.invalidateAliases()
                }
            }
            val rewritten = if (candidate != null && !alias.isNullOrBlank()) {
                val escaped = Regex.escape(alias)
                pending.correctedTranscript.replaceFirst(Regex("(?i)\\b$escaped\\b"), candidate.targetLabel)
            } else {
                pending.correctedTranscript
            }
            _uiState.update {
                it.copy(
                    pendingSpeechCorrection = null,
                    correctedTranscriptPreview = "\"${pending.rawTranscript}\" -> \"$rewritten\""
                )
            }
            submitQueryInternal(rewritten, speakResponse = true)
        }
    }

    fun rejectPendingSpeechCorrection() {
        val pending = _uiState.value.pendingSpeechCorrection ?: return
        _uiState.update {
            it.copy(
                pendingSpeechCorrection = null,
                correctedTranscriptPreview = null
            )
        }
        submitQueryInternal(pending.rawTranscript, speakResponse = true)
    }

    fun dismissPendingSpeechCorrection() {
        _uiState.update {
            it.copy(
                pendingSpeechCorrection = null,
                correctedTranscriptPreview = null
            )
        }
    }

    private suspend fun handleSpokenTranscript(rawTranscript: String, alternatives: List<String>) {
        val trimmedRaw = rawTranscript.trim()
        if (trimmedRaw.isBlank()) {
            _uiState.update {
                it.copy(
                    partialTranscript = "",
                    correctedTranscriptPreview = null,
                    errorMessage = "No speech detected. Tap the mic and speak clearly."
                )
            }
            return
        }

        val corrector = contextualSpeechCorrector
        val vocabBuilder = contextualVocabularyBuilder
        if (corrector == null || vocabBuilder == null) {
            val normalized = VoiceManager.normalizeSpokenTranscript(trimmedRaw)
            submitQueryInternal(normalized, speakResponse = true)
            return
        }

        val vocab = vocabBuilder.getSnapshot(accountId = activeAccountIdProvider())
        val correction = corrector.correct(trimmedRaw, vocab, alternatives)
        when (correction.decision) {
            CorrectionDecisionKind.AUTO_APPLIED -> {
                _uiState.update {
                    it.copy(
                        partialTranscript = "",
                        correctedTranscriptPreview = "\"${correction.rawTranscript}\" -> \"${correction.correctedTranscript}\"",
                        pendingSpeechCorrection = null
                    )
                }
                submitQueryInternal(correction.correctedTranscript, speakResponse = true)
            }
            CorrectionDecisionKind.NEEDS_CONFIRMATION -> {
                _uiState.update {
                    it.copy(
                        partialTranscript = "",
                        correctedTranscriptPreview = "Heard \"${correction.rawTranscript}\"",
                        pendingSpeechCorrection = correction
                    )
                }
                val prompt = correction.confirmationPrompt
                if (_uiState.value.isAutoSpeakEnabled && !prompt.isNullOrBlank()) {
                    speakTextInternal(prompt)
                }
            }
            CorrectionDecisionKind.UNCHANGED -> {
                val normalized = VoiceManager.normalizeSpokenTranscript(correction.correctedTranscript)
                _uiState.update {
                    it.copy(
                        partialTranscript = "",
                        correctedTranscriptPreview = if (!normalized.equals(trimmedRaw, ignoreCase = true)) {
                            "\"$trimmedRaw\" -> \"$normalized\""
                        } else null,
                        pendingSpeechCorrection = null
                    )
                }
                submitQueryInternal(normalized, speakResponse = true)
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
            conversationalAgentBridge?.endSession()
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

    private fun buildCloudSafeSpokenSummary(result: AssistantResult): String {
        val raw = result.message.trim()
        if (raw.isBlank()) return "Requested details are now visible on your screen."
        val redacted = raw
            .replace(Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}"""), "email shown on screen")
            .replace(Regex("""\+?\d[\d\-\s().]{6,}\d"""), "number shown on screen")
            .replace(Regex("""[•\n]+"""), ". ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        val eval = privacyShield.evaluate(text = redacted)
        if (eval.containsCriticalSecret ||
            voicePrivacyGateway.evaluateTextSensitivity(redacted) is PrivacyDecision.Blocked
        ) {
            val count = result.data.size.coerceAtLeast(1)
            return "Mnemo found $count private result(s) and displayed them securely on your screen."
        }
        return redacted.take(420)
    }

    private fun isAgentCapabilityRefusal(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT)
        return lower.contains("don't have the ability") ||
            lower.contains("do not have the ability") ||
            lower.contains("don't have access") ||
            lower.contains("do not have access") ||
            lower.contains("can't access") ||
            lower.contains("cannot access") ||
            lower.contains("can't summarize") ||
            lower.contains("cannot summarize") ||
            lower.contains("cannot make phone calls") ||
            lower.contains("unable to make") ||
            lower.contains("unable to access") ||
            lower.contains("need to use your phone") ||
            lower.contains("control your device") ||
            lower.contains("couldn't fetch") ||
            lower.contains("could not fetch")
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
