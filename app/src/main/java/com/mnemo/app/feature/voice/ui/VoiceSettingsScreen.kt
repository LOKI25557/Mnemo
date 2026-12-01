package com.mnemo.app.feature.voice.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mnemo.app.BuildConfig
import com.mnemo.app.feature.voice.provider.ElevenLabsConfig
import com.mnemo.app.feature.voice.provider.HybridSpeechRouter
import com.mnemo.app.feature.voice.provider.VoiceConsentManager
import com.mnemo.app.feature.voice.provider.VoiceMode
import com.mnemo.app.ui.components.ObsidianCircleIconButton
import com.mnemo.app.ui.theme.Emerald500
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun VoiceSettingsScreen(
    consentManager: VoiceConsentManager,
    speechRouter: HybridSpeechRouter,
    onNavigateBack: () -> Unit
) {
    val prefs by consentManager.state.collectAsStateWithLifecycle()
    val routeStatus by speechRouter.routeStatus.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var agentIdInput by remember(prefs.agentId) { mutableStateOf(prefs.agentId) }
    var proxyUrlInput by remember(prefs.proxyBaseUrl) { mutableStateOf(prefs.proxyBaseUrl) }
    var proxyTokenInput by remember { mutableStateOf("") }
    var directApiKeyInput by remember { mutableStateOf("") }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                ObsidianCircleIconButton(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    onClick = onNavigateBack
                )
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Voice &\nElevenLabs",
                        style = MaterialTheme.typography.displaySmall
                    )
                    Text(
                        text = if (BuildConfig.IS_HYBRID_FLAVOR) {
                            "Priority: ElevenLabs first · Auto-fallback to Offline Vosk & Android TTS"
                        } else {
                            "Mnemo Offline APK: Strictly local Vosk + Android TTS (no Internet permission)"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (BuildConfig.IS_HYBRID_FLAVOR) {
                        Text(
                            text = "Active Route: ${routeStatus.providerLabel} · Credentials: ${
                                if (prefs.hasDirectApiKey || prefs.hasProxyAuthToken) "Loaded" else "Not configured"
                            }",
                            style = MaterialTheme.typography.labelSmall,
                            color = Emerald500
                        )
                    }
                }
            }

            // Voice Mode Selector
            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Voice Execution Mode", fontWeight = FontWeight.Bold)
                        if (!BuildConfig.IS_HYBRID_FLAVOR) {
                            Text(
                                text = "You opened the Offline-only app ('Mnemo Offline'). Open the main 'Mnemo' app to enable ElevenLabs.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        VoiceMode.entries.forEach { mode ->
                            val enabled = mode == VoiceMode.PRIVATE_OFFLINE || BuildConfig.IS_HYBRID_FLAVOR
                            val selected = prefs.voiceMode == mode
                            val label = when (mode) {
                                VoiceMode.ENHANCED_ELEVENLABS -> "ElevenLabs Voice First (Auto Offline Fallback)"
                                VoiceMode.CONVERSATIONAL_AGENT -> "ElevenLabs Live AI Agent (ask_mnemo)"
                                VoiceMode.PRIVATE_OFFLINE -> "Offline Voice Assistant (Vosk + Local TTS)"
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = label,
                                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                FilterChip(
                                    selected = selected,
                                    enabled = enabled,
                                    onClick = {
                                        when (mode) {
                                            VoiceMode.PRIVATE_OFFLINE -> consentManager.switchToOfflineVoice()
                                            VoiceMode.ENHANCED_ELEVENLABS,
                                            VoiceMode.CONVERSATIONAL_AGENT -> consentManager.enableElevenLabsFirst(mode)
                                        }
                                    },
                                    label = { Text(if (selected) "Active" else "Enable") }
                                )
                            }
                        }
                    }
                }
            }

            // Playback & Fallback Switches + Speed Slider
            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Speech & Privacy Controls", fontWeight = FontWeight.Bold)

                        SettingSwitchRow(
                            title = "Auto-Speak Mnemo Answers",
                            subtitle = "Automatically read assistant replies aloud",
                            checked = prefs.autoSpeakResponses,
                            onCheckedChange = consentManager::setAutoSpeakResponses
                        )
                        SettingSwitchRow(
                            title = "Auto-Fallback to Offline",
                            subtitle = "Switch smoothly to local Android TTS when offline or unconfigured",
                            checked = prefs.autoFallbackToOffline,
                            onCheckedChange = consentManager::setAutoFallbackToOffline
                        )
                        if (BuildConfig.IS_HYBRID_FLAVOR) {
                            SettingSwitchRow(
                                title = "Consent: Enhanced Cloud TTS",
                                subtitle = "Allow sending non-confidential answer text to ElevenLabs voice synthesizer",
                                checked = prefs.hasCloudTtsConsent,
                                onCheckedChange = consentManager::setCloudTtsConsent
                            )
                            SettingSwitchRow(
                                title = "Consent: ElevenLabs Scribe STT (Optional)",
                                subtitle = "Opt-in cloud speech recognition inside Enhanced mode; Private Voice stays local Vosk",
                                checked = prefs.hasCloudSttConsent,
                                onCheckedChange = consentManager::setCloudSttConsent
                            )
                            SettingSwitchRow(
                                title = "Consent: Conversational AI Live Agent",
                                subtitle = "Allow real-time mic/voice session with strict private data blocking on ask_mnemo",
                                checked = prefs.hasConvAiConsent,
                                onCheckedChange = consentManager::setConvAiConsent
                            )
                        }

                        Text(
                            text = "Voice Preset & Speed (${String.format(Locale.US, "%.2fx", prefs.speechSpeed)})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ElevenLabsConfig.VOICE_PRESETS.forEach { preset ->
                                FilterChip(
                                    selected = prefs.selectedVoiceId == preset.voiceId,
                                    onClick = { consentManager.setSelectedVoiceId(preset.voiceId) },
                                    label = { Text(preset.name) }
                                )
                            }
                            if (prefs.selectedVoiceId.isNotBlank() &&
                                ElevenLabsConfig.VOICE_PRESETS.none { it.voiceId == prefs.selectedVoiceId }
                            ) {
                                FilterChip(
                                    selected = true,
                                    onClick = {},
                                    label = { Text("Custom (.env)") }
                                )
                            }
                        }
                        Slider(
                            value = prefs.speechSpeed,
                            onValueChange = { consentManager.setSpeechSpeed(it) },
                            valueRange = 0.7f..1.2f
                        )
                        Button(
                            onClick = {
                                scope.launch {
                                    speechRouter.speak("Hello, I am Mnemo, your encrypted personal memory assistant.")
                                }
                            },
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = Color.White)
                        ) {
                            Text("Preview Active Voice")
                        }
                    }
                }
            }

            // Hybrid Agent / Backend Proxy Configuration (Stored inside EncryptedSharedPreferences)
            if (BuildConfig.IS_HYBRID_FLAVOR) {
                item {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("ElevenLabs Agent & Proxy Configuration", fontWeight = FontWeight.Bold)
                            Text(
                                text = "Credentials stay encrypted on-device in Android Keystore EncryptedSharedPreferences and are never committed or logged.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedTextField(
                                value = agentIdInput,
                                onValueChange = { agentIdInput = it },
                                label = { Text("Conversational Agent ID") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = proxyUrlInput,
                                onValueChange = { proxyUrlInput = it },
                                label = { Text("FastAPI Proxy Base URL (optional for private agents)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = proxyTokenInput,
                                onValueChange = { proxyTokenInput = it },
                                label = { Text(if (prefs.hasProxyAuthToken) "Proxy Bearer Token (Saved)" else "Proxy Bearer Token (optional)") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = directApiKeyInput,
                                onValueChange = { directApiKeyInput = it },
                                label = { Text(if (prefs.hasDirectApiKey) "Dev ElevenLabs API Key (Saved)" else "Dev Direct API Key (optional)") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            SettingSwitchRow(
                                title = "Require Private Agent Token",
                                subtitle = "Fetch short-lived ConvAI token from your FastAPI backend",
                                checked = prefs.usePrivateAgentToken,
                                onCheckedChange = consentManager::setUsePrivateAgentToken
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        consentManager.setAgentId(agentIdInput)
                                        consentManager.setProxyConfiguration(
                                            baseUrl = proxyUrlInput,
                                            bearerToken = proxyTokenInput.takeIf { it.isNotBlank() }
                                        )
                                        if (directApiKeyInput.isNotBlank()) {
                                            consentManager.setDirectApiKey(directApiKeyInput)
                                        }
                                        proxyTokenInput = ""
                                        directApiKeyInput = ""
                                        scope.launch {
                                            snackbarHostState.showSnackbar("Voice provider configuration encrypted & saved")
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = Color.White),
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text("Save Config")
                                }
                                OutlinedButton(
                                    onClick = {
                                        consentManager.clearCredentials()
                                        scope.launch {
                                            snackbarHostState.showSnackbar("Saved provider credentials cleared")
                                        }
                                    },
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text("Clear Keys")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = MaterialTheme.colorScheme.primary)
        )
    }
}
