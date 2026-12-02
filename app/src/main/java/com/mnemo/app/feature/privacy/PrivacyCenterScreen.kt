package com.mnemo.app.feature.privacy

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import com.mnemo.app.ui.theme.Rose500
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.privacy.SyncState
import com.mnemo.core.security.VaultLockState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PrivacyCenterScreen(
    uiState: PrivacyDashboardUiState,
    onToggleBiometric: (Boolean, FragmentActivity?) -> Unit,
    onSetRetentionDays: (Int) -> Unit,
    onSetFutureCloudSyncIntervalHours: (Int) -> Unit = {},
    onToggleCloudArchiving: (Boolean) -> Unit = {},
    onToggleCloudWifiOnly: (Boolean) -> Unit = {},
    onToggleCloudObservability: (Boolean) -> Unit = {},
    onToggleStorageOptimizationPrune: (Boolean) -> Unit = {},
    onUpdateCloudEndpointConfig: (String, String) -> Unit = { _, _ -> },
    onBuildCloudSignInIntent: (Activity) -> Intent? = { null },
    onHandleCloudSignInResult: (Intent?) -> Unit = {},
    onDisconnectCloudAccount: () -> Unit = {},
    onSyncCloudNow: () -> Unit = {},
    onRetrieveAndDecryptArchive: (String) -> Unit = {},
    onDeleteArchivedRecord: (String) -> Unit = {},
    onClearDecryptedArchivePreview: () -> Unit = {},
    onSetVaultAutoLockTimeout: (Long) -> Unit = {},
    onToggleFlagSecure: (Boolean) -> Unit = {},
    onLockVaultNow: () -> Unit = {},
    onClearCacheNow: () -> Unit = {},
    onPruneNow: () -> Unit,
    onDeleteSourceData: (DataSourceType) -> Unit,
    onRevokeCloudVoiceConsent: () -> Unit,
    onWipeAllMemory: () -> Unit,
    onClearBanner: () -> Unit,
    onNavigateToDiagnostics: () -> Unit = {},
    onNavigateToPrivateVault: () -> Unit = {},
    onNavigateBack: () -> Unit
) {
    val activity = LocalContext.current as? FragmentActivity
    val snackbarHostState = remember { SnackbarHostState() }
    var showWipeStepOne by remember { mutableStateOf(false) }
    var showWipeStepTwo by remember { mutableStateOf(false) }
    var showCloudConfigEditor by remember { mutableStateOf(false) }
    var workerUrlInput by remember(uiState.cloudWorkerUrl) { mutableStateOf(uiState.cloudWorkerUrl) }
    var webClientIdInput by remember(uiState.cloudWebClientId) { mutableStateOf(uiState.cloudWebClientId) }

    val cloudSignInLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        onHandleCloudSignInResult(result.data)
    }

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
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Privacy &\nEncryption",
                        style = MaterialTheme.typography.displaySmall
                    )
                    Text(
                        text = "Hardware Keystore AES-256 · Zero silent network transmission",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onNavigateToPrivateVault,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("View Private Vault", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onNavigateToDiagnostics,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Diagnostics", maxLines = 1)
                        }
                    }
                }
            }

            // Verification Status Card
            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                            text = "General Temporary: ${uiState.indexedCount} · Private Vault: ${uiState.privateVaultCount} · Vector Chunks: ${uiState.embeddingCount}",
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

            // Real Storage & Privacy Dashboard Card
            uiState.storageMetrics?.let { metrics ->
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
                            Text(
                                text = "Encrypted Storage Metrics",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            StorageBarRow("General Temporary DB", metrics.generalDbBytes, metrics.totalMnemoBytes)
                            StorageBarRow("Private Memory Vault DB", metrics.privateVaultDbBytes, metrics.totalMnemoBytes)
                            StorageBarRow("Offline Voice (Vosk)", metrics.voskModelBytes, metrics.totalMnemoBytes)
                            StorageBarRow("App Cache", metrics.cacheBytes, metrics.totalMnemoBytes)
                            StorageBarRow("Cloudflare D1 Encrypted Archive", metrics.archivedCloudBytes, uiState.cloudStorageUsage.quotaBytes)
                            val freeMb = metrics.availableDeviceStorageBytes / (1024L * 1024L)
                            val totalMb = metrics.totalMnemoBytes / (1024L * 1024L)
                            val reclaimedKb = metrics.reclaimedLocalBytes / 1024L
                            Text(
                                text = "Total Mnemo Footprint: $totalMb MB · Free Disk: $freeMb MB · Reclaimed Local: $reclaimedKb KB · Pending Upload: ${metrics.pendingCloudUploadCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (metrics.isLowStorage) Rose500 else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = onClearCacheNow,
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text("Clear Temporary Cache")
                            }
                        }
                    }
                }
            }

            // Cloudflare Workers + D1 Free-Tier Zero-Plaintext Cloud Archiving Dashboard
            item {
                val usage = uiState.cloudStorageUsage
                val acct = uiState.cloudAccountStatus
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Cloudflare Workers + D1 Archive", fontWeight = FontWeight.Bold)
                                Text(
                                    text = if (acct.isSupportedInBuild) uiState.futureCloudStatusText else "Offline build — zero cloud networking",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (uiState.isCloudArchivingEnabled && acct.isSignedIn) Emerald500 else MaterialTheme.colorScheme.primary
                                )
                            }
                            if (acct.isSupportedInBuild) {
                                Switch(
                                    checked = uiState.isCloudArchivingEnabled,
                                    onCheckedChange = onToggleCloudArchiving,
                                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = MaterialTheme.colorScheme.primary)
                                )
                            }
                        }

                        Text(
                            text = "Your private information never leaves this device. Only approved non-sensitive memories become eligible for encrypted cloud archival after the selected retention period.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (acct.isSupportedInBuild) {
                            val quotaMb = (usage.quotaBytes / (1024L * 1024L)).coerceAtLeast(1L)
                            val usedKb = usage.usedBytes / 1024L
                            val lastSyncLabel = usage.lastSyncAtMs?.let {
                                SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(it))
                            } ?: "Never"
                            val nextSyncLabel = usage.nextSyncEstimateMs?.let {
                                SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(it))
                            } ?: "Every ${uiState.futureCloudSyncIntervalHours}h when enabled"

                            Text(
                                text = "Account: ${acct.email ?: acct.ownerId ?: "Not signed in"} · Archived: ${usage.archivedCount} ($usedKb KB / $quotaMb MB quota)",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Last Sync: $lastSyncLabel · Next Check: $nextSyncLabel · Waiting Retention: ${uiState.waitingRetentionCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (uiState.lastCloudSyncMessage.isNotBlank()) {
                                Text(
                                    text = uiState.lastCloudSyncMessage,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(1 to "1h", 6 to "6h", 12 to "12h", 24 to "24h").forEach { (hrs, label) ->
                                    FilterChip(
                                        selected = uiState.futureCloudSyncIntervalHours == hrs,
                                        onClick = { onSetFutureCloudSyncIntervalHours(hrs) },
                                        label = { Text("Sync: $label") }
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Wi-Fi / Unmetered Only", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                Switch(
                                    checked = uiState.cloudWifiOnly,
                                    onCheckedChange = onToggleCloudWifiOnly
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Cloud Observability (Zero-PII Aggregate)", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                    Text(
                                        text = "Off by default; uploads coarse anonymous aggregate counters only",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = uiState.isCloudObservabilityEnabled,
                                    onCheckedChange = onToggleCloudObservability
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Storage Optimization Cleanup", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                    Text(
                                        text = "Off by default; keep local copies even after D1 verification",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = uiState.isStorageOptimizationPruneEnabled,
                                    onCheckedChange = onToggleStorageOptimizationPrune
                                )
                            }

                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Button(
                                    onClick = onSyncCloudNow,
                                    enabled = !uiState.isCloudSyncInProgress,
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    if (uiState.isCloudSyncInProgress) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = Color.White
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }
                                    Text("Sync Now")
                                }

                                if (acct.isSignedIn) {
                                    OutlinedButton(
                                        onClick = onDisconnectCloudAccount,
                                        shape = RoundedCornerShape(999.dp)
                                    ) {
                                        Text("Disconnect")
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = {
                                            val act = activity ?: return@OutlinedButton
                                            val intent = onBuildCloudSignInIntent(act)
                                            if (intent != null) cloudSignInLauncher.launch(intent)
                                        },
                                        shape = RoundedCornerShape(999.dp)
                                    ) {
                                        Text("Sign In w/ Google")
                                    }
                                }

                                TextButton(onClick = { showCloudConfigEditor = !showCloudConfigEditor }) {
                                    Text(if (showCloudConfigEditor) "Hide Endpoint" else "Configure Endpoint")
                                }
                            }

                            if (showCloudConfigEditor) {
                                OutlinedTextField(
                                    value = workerUrlInput,
                                    onValueChange = { workerUrlInput = it },
                                    label = { Text("Cloudflare Worker URL") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = webClientIdInput,
                                    onValueChange = { webClientIdInput = it },
                                    label = { Text("Google Web Client ID (Audience)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedButton(
                                    onClick = {
                                        onUpdateCloudEndpointConfig(workerUrlInput, webClientIdInput)
                                        showCloudConfigEditor = false
                                    },
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text("Save Worker Configuration")
                                }
                            }

                            if (uiState.archivedRecords.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text("Archived Cloud Memory Browser (${uiState.archivedRecords.size})", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium)
                                uiState.archivedRecords.take(8).forEach { rec ->
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = rec.titlePreview.ifBlank { rec.memoryId },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Text(
                                                    text = if (rec.localPayloadPruned) "Cloud-Only" else rec.syncState.name,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (rec.syncState == SyncState.SYNCED) Emerald500 else MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            Text(
                                                text = "Size: ${rec.ciphertextSizeBytes} B · SHA256: ${rec.ciphertextChecksum.take(12)}…",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                OutlinedButton(onClick = { onRetrieveAndDecryptArchive(rec.memoryId) }) {
                                                    Text("Retrieve & Decrypt")
                                                }
                                                TextButton(onClick = { onDeleteArchivedRecord(rec.memoryId) }) {
                                                    Text("Delete Remote", color = Rose500)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Biometric Lock, Vault Auto-Lock & FLAG_SECURE Screen Protection
            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Biometric Vault Lock", fontWeight = FontWeight.Bold)
                                Text(
                                    text = "${uiState.biometricStatus} · Vault is ${if (uiState.isVaultLocked) "Locked" else "Unlocked"}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = uiState.isBiometricLockEnabled,
                                onCheckedChange = { onToggleBiometric(it, activity) },
                                colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = MaterialTheme.colorScheme.primary)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Screen Capture Shield (FLAG_SECURE)", fontWeight = FontWeight.Bold)
                                Text(
                                    text = "Block screenshots & recent-apps preview thumbnails",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = uiState.flagSecureEnabled,
                                onCheckedChange = onToggleFlagSecure,
                                colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = MaterialTheme.colorScheme.primary)
                            )
                        }
                        Text("Vault Auto-Lock Inactivity Timeout", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                VaultLockState.TIMEOUT_IMMEDIATE_MS to "Immediate",
                                VaultLockState.TIMEOUT_1_MIN_MS to "1m",
                                VaultLockState.TIMEOUT_5_MIN_MS to "5m",
                                VaultLockState.TIMEOUT_15_MIN_MS to "15m"
                            ).forEach { (ms, label) ->
                                FilterChip(
                                    selected = uiState.vaultAutoLockTimeoutMs == ms,
                                    onClick = { onSetVaultAutoLockTimeout(ms) },
                                    label = { Text(label) }
                                )
                            }
                        }
                        if (!uiState.isVaultLocked) {
                            OutlinedButton(
                                onClick = onLockVaultNow,
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text("Lock Private Vault Now")
                            }
                        }
                    }
                }
            }

            // Retention Policy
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
                        Text("Minimum Local Retention Before Cloud Archival", fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                7 to "7 Days",
                                14 to "14 Days",
                                30 to "30 Days",
                                90 to "90 Days",
                                -1 to "Never"
                            ).forEach { (days, label) ->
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
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("${rec.sourceType.name} · ${rec.action}", fontWeight = FontWeight.SemiBold)
                                Text(ts, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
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

    uiState.decryptedArchivePreview?.let { (title, content) ->
        AlertDialog(
            onDismissRequest = onClearDecryptedArchivePreview,
            title = { Text(title.ifBlank { "Decrypted Cloudflare Archive" }) },
            text = { Text(content) },
            confirmButton = {
                Button(onClick = onClearDecryptedArchivePreview) {
                    Text("Close")
                }
            }
        )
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

@Composable
private fun StorageBarRow(
    label: String,
    bytes: Long,
    totalBytes: Long
) {
    val kb = bytes / 1024L
    val formatted = if (kb >= 1024L) String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0)) else "$kb KB"
    val progress = if (totalBytes > 0L) (bytes.toFloat() / totalBytes.toFloat()).coerceIn(0.02f, 1f) else 0f
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text(formatted, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
        }
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth()
        )
    }
}
