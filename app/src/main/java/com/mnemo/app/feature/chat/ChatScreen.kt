package com.mnemo.app.feature.chat

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Assistant
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mnemo.app.feature.chat.components.LoadingBubble
import com.mnemo.app.feature.chat.components.MessageBubble
import com.mnemo.app.feature.chat.components.MessageInputField
import com.mnemo.app.feature.memory.AddMemoryDialog
import com.mnemo.app.feature.voice.core.VoiceState
import com.mnemo.app.feature.voice.core.VoiceUiMode
import com.mnemo.app.feature.voice.core.toUiMode
import com.mnemo.app.feature.voice.provider.ConversationalAgentMode
import com.mnemo.app.feature.voice.provider.ConversationalConnectionState
import com.mnemo.app.feature.voice.provider.VoiceMode
import com.mnemo.app.ui.components.MnemoCompanionOrb
import com.mnemo.app.ui.components.MnemoOfflineGrey
import com.mnemo.app.ui.components.MnemoOnlineGreen
import com.mnemo.app.ui.components.OnlineOfflineMaterialSwitch
import com.mnemo.app.ui.components.RibbonWave
import com.mnemo.app.ui.theme.Emerald500
import com.mnemo.app.ui.theme.Indigo500
import com.mnemo.app.ui.theme.Sky400
import com.mnemo.core.model.DataSourceType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    uiState: ChatUiState,
    onInputTextChanged: (String) -> Unit,
    onSendMessage: () -> Unit,
    onSaveMemory: (title: String, content: String, sourceType: DataSourceType, approveForFutureCloud: Boolean) -> Unit,
    onClearChat: () -> Unit,
    onClearError: () -> Unit,
    modifier: Modifier = Modifier,
    onStartVoiceListening: () -> Unit = {},
    onStopVoiceListening: () -> Unit = {},
    onCancelVoice: () -> Unit = {},
    onSpeakMessage: (String) -> Unit = {},
    onStopSpeaking: () -> Unit = {},
    onToggleAutoSpeak: (Boolean) -> Unit = {},
    onRetryLastQuery: () -> Unit = {},
    onQuickQuery: (String) -> Unit = {},
    onStartConversationalAgent: () -> Unit = {},
    onEnableAndStartConversationalAgent: () -> Unit = {},
    onStopConversationalAgent: () -> Unit = {},
    onToggleConversationalMute: () -> Unit = {},
    onClearConversationalError: () -> Unit = {},
    onSwitchVoiceMode: (VoiceMode) -> Unit = {},
    onToggleOnlineMode: (Boolean) -> Unit = {},
    onRetryVoice: () -> Unit = {},
    onConfirmSpeechCorrection: () -> Unit = {},
    onRejectSpeechCorrection: () -> Unit = {},
    onDismissSpeechCorrection: () -> Unit = {}
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val listState = rememberLazyListState()
    var showAddMemoryDialog by remember { mutableStateOf(false) }
    var showClearConfirmDialog by remember { mutableStateOf(false) }
    var showElevenLabsConsentDialog by remember { mutableStateOf(false) }

    val isListening = uiState.voiceState == VoiceState.LISTENING || uiState.voiceState == VoiceState.PROCESSING
    val isSpeaking = uiState.voiceState == VoiceState.SPEAKING
    val convState = uiState.conversationalState
    val isConvActive = convState.connectionState == ConversationalConnectionState.CONNECTED ||
        convState.connectionState == ConversationalConnectionState.CONNECTING

    val convMicPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            if (uiState.hasConvAiConsent) {
                onStartConversationalAgent()
            } else {
                onEnableAndStartConversationalAgent()
            }
        } else {
            Toast.makeText(context, "Microphone permission is required for live voice conversation.", Toast.LENGTH_SHORT).show()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                onCancelVoice()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            onStartVoiceListening()
        } else {
            Toast.makeText(context, "Microphone permission is required for voice input.", Toast.LENGTH_SHORT).show()
        }
    }

    val onMicAction = {
        if (isListening) {
            onStopVoiceListening()
        } else {
            val hasPermission = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (hasPermission) {
                onStartVoiceListening()
            } else {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    LaunchedEffect(uiState.messages.size, uiState.isLoading) {
        val totalItems = uiState.messages.size + (if (uiState.isLoading) 1 else 0)
        if (totalItems > 0) {
            listState.animateScrollToItem(totalItems - 1)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MnemoCompanionOrb(
                            mode = if (uiState.isLoading) VoiceUiMode.THINKING else uiState.voiceState.toUiMode(),
                            level = uiState.audioLevel,
                            size = 34.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = if (uiState.userNickname.isNotBlank()) "Mnemo · ${uiState.userNickname}" else "Mnemo",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (uiState.isOnlineSwitchActive) "Online • ElevenLabs" else "Offline • On-Device",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (uiState.isOnlineSwitchActive) MnemoOnlineGreen else MnemoOfflineGrey,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    OnlineOfflineMaterialSwitch(
                        isOnline = uiState.isOnlineSwitchActive,
                        onCheckedChange = onToggleOnlineMode,
                        compact = true,
                        modifier = Modifier.padding(end = 4.dp)
                    )
                    if (convState.isSupportedInFlavor && (uiState.isOnlineSwitchActive || isConvActive)) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (isConvActive) MaterialTheme.colorScheme.errorContainer else Indigo500.copy(alpha = 0.22f),
                            modifier = Modifier
                                .padding(end = 2.dp)
                                .clickable {
                                    if (isConvActive) {
                                        onStopConversationalAgent()
                                    } else if (!uiState.hasConvAiConsent) {
                                        showElevenLabsConsentDialog = true
                                    } else {
                                        val hasPermission = ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.RECORD_AUDIO
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (hasPermission) {
                                            onStartConversationalAgent()
                                        } else {
                                            convMicPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = if (isConvActive) Icons.Default.CallEnd else Icons.Default.RecordVoiceOver,
                                    contentDescription = if (isConvActive) "End Live Agent" else "Start ElevenLabs Live Agent",
                                    tint = if (isConvActive) MaterialTheme.colorScheme.error else Indigo500,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = if (isConvActive) "End" else "Live AI",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isConvActive) MaterialTheme.colorScheme.error else Indigo500
                                )
                            }
                        }
                    }
                    if (isSpeaking) {
                        IconButton(onClick = onStopSpeaking) {
                            Icon(
                                imageVector = Icons.Default.Stop,
                                contentDescription = "Stop speaking",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    } else {
                        IconButton(onClick = { onToggleAutoSpeak(!uiState.isAutoSpeakEnabled) }) {
                            Icon(
                                imageVector = if (uiState.isAutoSpeakEnabled) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                                contentDescription = if (uiState.isAutoSpeakEnabled) "Auto-speak enabled" else "Auto-speak muted",
                                tint = if (uiState.isAutoSpeakEnabled) Emerald500 else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(onClick = { showClearConfirmDialog = true }) {
                        Icon(
                            imageVector = Icons.Default.DeleteSweep,
                            contentDescription = "Clear Chat",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            Column(modifier = Modifier.imePadding()) {
                AnimatedVisibility(visible = isListening || uiState.isLoading || isSpeaking || isConvActive || uiState.partialTranscript.isNotBlank()) {
                    val activeWaveMode = when {
                        isConvActive && convState.connectionState == ConversationalConnectionState.CONNECTING -> VoiceUiMode.THINKING
                        isConvActive && convState.agentMode == ConversationalAgentMode.SPEAKING -> VoiceUiMode.SPEAKING
                        isConvActive -> VoiceUiMode.LISTENING
                        uiState.isLoading -> VoiceUiMode.THINKING
                        isSpeaking -> VoiceUiMode.SPEAKING
                        else -> uiState.voiceState.toUiMode()
                    }
                    val latestLiveTentative = convState.transcriptEntries.lastOrNull { it.isTentative }?.text
                    val statusLabel = when {
                        isConvActive -> latestLiveTentative?.takeIf { it.isNotBlank() }
                            ?: if (convState.agentMode == ConversationalAgentMode.SPEAKING) "ElevenLabs Assistant • Speaking"
                            else if (convState.connectionState == ConversationalConnectionState.CONNECTING) "Connecting to ElevenLabs..."
                            else "ElevenLabs Assistant • Listening"
                        uiState.modelLoadState == com.mnemo.app.feature.voice.stt.VoskModelLoader.ModelLoadState.EXTRACTING ->
                            "Loading offline speech model..."
                        uiState.partialTranscript.isNotBlank() -> uiState.partialTranscript
                        isListening -> "Listening (${uiState.modelProfileLabel})"
                        uiState.isLoading -> "Searching your memory"
                        isSpeaking -> "Speaking"
                        else -> ""
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Icon(
                                        imageVector = Icons.Default.GraphicEq,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = statusLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                if (isConvActive) {
                                    TextButton(onClick = onStopConversationalAgent) {
                                        Text("End")
                                    }
                                } else if (isListening) {
                                    Row {
                                        TextButton(onClick = onCancelVoice) {
                                            Text("Cancel")
                                        }
                                        TextButton(onClick = onStopVoiceListening) {
                                            Text("Send")
                                        }
                                    }
                                }
                            }
                            uiState.correctedTranscriptPreview?.takeIf { it.isNotBlank() }?.let { preview ->
                                Text(
                                    text = preview,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 2.dp, bottom = 2.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            RibbonWave(
                                level = if (isConvActive) convState.audioLevel else uiState.audioLevel,
                                mode = activeWaveMode,
                                modifier = Modifier.height(78.dp),
                                lineCount = 14,
                                strokeWidth = 1.4.dp
                            )
                        }
                    }
                }

                uiState.pendingSpeechCorrection?.let { pending ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        )
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = pending.confirmationPrompt ?: "Did you mean ${pending.selectedCandidate?.targetLabel}?",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "Heard \"${pending.rawTranscript}\" · Tap Confirm to save alias on-device.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = onConfirmSpeechCorrection,
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text("Yes, ${pending.selectedCandidate?.targetLabel ?: "Confirm"}")
                                }
                                OutlinedButton(
                                    onClick = onRejectSpeechCorrection,
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text("Keep \"${pending.extractedEntity ?: pending.rawTranscript}\"")
                                }
                                TextButton(onClick = onDismissSpeechCorrection) {
                                    Text("Cancel")
                                }
                            }
                        }
                    }
                }

                if (uiState.suggestedFollowUps.isNotEmpty() && uiState.messages.size <= 2 && !isListening) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        uiState.suggestedFollowUps.forEach { suggestion ->
                            AssistChip(
                                onClick = { onQuickQuery(suggestion) },
                                label = { Text(suggestion, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }

                MessageInputField(
                    inputText = uiState.inputText,
                    onInputTextChanged = onInputTextChanged,
                    onSendMessage = onSendMessage,
                    onOpenAddMemoryDialog = { showAddMemoryDialog = true },
                    onVoiceInputClick = onMicAction,
                    isLoading = uiState.isLoading,
                    isListening = isListening || isConvActive
                )
            }
        }
    ) { paddingValues ->
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            // Live ElevenLabs Conversational AI session banner
            AnimatedVisibility(
                visible = isConvActive || convState.errorMessage != null || convState.transcriptEntries.isNotEmpty()
            ) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = Indigo500.copy(alpha = 0.12f)
                    )
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(
                                    imageVector = Icons.Default.RecordVoiceOver,
                                    contentDescription = null,
                                    tint = Indigo500,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    val statusText = when (convState.connectionState) {
                                        ConversationalConnectionState.CONNECTING -> "Connecting to ElevenLabs Agent..."
                                        ConversationalConnectionState.CONNECTED -> {
                                            if (convState.isMuted) "Live Agent • Muted"
                                            else if (convState.agentMode == ConversationalAgentMode.SPEAKING) "Live Agent • Speaking"
                                            else "Live Agent • Listening"
                                        }
                                        ConversationalConnectionState.DISCONNECTING -> "Disconnecting..."
                                        ConversationalConnectionState.ERROR -> "Live Agent Error"
                                        ConversationalConnectionState.DISCONNECTED -> "Last Live Conversation"
                                    }
                                    Text(
                                        text = statusText,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = Indigo500
                                    )
                                    convState.lastToolCallSummary?.let { toolInfo ->
                                        Text(
                                            text = toolInfo,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Emerald500
                                        )
                                    }
                                }
                            }
                            if (isConvActive) {
                                Row {
                                    IconButton(onClick = onToggleConversationalMute) {
                                        Icon(
                                            imageVector = if (convState.isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                                            contentDescription = if (convState.isMuted) "Unmute" else "Mute",
                                            tint = if (convState.isMuted) MaterialTheme.colorScheme.error else Indigo500
                                        )
                                    }
                                    IconButton(onClick = onStopConversationalAgent) {
                                        Icon(
                                            imageVector = Icons.Default.CallEnd,
                                            contentDescription = "End live session",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }

                        convState.errorMessage?.let { convErr ->
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = convErr,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = onClearConversationalError) {
                                    Text("Dismiss")
                                }
                            }
                        }

                        if (convState.transcriptEntries.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            convState.transcriptEntries.takeLast(3).forEach { entry ->
                                Text(
                                    text = "${if (entry.isUser) "You" else "Mnemo (ElevenLabs)"}: ${entry.text}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            if (uiState.errorMessage != null) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = uiState.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        if (uiState.lastFailedQuery != null) {
                            IconButton(onClick = onRetryLastQuery) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Retry query",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        } else {
                            TextButton(onClick = onRetryVoice) {
                                Text("Retry", color = MaterialTheme.colorScheme.error)
                            }
                        }
                        TextButton(onClick = onClearError) {
                            Text("Dismiss", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val lastAssistantId = uiState.messages.lastOrNull { it.sender == MessageSender.ASSISTANT }?.id
                items(uiState.messages, key = { it.id }) { message ->
                    MessageBubble(
                        message = message,
                        isSpeakingThis = isSpeaking && message.id == lastAssistantId,
                        onCopyClick = { text ->
                            clipboardManager.setText(AnnotatedString(text))
                            Toast.makeText(context, "Copied response", Toast.LENGTH_SHORT).show()
                        },
                        onSpeakClick = onSpeakMessage,
                        onStopSpeakingClick = onStopSpeaking
                    )
                }

                if (uiState.isLoading) {
                    item(key = "loading_bubble") {
                        LoadingBubble()
                    }
                }
            }
        }
    }

    if (showAddMemoryDialog) {
        AddMemoryDialog(
            onDismissRequest = { showAddMemoryDialog = false },
            onConfirm = { title, content, sourceType, approveCloud ->
                onSaveMemory(title, content, sourceType, approveCloud)
            }
        )
    }

    if (showClearConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearConfirmDialog = false },
            title = { Text("Clear Conversation?") },
            text = { Text("This clears the current chat messages on screen. Your saved encrypted memories will remain intact.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirmDialog = false
                        onClearChat()
                    }
                ) {
                    Text("Clear")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirmDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showElevenLabsConsentDialog) {
        AlertDialog(
            onDismissRequest = { showElevenLabsConsentDialog = false },
            title = { Text("Enable ElevenLabs Live Voice?") },
            text = {
                Text(
                    "Connects to your selected ElevenLabs Voice Assistant over your network and registers the local ask_mnemo tool so you can query encrypted memories with real-time natural voice. You can switch back to Private Offline anytime."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showElevenLabsConsentDialog = false
                        val hasPermission = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasPermission) {
                            onEnableAndStartConversationalAgent()
                        } else {
                            convMicPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                ) {
                    Text("Connect Live AI")
                }
            },
            dismissButton = {
                TextButton(onClick = { showElevenLabsConsentDialog = false }) {
                    Text("Stay Offline")
                }
            }
        )
    }
}
