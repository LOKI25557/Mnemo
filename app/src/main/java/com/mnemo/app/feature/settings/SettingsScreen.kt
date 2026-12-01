package com.mnemo.app.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mnemo.app.BuildConfig
import com.mnemo.app.ui.theme.LavenderPastel
import com.mnemo.app.ui.theme.ObsidianBorder
import com.mnemo.app.ui.theme.ObsidianSurface
import com.mnemo.app.ui.theme.VioletPrimary

@Composable
fun SettingsScreen(
    prefsState: AppPreferencesState,
    onSetTheme: (preferDark: Boolean, followSystem: Boolean) -> Unit,
    onNavigateToDataSources: () -> Unit,
    onNavigateToVoiceSettings: () -> Unit,
    onNavigateToPrivacyCenter: () -> Unit,
    onNavigateToVoiceStudio: () -> Unit,
    onNavigateToDiagnostics: () -> Unit,
    onReplayOnboarding: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column {
                Text(
                    text = "Control\nCenter",
                    style = MaterialTheme.typography.displaySmall
                )
                Text(
                    text = if (BuildConfig.IS_HYBRID_FLAVOR) {
                        "Mnemo Hybrid · Offline Vault + Optional ElevenLabs"
                    } else {
                        "Mnemo Offline · Strictly On-Device"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = LavenderPastel
                )
            }
        }

        item {
            SettingsNavBentoCard(
                icon = Icons.Default.Hub,
                title = "Data Sources & Connectors",
                subtitle = "Contacts, Calendar, Calls, Notifications, SAF Docs & Cloud Status",
                onClick = onNavigateToDataSources
            )
        }

        item {
            SettingsNavBentoCard(
                icon = Icons.Default.GraphicEq,
                title = "Voice & ElevenLabs Agent",
                subtitle = "Offline Vosk/TTS, Eric Voice, ConvAI Live Agent & Proxy Config",
                onClick = onNavigateToVoiceSettings
            )
        }

        item {
            SettingsNavBentoCard(
                icon = Icons.Default.Shield,
                title = "Privacy & Encryption Center",
                subtitle = "SQLCipher Verification, Biometric Lock, Audit Log & Secure Wipe",
                onClick = onNavigateToPrivacyCenter
            )
        }

        item {
            SettingsNavBentoCard(
                icon = Icons.Default.Mic,
                title = "Voice Studio & STT Lab",
                subtitle = "Test Vosk model loading, live speech recognition, and offline TTS",
                onClick = onNavigateToVoiceStudio
            )
        }

        item {
            SettingsNavBentoCard(
                icon = Icons.Default.Security,
                title = "Hardware & System Diagnostics",
                subtitle = "Database file inspection, RAM/storage SLM check & Keystore probe",
                onClick = onNavigateToDiagnostics
            )
        }

        // Theme Selector
        item {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Appearance", fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !prefsState.followSystemTheme && prefsState.preferDarkTheme,
                            onClick = { onSetTheme(true, false) },
                            label = { Text("Obsidian Dark") }
                        )
                        FilterChip(
                            selected = !prefsState.followSystemTheme && !prefsState.preferDarkTheme,
                            onClick = { onSetTheme(false, false) },
                            label = { Text("Lavender Light") }
                        )
                        FilterChip(
                            selected = prefsState.followSystemTheme,
                            onClick = { onSetTheme(true, true) },
                            label = { Text("System") }
                        )
                    }
                    Text(
                        text = "Replay Onboarding Welcome",
                        style = MaterialTheme.typography.labelMedium,
                        color = LavenderPastel,
                        modifier = Modifier
                            .clickable { onReplayOnboarding() }
                            .padding(vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsNavBentoCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(24.dp),
        color = ObsidianSurface,
        border = BorderStroke(1.dp, ObsidianBorder)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = VioletPrimary.copy(alpha = 0.16f),
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = LavenderPastel,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                tint = Color.Gray,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
