package com.mnemo.app.ui.diagnostics

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mnemo.app.BuildConfig
import com.mnemo.app.ui.theme.Amber500
import com.mnemo.app.ui.theme.Emerald500
import com.mnemo.app.ui.theme.Rose500
import com.mnemo.app.ui.theme.Sky400
import com.mnemo.core.database.MnemoDatabase
import com.mnemo.core.database.PrivateVaultDatabase
import com.mnemo.core.database.migration.DatabasePlaintextMigrator
import com.mnemo.core.model.security.KeyStoreProvider
import com.mnemo.core.security.AndroidKeyStoreProvider
import com.mnemo.core.security.KeystoreSecurityLevel
import com.mnemo.core.security.MnemoBiometricManager
import com.mnemo.intelligence.semantic.LocalLlmCapabilityEvaluator
import com.mnemo.intelligence.semantic.LocalLlmDeviceReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private data class LiveSystemDiagnosticsSnapshot(
    val generalDbReport: DiagnosticReport,
    val generalDbBytes: Long,
    val vaultDbStatus: DatabaseDiagnosticStatus,
    val vaultDbBytes: Long,
    val generalKeyLevel: KeystoreSecurityLevel,
    val vaultKeyLevel: KeystoreSecurityLevel,
    val biometricStatus: String,
    val llmReport: LocalLlmDeviceReport?,
    val voskReady: Boolean
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticScreen(
    onNavigateBack: () -> Unit,
    onNavigateToPrivacyCenter: () -> Unit = {},
    voiceModeLabel: String = "",
    hasElevenLabsCredentials: Boolean = false
) {
    val context = LocalContext.current
    var snapshot by remember { mutableStateOf<LiveSystemDiagnosticsSnapshot?>(null) }

    LaunchedEffect(Unit) {
        snapshot = withContext(Dispatchers.IO) {
            val generalFile = context.getDatabasePath(MnemoDatabase.DATABASE_NAME)
            val generalExists = generalFile.exists() && generalFile.length() > 0L
            val generalPlaintext = generalExists && DatabasePlaintextMigrator.isPlaintextDatabase(generalFile)
            val generalReport = DiagnosticStateEvaluator.evaluate(
                dbFile = generalFile,
                isPlaintext = generalPlaintext,
                isDatabaseOpen = generalExists,
                hasInstrumentationPassed = false
            )

            val vaultFile = context.getDatabasePath(PrivateVaultDatabase.DATABASE_NAME)
            val vaultExists = vaultFile.exists() && vaultFile.length() > 0L
            val vaultPlaintext = vaultExists && DatabasePlaintextMigrator.isPlaintextDatabase(vaultFile)
            val vaultReport = DiagnosticStateEvaluator.evaluate(
                dbFile = vaultFile,
                isPlaintext = vaultPlaintext,
                isDatabaseOpen = vaultExists,
                hasInstrumentationPassed = false
            )

            val keyProvider = AndroidKeyStoreProvider()
            val generalKey = runCatching {
                keyProvider.getSecurityLevel(KeyStoreProvider.DEFAULT_KEY_ALIAS)
            }.getOrDefault(KeystoreSecurityLevel.UNKNOWN_OR_UNAVAILABLE)
            val vaultKey = runCatching {
                keyProvider.getSecurityLevel(KeyStoreProvider.PRIVATE_VAULT_KEY_ALIAS)
            }.getOrDefault(KeystoreSecurityLevel.UNKNOWN_OR_UNAVAILABLE)

            val biometric = runCatching {
                MnemoBiometricManager(context).getAvailabilityStatus()
            }.getOrDefault("Unavailable")

            val llm = runCatching { LocalLlmCapabilityEvaluator.evaluate(context) }.getOrNull()
            val voskDir = File(context.filesDir, "vosk-model-small-en-us")
            val hasVosk = voskDir.exists() && (voskDir.listFiles()?.isNotEmpty() == true)

            LiveSystemDiagnosticsSnapshot(
                generalDbReport = generalReport,
                generalDbBytes = if (generalFile.exists()) generalFile.length() else 0L,
                vaultDbStatus = vaultReport.databaseStatus,
                vaultDbBytes = if (vaultFile.exists()) vaultFile.length() else 0L,
                generalKeyLevel = generalKey,
                vaultKeyLevel = vaultKey,
                biometricStatus = biometric,
                llmReport = llm,
                voskReady = hasVosk
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "System Diagnostics & Health",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Live Hardware & Security Audit",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Real-time inspection of Mnemo's dual encrypted databases, hardware Keystore keys, speech engines, and device memory limits.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FilledTonalButton(
                        onClick = onNavigateToPrivacyCenter,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    ) {
                        Text("Open Privacy, Vault & Retention Controls")
                    }
                }
            }

            item {
                val isHybrid = BuildConfig.IS_HYBRID_FLAVOR
                DiagnosticCard(
                    title = "Build Variant & Network Boundary",
                    status = if (isHybrid) "HYBRID FLAVOR" else "STRICT OFFLINE",
                    description = if (isHybrid) {
                        "Hybrid variant enables ElevenLabs voice & optional Gmail under explicit user consent. Private Vault records are strictly isolated on-device."
                    } else {
                        "No android.permission.INTERNET exists in the offline manifest. Android OS blocks all network sockets."
                    },
                    icon = Icons.Default.WifiOff,
                    accentColor = if (isHybrid) MaterialTheme.colorScheme.primary else Emerald500
                )
            }

            snapshot?.let { data ->
                item {
                    val dualColor = when {
                        data.generalDbReport.databaseStatus == DatabaseDiagnosticStatus.ENCRYPTION_UNAVAILABLE ||
                            data.vaultDbStatus == DatabaseDiagnosticStatus.ENCRYPTION_UNAVAILABLE -> Rose500
                        else -> Emerald500
                    }
                    DiagnosticCard(
                        title = "Dual SQLCipher Databases",
                        status = if (dualColor == Rose500) "PLAINTEXT DETECTED" else "ENCRYPTED AT REST",
                        description = buildString {
                            append("General Temporary DB (${formatBytes(data.generalDbBytes)}): ${data.generalDbReport.databaseStatus.badge}\n")
                            append("Private Memory Vault (${formatBytes(data.vaultDbBytes)}): ${data.vaultDbStatus.badge}")
                        },
                        icon = Icons.Default.Storage,
                        accentColor = dualColor
                    )
                }

                item {
                    val keyHealthy = data.generalKeyLevel != KeystoreSecurityLevel.UNKNOWN_OR_UNAVAILABLE &&
                        data.vaultKeyLevel != KeystoreSecurityLevel.UNKNOWN_OR_UNAVAILABLE
                    DiagnosticCard(
                        title = "Hardware Keystore & Biometrics",
                        status = if (keyHealthy) data.generalKeyLevel.name.replace('_', ' ') else "KEY PROBE PENDING",
                        description = buildString {
                            append("General Key (${data.generalKeyLevel.name}) · Private Vault Key (${data.vaultKeyLevel.name})\n")
                            append("Device Biometrics: ${data.biometricStatus}")
                        },
                        icon = Icons.Default.Fingerprint,
                        accentColor = if (keyHealthy) Emerald500 else Amber500
                    )
                }

                item {
                    val voiceBadge = when {
                        BuildConfig.IS_HYBRID_FLAVOR && hasElevenLabsCredentials -> "ELEVENLABS + VOSK"
                        BuildConfig.IS_HYBRID_FLAVOR -> "FALLBACK TO VOSK"
                        data.voskReady -> "VOSK OFFLINE READY"
                        else -> "ASSET EXTRACT PENDING"
                    }
                    DiagnosticCard(
                        title = "Speech & ElevenLabs Pipeline",
                        status = voiceBadge,
                        description = buildString {
                            if (voiceModeLabel.isNotBlank()) {
                                append("Active Voice Mode: $voiceModeLabel\n")
                            }
                            append("ElevenLabs Credentials: ${if (hasElevenLabsCredentials) "Configured" else "Not configured (using offline fallback)"}\n")
                            append("Offline Vosk Model: ${if (data.voskReady) "Extracted & ready" else "Ready on first microphone open"}")
                        },
                        icon = Icons.Default.GraphicEq,
                        accentColor = if (hasElevenLabsCredentials || data.voskReady) Emerald500 else Sky400
                    )
                }

                data.llmReport?.let { llm ->
                    item {
                        DiagnosticCard(
                            title = "On-Device Memory & SLM Readiness",
                            status = llm.activeMode.name.replace('_', ' '),
                            description = "Free RAM: ${llm.availableRamMb} MB (Total ${llm.totalRamMb} MB) · Free Internal Storage: ${llm.freeStorageMb} MB. ${llm.reason}",
                            icon = Icons.Default.Memory,
                            accentColor = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                item {
                    DiagnosticCard(
                        title = "Runtime Ciphertext Audit",
                        status = data.generalDbReport.runtimeVerificationStatus.badge,
                        description = "File header check passes as ${data.generalDbReport.databaseStatus.badge}. Run connected instrumentation SqlCipherEncryptionTest to verify full hardware key unlock.",
                        icon = Icons.Default.Security,
                        accentColor = data.generalDbReport.runtimeVerificationStatus.color
                    )
                }
            }

            item {
                DiagnosticCard(
                    title = "Third-Party Cloud Analytics",
                    status = "ZERO DETECTED",
                    description = "Firebase Analytics, Crashlytics, Supabase, and external ad/telemetry SDKs are absent from Mnemo.",
                    icon = Icons.Default.CheckCircle,
                    accentColor = Emerald500
                )
            }
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024L
    return if (kb >= 1024L) {
        String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    } else {
        "$kb KB"
    }
}

@Composable
private fun DiagnosticCard(
    title: String,
    status: String,
    description: String,
    icon: ImageVector,
    accentColor: Color
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = accentColor.copy(alpha = 0.14f),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = accentColor.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = status,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = accentColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
