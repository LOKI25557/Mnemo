package com.mnemo.app.feature.privacy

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.mnemo.app.ui.components.ObsidianCircleIconButton
import com.mnemo.app.ui.theme.Emerald500
import com.mnemo.app.ui.theme.LavenderPastel
import com.mnemo.app.ui.theme.ObsidianBorder
import com.mnemo.app.ui.theme.ObsidianSurface
import com.mnemo.app.ui.theme.Rose500
import com.mnemo.app.ui.theme.VioletHero
import com.mnemo.core.model.DataSourceType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PrivacyCenterScreen(
    uiState: PrivacyDashboardUiState,
    onToggleBiometric: (Boolean, FragmentActivity?) -> Unit,
    onSetRetentionDays: (Int) -> Unit,
    onPruneNow: () -> Unit,
    onDeleteSourceData: (DataSourceType) -> Unit,
    onRevokeCloudVoiceConsent: () -> Unit,
    onWipeAllMemory: () -> Unit,
    onClearBanner: () -> Unit,
    onNavigateBack: () -> Unit
) {
    val activity = LocalContext.current as? FragmentActivity
    val snackbarHostState = remember { SnackbarHostState() }
    var showWipeStepOne by remember { mutableStateOf(false) }
    var showWipeStepTwo by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.userBanner) {
        uiState.userBanner?.let {
            snackbarHostState.showSnackbar(it)
            onClearBanner()
        }
    }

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
                Column {
                    Text(
                        text = "Privacy &\nEncryption",
                        style = MaterialTheme.typography.displaySmall
                    )
                    Text(
                        text = "Hardware Keystore AES-256 · Zero silent network transmission",
                        style = MaterialTheme.typography.labelSmall,
                        color = LavenderPastel
                    )
                }
            }

            // Verification Status Card
            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Vault Security Status",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = uiState.diagnosticReport?.let {
                                "${it.databaseStatus.badge} — ${it.databaseStatus.description}"
                            } ?: "Evaluating encrypted database state...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Emerald500
                        )
                        Text(
                            text = "Indexed Memories: ${uiState.indexedCount} · Vector Chunks: ${uiState.embeddingCount}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        uiState.llmDeviceReport?.let { llm ->
                            Text(
                                text = "Intelligence Mode: ${llm.activeMode.name.replace('_', ' ')} (${llm.availableRamMb} MB free RAM · ${llm.freeStorageMb} MB free disk)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Biometric Lock Card
            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Biometric Vault Lock", fontWeight = FontWeight.Bold)
                            Text(
                                text = uiState.biometricStatus,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = uiState.isBiometricLockEnabled,
                            onCheckedChange = { onToggleBiometric(it, activity) },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = VioletHero)
                        )
                    }
                }
            }

            // Retention Policy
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
                        Text("Data Retention Policy", fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(7 to "7 Days", 30 to "30 Days", 90 to "90 Days", 0 to "Keep Forever").forEach { (days, label) ->
                                FilterChip(
                                    selected = uiState.dataRetentionDays == days,
                                    onClick = { onSetRetentionDays(days) },
                                    label = { Text(label) }
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = onPruneNow,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text("Prune Expired Items Now")
                        }
                    }
                }
            }

            // Per-source clear + Cloud Voice Consent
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
                        Text("Clear Source Data", fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                DataSourceType.MESSAGE to "Messages",
                                DataSourceType.FILE to "Files",
                                DataSourceType.CALENDAR to "Calendar",
                                DataSourceType.CALL_LOG to "Calls",
                                DataSourceType.CONTACT to "Contacts"
                            ).forEach { (source, label) ->
                                OutlinedButton(
                                    onClick = { onDeleteSourceData(source) },
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text("Clear $label")
                                }
                            }
                        }
                        Text(
                            text = "Cloud Voice Consent: TTS=${uiState.hasCloudTtsConsent}, ConvAI=${uiState.hasConvAiConsent} (${uiState.cloudVoiceRecords.size} session logs)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (uiState.hasCloudTtsConsent || uiState.hasConvAiConsent || uiState.cloudVoiceRecords.isNotEmpty()) {
                            OutlinedButton(
                                onClick = onRevokeCloudVoiceConsent,
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text("Revoke Cloud Consent & Clear Logs")
                            }
                        }
                    }
                }
            }

            // Danger Zone: Wipe All
            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = Rose500.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, Rose500.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Cryptographic Erasure", fontWeight = FontWeight.Bold, color = Rose500)
                        Text(
                            text = "Permanently destroys SQLCipher records, reminders, semantic embeddings, and Keystore encryption keys.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = { showWipeStepOne = true },
                            colors = ButtonDefaults.buttonColors(containerColor = Rose500, contentColor = Color.White),
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text("Wipe All Encrypted Memory")
                        }
                    }
                }
            }

            // Persistent Access Audit Log
            item {
                Text(
                    text = "Local Access Audit Log (${uiState.auditRecords.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            if (uiState.auditRecords.isEmpty()) {
                item {
                    Text(
                        text = "No audit events recorded yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(uiState.auditRecords.take(20), key = { it.id }) { rec ->
                    val ts = SimpleDateFormat("MMM d, HH:mm:ss", Locale.getDefault()).format(Date(rec.timestamp))
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = ObsidianSurface,
                        border = BorderStroke(1.dp, ObsidianBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("${rec.sourceType.name} · ${rec.action}", fontWeight = FontWeight.SemiBold)
                                Text(ts, style = MaterialTheme.typography.labelSmall, color = LavenderPastel)
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = rec.details,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (showWipeStepOne) {
        AlertDialog(
            onDismissRequest = { showWipeStepOne = false },
            title = { Text("Confirm Full Data Wipe?") },
            text = { Text("All local memories, imported chats, reminders, and encryption keys will be deleted.") },
            confirmButton = {
                Button(
                    onClick = {
                        showWipeStepOne = false
                        showWipeStepTwo = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Rose500, contentColor = Color.White)
                ) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = { showWipeStepOne = false }) { Text("Cancel") }
            }
        )
    }

    if (showWipeStepTwo) {
        AlertDialog(
            onDismissRequest = { showWipeStepTwo = false },
            title = { Text("Final Confirmation", color = Rose500) },
            text = { Text("This action cannot be undone. Proceed with irreversible cryptographic erasure?") },
            confirmButton = {
                Button(
                    onClick = {
                        showWipeStepTwo = false
                        onWipeAllMemory()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Rose500, contentColor = Color.White)
                ) { Text("Erase Everything") }
            },
            dismissButton = {
                TextButton(onClick = { showWipeStepTwo = false }) { Text("Abort") }
            }
        )
    }
}
