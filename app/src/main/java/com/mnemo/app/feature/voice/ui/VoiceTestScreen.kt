package com.mnemo.app.feature.voice.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.mnemo.app.feature.voice.core.VoiceState
import com.mnemo.app.feature.voice.core.VoiceUiMode
import com.mnemo.app.feature.voice.stt.VoskModelLoader
import com.mnemo.app.ui.components.MnemoCompanionOrb
import com.mnemo.app.ui.components.RibbonWave
import com.mnemo.app.ui.theme.Emerald500
import com.mnemo.app.ui.theme.Indigo500
import com.mnemo.app.ui.theme.Sky400
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceTestScreen(
    uiState: VoiceTestUiState,
    onStartListening: () -> Unit,
    onStopListening: () -> Unit,
    onAskMnemo: () -> Unit,
    onToggleAutoAskMnemo: (Boolean) -> Unit,
    onInputTextChanged: (String) -> Unit,
    onSpeakText: (String) -> Unit,
    onStopSpeaking: () -> Unit,
    onStopAll: () -> Unit,
    onClearTranscript: () -> Unit,
    onClearError: () -> Unit,
    onRefreshDiagnostics: () -> Unit,
    onPermissionResult: (Boolean) -> Unit,
    onNavigateBack: () -> Unit
) {
    val clipboardManager = LocalClipboardManager.current
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                onStopAll()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        onPermissionResult(isGranted)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Offline Voice Test",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Phase 1: STT & TTS (Zero Network)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Navigate Back"
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onRefreshDiagnostics) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh Diagnostics"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Live Voice Assistant Hero Stage (Answer Card -> Query Text -> Lilac RibbonWave -> Mic Button)
            item {
                val isListening = uiState.voiceUiMode == VoiceUiMode.LISTENING
                val talkBackStatus = when (uiState.voiceUiMode) {
                    VoiceUiMode.LISTENING -> "Listening"
                    VoiceUiMode.THINKING -> "Searching your memory"
                    VoiceUiMode.SPEAKING -> "Speaking"
                    VoiceUiMode.IDLE -> when (uiState.modelLoadState) {
                        VoskModelLoader.ModelLoadState.EXTRACTING -> "Loading offline model (${(uiState.extractionProgress * 100).toInt()}%)"
                        else -> "Ready to listen"
                    }
                }
                val micActionDescription = if (isListening) "Stop listening" else "Start listening"

                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                MnemoCompanionOrb(
                                    mode = uiState.voiceUiMode,
                                    level = uiState.audioLevel,
                                    size = 38.dp
                                )
                                Column {
                                    Text(
                                        text = talkBackStatus,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = uiState.statusMessage ?: "Tap microphone or speak naturally",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        // Source-linked Answer Card ABOVE transcript & wave
                        AnimatedVisibility(
                            visible = uiState.assistantResponse.isNotBlank() || uiState.voiceUiMode == VoiceUiMode.THINKING
                        ) {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = if (uiState.voiceUiMode == VoiceUiMode.THINKING) {
                                            "Searching your memory..."
                                        } else {
                                            uiState.assistantResponse
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (uiState.answerSources.isNotEmpty() && uiState.voiceUiMode != VoiceUiMode.THINKING) {
                                        Row(
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            uiState.answerSources.forEach { src ->
                                                Surface(
                                                    shape = RoundedCornerShape(999.dp),
                                                    color = MaterialTheme.colorScheme.surface,
                                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                                ) {
                                                    Text(
                                                        text = src,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Recognized Query Text Card ABOVE the RibbonWave
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(
                                    text = if (uiState.recognizedText.isNotBlank()) {
                                        "\"${uiState.recognizedText}\""
                                    } else if (isListening) {
                                        "Listening... speak your question"
                                    } else {
                                        "Recognized speech will appear here"
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = if (uiState.recognizedText.isNotBlank()) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                                if (uiState.recognizedText.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = onAskMnemo,
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                        ) {
                                            Text("Ask Mnemo", style = MaterialTheme.typography.labelSmall)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                clipboardManager.setText(AnnotatedString(uiState.recognizedText))
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                        ) {
                                            Text("Copy", style = MaterialTheme.typography.labelSmall)
                                        }
                                        OutlinedButton(
                                            onClick = onClearTranscript,
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                        ) {
                                            Text("Clear", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }

                        // Reactive Lilac Dawn RibbonWave (~220.dp full-width) ABOVE Mic Button
                        RibbonWave(
                            level = uiState.audioLevel,
                            mode = uiState.voiceUiMode,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                        )

                        // Centered Interactive Mic Button
                        Surface(
                            shape = CircleShape,
                            color = if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            shadowElevation = 8.dp,
                            modifier = Modifier
                                .size(72.dp)
                                .clip(CircleShape)
                                .semantics {
                                    contentDescription = micActionDescription
                                }
                        ) {
                            IconButton(
                                onClick = {
                                    if (isListening) {
                                        onStopListening()
                                    } else if (uiState.isMicPermissionGranted) {
                                        onStartListening()
                                    } else {
                                        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                },
                                enabled = uiState.modelLoadState != VoskModelLoader.ModelLoadState.EXTRACTING &&
                                    uiState.voiceUiMode != VoiceUiMode.THINKING,
                                modifier = Modifier.fillMaxSize()
                            ) {
                                Icon(
                                    imageVector = if (isListening) Icons.Default.Stop else Icons.Default.Mic,
                                    contentDescription = micActionDescription,
                                    tint = Color.White,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Auto-send & speak reply",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Switch(
                                checked = uiState.isAutoAskMnemoEnabled,
                                onCheckedChange = onToggleAutoAskMnemo
                            )
                        }
                    }
                }
            }

            // 2. Error Banner if present
            item {
                AnimatedVisibility(visible = uiState.errorMessage != null) {
                    uiState.errorMessage?.let { error ->
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = error,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = onClearError) {
                                    Icon(
                                        imageVector = Icons.Default.Clear,
                                        contentDescription = "Dismiss Error",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. Text-to-Speech (TTS) Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = CircleShape,
                                color = Emerald500.copy(alpha = 0.2f),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                        contentDescription = null,
                                        tint = Emerald500,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = "Offline Text-to-Speech",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Android Native TTS (Verified Offline)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Manual Text Input Field
                        OutlinedTextField(
                            value = uiState.inputText,
                            onValueChange = onInputTextChanged,
                            label = { Text("Text to speak") },
                            placeholder = { Text("Type text to read aloud offline...") },
                            modifier = Modifier.fillMaxWidth(),
                            maxLines = 4,
                            shape = RoundedCornerShape(10.dp)
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        // TTS Controls
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val isSpeaking = uiState.voiceState == VoiceState.SPEAKING

                            Button(
                                onClick = { onSpeakText(uiState.inputText) },
                                enabled = !isSpeaking && uiState.inputText.isNotBlank(),
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = Emerald500)
                            ) {
                                Icon(imageVector = Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Speak")
                            }

                            if (isSpeaking) {
                                Button(
                                    onClick = onStopSpeaking,
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                                ) {
                                    Icon(imageVector = Icons.Default.Stop, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Stop Speaking")
                                }
                            }
                        }
                    }
                }
            }

            // 5. Diagnostics & System Capabilities Panel
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Offline Diagnostics & Setup Guide",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(10.dp))

                        DiagnosticRow(
                            title = "Microphone Permission",
                            isOk = uiState.isMicPermissionGranted,
                            detail = if (uiState.isMicPermissionGranted) "Granted" else "Denied / Required"
                        )
                        DiagnosticRow(
                            title = "Vosk STT Acoustic Model",
                            isOk = uiState.isModelAvailable,
                            detail = if (uiState.isModelAvailable) {
                                uiState.modelLocation ?: "Ready in assets/internal storage"
                            } else {
                                "Place model in internal storage: files/vosk-model"
                            }
                        )
                        DiagnosticRow(
                            title = "Android Offline TTS Voice",
                            isOk = uiState.isTtsAvailable,
                            detail = if (uiState.isTtsAvailable) {
                                "${uiState.ttsVoiceName ?: "Default"} (Offline verified)"
                            } else {
                                "Install offline voice in Settings > Accessibility > Text-to-speech"
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceStateBanner(
    state: VoiceState,
    modelLoadState: VoskModelLoader.ModelLoadState,
    extractionProgress: Float,
    statusMessage: String?
) {
    val isExtracting = modelLoadState == VoskModelLoader.ModelLoadState.EXTRACTING
    val (color, label, icon) = if (isExtracting) {
        Triple(Sky400, "LOADING MODEL — ${(extractionProgress * 100).toInt()}%", Icons.Default.GraphicEq)
    } else {
        when (state) {
            VoiceState.IDLE -> Triple(Color(0xFF64748B), "IDLE — Ready", Icons.Default.CheckCircle)
            VoiceState.LISTENING -> Triple(Color(0xFFEF4444), "LISTENING — Microphone Active", Icons.Default.Mic)
            VoiceState.PROCESSING -> Triple(Color(0xFFF59E0B), "PROCESSING — Decoding Audio", Icons.Default.GraphicEq)
            VoiceState.THINKING -> Triple(Indigo500, "THINKING — Querying Mnemo", Icons.Default.Psychology)
            VoiceState.SPEAKING -> Triple(Emerald500, "SPEAKING — Audio Synthesis", Icons.AutoMirrored.Filled.VolumeUp)
            VoiceState.ERROR -> Triple(Color(0xFFE11D48), "ERROR — Review Details Below", Icons.Default.ErrorOutline)
        }
    }

    val animatedColor by animateColorAsState(targetValue = color, label = "stateColor")

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = animatedColor.copy(alpha = 0.12f))
    ) {
        Column {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = animatedColor,
                    modifier = Modifier.size(28.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = animatedColor
                    )
                    statusMessage?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (isExtracting && extractionProgress > 0f) {
                LinearProgressIndicator(
                    progress = { extractionProgress },
                    modifier = Modifier.fillMaxWidth(),
                    color = animatedColor,
                    trackColor = animatedColor.copy(alpha = 0.2f)
                )
            } else if (isExtracting || state == VoiceState.LISTENING || state == VoiceState.PROCESSING || state == VoiceState.THINKING || state == VoiceState.SPEAKING) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = animatedColor,
                    trackColor = animatedColor.copy(alpha = 0.2f)
                )
            }
        }
    }
}

@Composable
private fun DiagnosticRow(
    title: String,
    isOk: Boolean,
    detail: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(
                    color = if (isOk) Emerald500 else Color(0xFFF59E0B),
                    shape = CircleShape
                )
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
