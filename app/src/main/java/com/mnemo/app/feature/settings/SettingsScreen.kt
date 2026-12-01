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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mnemo.app.BuildConfig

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
                        "Mnemo Hybrid · ElevenLabs Priority + Encrypted Vault"
                    } else {
                        "Mnemo Offline · Strictly On-Device"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        item {
            Text(
                text = "DATA & VOICE PIPELINE",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold
            )
        }

        item {
            SettingsNavBentoCard(
                icon = Icons.Default.Hub,
                title = "Data Sources & Connectors",
                subtitle = "Contacts, Calendar, Calls, Gallery, Notifications & SAF Docs",
                onClick = onNavigateToDataSources
            )
        }

        item {
            SettingsNavBentoCard(
                icon = Icons.Default.GraphicEq,
                title = "Voice & ElevenLabs Agent",
                subtitle = "ElevenLabs priority, offline Vosk/TTS fallback & ConvAI settings",
                onClick = onNavigateToVoiceSettings
            )
        }

        item {
            SettingsNavBentoCard(
                icon = Icons.Default.Mic,
                title = "Voice Studio & STT Lab",
                subtitle = "Test live microphone speech recognition and voice output",
                onClick = onNavigateToVoiceStudio
            )
        }

        item {
            Text(
                text = "PRIVACY & SYSTEM HEALTH",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold
            )
        }

        item {
            SettingsNavBentoCard(
                icon = Icons.Default.Shield,
                title = "Privacy, Vault & Retention",
                subtitle = "Dual memory metrics, Biometric lock, FLAG_SECURE, Audit & Wipe",
                onClick = onNavigateToPrivacyCenter
            )
        }

        item {
            SettingsNavBentoCard(
                icon = Icons.Default.Security,
                title = "System Diagnostics & Health",
                subtitle = "Database ciphertext inspection, Keystore probe, RAM & Speech status",
                onClick = onNavigateToDiagnostics
            )
        }

        // Theme Selector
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
                    Text("Appearance", fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !prefsState.followSystemTheme && !prefsState.preferDarkTheme,
                            onClick = { onSetTheme(false, false) },
                            label = { Text("Mnemo Light") }
                        )
                        FilterChip(
                            selected = !prefsState.followSystemTheme && prefsState.preferDarkTheme,
                            onClick = { onSetTheme(true, false) },
                            label = { Text("Dark") }
                        )
                        FilterChip(
                            selected = prefsState.followSystemTheme,
                            onClick = { onSetTheme(false, true) },
                            label = { Text("System") }
                        )
                    }
                    Text(
                        text = "Replay Onboarding Welcome",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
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
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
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
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
