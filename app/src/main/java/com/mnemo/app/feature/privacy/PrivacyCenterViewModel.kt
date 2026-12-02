package com.mnemo.app.feature.privacy

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mnemo.app.background.workers.CloudSyncScheduler
import com.mnemo.app.feature.cloud.CloudAccountStatus
import com.mnemo.app.feature.cloud.CloudArchiveBridge
import com.mnemo.app.feature.settings.AppPreferencesManager
import com.mnemo.core.model.cloud.ArchiveMetadataRecord
import com.mnemo.core.model.cloud.CloudStorageUsage
import com.mnemo.app.feature.voice.provider.CloudVoiceActivityRecord
import com.mnemo.app.feature.voice.provider.VoiceConsentManager
import com.mnemo.app.feature.voice.provider.VoiceMode
import com.mnemo.app.ui.diagnostics.DiagnosticReport
import com.mnemo.app.ui.diagnostics.DiagnosticStateEvaluator
import com.mnemo.core.database.MnemoDatabase
import com.mnemo.core.database.metrics.DatabaseStorageMetrics
import com.mnemo.core.database.metrics.StorageMetricsSnapshot
import com.mnemo.core.database.migration.DatabasePlaintextMigrator
import com.mnemo.core.database.repository.RoomMemoryRepository
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.cloud.CloudProviderStatus
import com.mnemo.core.model.cloud.FutureCloudArchiveRepository
import com.mnemo.core.model.repository.EmbeddingRepository
import com.mnemo.core.model.repository.MemoryRepository
import com.mnemo.core.model.security.AuditLogger
import com.mnemo.core.model.security.AuditRecord
import com.mnemo.core.model.security.BiometricAuthManager
import com.mnemo.core.model.security.KeyStoreProvider
import com.mnemo.core.model.security.SecureEraser
import com.mnemo.core.model.vault.PrivateVaultRepository
import com.mnemo.core.security.MnemoBiometricManager
import com.mnemo.core.security.VaultLockManager
import com.mnemo.intelligence.semantic.LocalLlmCapabilityEvaluator
import com.mnemo.intelligence.semantic.LocalLlmDeviceReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PrivacyDashboardUiState(
    val diagnosticReport: DiagnosticReport? = null,
    val llmDeviceReport: LocalLlmDeviceReport? = null,
    val storageMetrics: StorageMetricsSnapshot? = null,
    val biometricStatus: String = "Checking...",
    val isBiometricLockEnabled: Boolean = false,
    val isVaultLocked: Boolean = true,
    val vaultAutoLockTimeoutMs: Long = 300_000L,
    val flagSecureEnabled: Boolean = true,
    val dataRetentionDays: Int = 7,
    val futureCloudSyncIntervalHours: Int = 24,
    val futureCloudStatusText: String = CloudProviderStatus.DEFAULT_STATUS_MESSAGE,
    val excludedNotificationPackages: Set<String> = emptySet(),
    val indexedCount: Int = 0,
    val privateVaultCount: Int = 0,
    val embeddingCount: Int = 0,
    val auditRecords: List<AuditRecord> = emptyList(),
    val cloudVoiceRecords: List<CloudVoiceActivityRecord> = emptyList(),
    val hasCloudTtsConsent: Boolean = false,
    val hasCloudSttConsent: Boolean = false,
    val hasConvAiConsent: Boolean = false,
    val cloudAccountStatus: CloudAccountStatus = CloudAccountStatus(),
    val cloudStorageUsage: CloudStorageUsage = CloudStorageUsage(),
    val archivedRecords: List<ArchiveMetadataRecord> = emptyList(),
    val isCloudArchivingEnabled: Boolean = false,
    val cloudWifiOnly: Boolean = true,
    val isCloudObservabilityEnabled: Boolean = false,
    val isStorageOptimizationPruneEnabled: Boolean = false,
    val waitingRetentionCount: Int = 0,
    val isCloudSyncInProgress: Boolean = false,
    val lastCloudSyncMessage: String = "",
    val cloudWorkerUrl: String = "",
    val cloudWebClientId: String = "",
    val decryptedArchivePreview: Pair<String, String>? = null,
    val userBanner: String? = null
)

class PrivacyCenterViewModel(
    private val context: Context,
    private val memoryRepository: MemoryRepository,
    private val embeddingRepository: EmbeddingRepository,
    private val auditLogger: AuditLogger,
    private val biometricAuthManager: BiometricAuthManager,
    private val keyStoreProvider: KeyStoreProvider,
    private val secureEraser: SecureEraser,
    private val voiceConsentManager: VoiceConsentManager,
    private val appPreferencesManager: AppPreferencesManager,
    private val privateVaultRepository: PrivateVaultRepository? = null,
    private val vaultLockManager: VaultLockManager? = null,
    private val futureCloudArchiveRepository: FutureCloudArchiveRepository? = null,
    private val cloudArchiveBridge: CloudArchiveBridge? = null,
    private val cloudSyncScheduler: CloudSyncScheduler? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(PrivacyDashboardUiState())
    val uiState: StateFlow<PrivacyDashboardUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            appPreferencesManager.state.collect { prefs ->
                _uiState.update {
                    it.copy(
                        isBiometricLockEnabled = prefs.isBiometricLockEnabled,
                        dataRetentionDays = prefs.dataRetentionDays,
                        futureCloudSyncIntervalHours = prefs.futureCloudSyncIntervalHours,
                        vaultAutoLockTimeoutMs = prefs.vaultAutoLockTimeoutMs,
                        flagSecureEnabled = prefs.flagSecureEnabled,
                        excludedNotificationPackages = prefs.excludedNotificationPackages,
                        isCloudArchivingEnabled = prefs.isCloudArchivingEnabled,
                        cloudWifiOnly = prefs.cloudWifiOnly,
                        isCloudObservabilityEnabled = prefs.isCloudObservabilityEnabled,
                        isStorageOptimizationPruneEnabled = prefs.isStorageOptimizationPruneEnabled,
                        lastCloudSyncMessage = prefs.lastCloudSyncMessage,
                        cloudWorkerUrl = cloudArchiveBridge?.getWorkerBaseUrl() ?: prefs.cloudWorkerUrl,
                        cloudWebClientId = prefs.cloudWebClientId
                    )
                }
            }
        }
        cloudArchiveBridge?.let { bridge ->
            viewModelScope.launch {
                bridge.accountStatus.collect { acct ->
                    _uiState.update {
                        it.copy(
                            cloudAccountStatus = acct,
                            cloudWorkerUrl = acct.workerUrl,
                            cloudWebClientId = acct.webClientId
                        )
                    }
                }
            }
        }
        vaultLockManager?.let { manager ->
            viewModelScope.launch {
                manager.state.collect { lockState ->
                    _uiState.update { it.copy(isVaultLocked = lockState.isLocked) }
                }
            }
        }
        viewModelScope.launch {
            voiceConsentManager.state.collect { voice ->
                _uiState.update {
                    it.copy(
                        hasCloudTtsConsent = voice.hasCloudTtsConsent,
                        hasCloudSttConsent = voice.hasCloudSttConsent,
                        hasConvAiConsent = voice.hasConvAiConsent
                    )
                }
            }
        }
        viewModelScope.launch {
            voiceConsentManager.cloudActivityLog.collect { records ->
                _uiState.update { it.copy(cloudVoiceRecords = records) }
            }
        }
        refreshPrivacyMetrics()
    }

    fun refreshPrivacyMetrics() {
        viewModelScope.launch {
            try {
                val dbFile = context.getDatabasePath(MnemoDatabase.DATABASE_NAME)
                val exists = dbFile.exists() && dbFile.length() > 0
                val isPlaintext = exists && DatabasePlaintextMigrator.isPlaintextDatabase(dbFile)
                val report = DiagnosticStateEvaluator.evaluate(
                    dbFile = dbFile,
                    isPlaintext = isPlaintext,
                    isDatabaseOpen = exists,
                    hasInstrumentationPassed = true
                )
                val llmReport = LocalLlmCapabilityEvaluator.evaluate(context)
                val count = withContext(Dispatchers.IO) { memoryRepository.count() }
                val vaultCount = withContext(Dispatchers.IO) { privateVaultRepository?.count() ?: 0 }
                val embCount = withContext(Dispatchers.IO) { embeddingRepository.count() }
                val approvedCloudCount = withContext(Dispatchers.IO) {
                    (memoryRepository as? RoomMemoryRepository)?.countCloudApproved() ?: 0
                }
                val waitingRetCount = withContext(Dispatchers.IO) {
                    (memoryRepository as? RoomMemoryRepository)?.countWaitingRetention() ?: 0
                }
                val cloudUsage = withContext(Dispatchers.IO) {
                    cloudArchiveBridge?.getStorageUsage() ?: CloudStorageUsage()
                }
                val archived = withContext(Dispatchers.IO) {
                    cloudArchiveBridge?.getArchivedRecords(limit = 50) ?: emptyList()
                }
                val storageSnapshot = withContext(Dispatchers.IO) {
                    DatabaseStorageMetrics.collectDiskBytes(
                        context = context,
                        generalMemoryCount = count,
                        privateVaultCount = vaultCount,
                        embeddingRowCount = embCount,
                        cloudEligibleApprovedCount = approvedCloudCount,
                        archivedCloudBytes = cloudUsage.usedBytes,
                        reclaimedLocalBytes = cloudUsage.reclaimedLocalBytes,
                        archivedCloudCount = cloudUsage.archivedCount,
                        pendingCloudUploadCount = maxOf(cloudUsage.pendingCount, approvedCloudCount)
                    )
                }
                val logs = withContext(Dispatchers.IO) { auditLogger.getRecentAuditRecords(limit = 40) }
                val bioStatus = biometricAuthManager.getAvailabilityStatus()
                val cloudStatus = futureCloudArchiveRepository?.getProviderStatus()?.displayStatus
                    ?: CloudProviderStatus.DEFAULT_STATUS_MESSAGE

                _uiState.update {
                    it.copy(
                        diagnosticReport = report,
                        llmDeviceReport = llmReport,
                        storageMetrics = storageSnapshot,
                        biometricStatus = bioStatus,
                        indexedCount = count,
                        privateVaultCount = vaultCount,
                        embeddingCount = embCount,
                        waitingRetentionCount = waitingRetCount,
                        futureCloudStatusText = cloudStatus,
                        cloudStorageUsage = cloudUsage,
                        archivedRecords = archived,
                        auditRecords = logs
                    )
                }
            } catch (_: Exception) {}
        }
    }

    fun toggleBiometricLock(enabled: Boolean, activity: FragmentActivity?) {
        if (!enabled) {
            appPreferencesManager.setBiometricLockEnabled(false)
            vaultLockManager?.unlock()
            _uiState.update { it.copy(userBanner = "Biometric vault lock disabled") }
            return
        }
        viewModelScope.launch {
            val verified = if (activity != null && biometricAuthManager is MnemoBiometricManager) {
                biometricAuthManager.authenticateWithActivity(
                    activity = activity,
                    title = "Enable Vault Lock",
                    subtitle = "Confirm identity to lock Mnemo Private Vault with biometrics"
                )
            } else {
                biometricAuthManager.authenticate("Enable Vault Lock", "Verify identity")
            }
            if (verified) {
                appPreferencesManager.setBiometricLockEnabled(true)
                vaultLockManager?.lock()
                _uiState.update { it.copy(userBanner = "Biometric Private Vault lock enabled") }
            } else {
                _uiState.update { it.copy(userBanner = "Biometric verification cancelled or unavailable") }
            }
        }
    }

    fun setRetentionDays(days: Int) {
        appPreferencesManager.setDataRetentionDays(days)
        val effective = appPreferencesManager.state.value.dataRetentionDays
        if (effective == CloudStorageUsage.RETENTION_NEVER_DAYS) {
            cloudSyncScheduler?.cancelAll()
            _uiState.update { it.copy(userBanner = "Cloud archival set to Never archive; all data stays local") }
        } else {
            _uiState.update { it.copy(userBanner = "Minimum local retention set to $effective days") }
        }
        refreshPrivacyMetrics()
    }

    fun toggleCloudObservability(enabled: Boolean) {
        appPreferencesManager.setCloudObservabilityEnabled(enabled)
        _uiState.update {
            it.copy(
                userBanner = if (enabled) {
                    "Aggregate zero-PII cloud observability enabled"
                } else {
                    "Telemetry locked strictly local on-device"
                }
            )
        }
    }

    fun toggleStorageOptimizationPrune(enabled: Boolean) {
        appPreferencesManager.setStorageOptimizationPruneEnabled(enabled)
        _uiState.update {
            it.copy(
                userBanner = if (enabled) {
                    "Local cleanup after read-back verified archive enabled"
                } else {
                    "Local copies will be retained even after cloud archival"
                }
            )
        }
    }

    fun setFutureCloudSyncIntervalHours(hours: Int) {
        appPreferencesManager.setFutureCloudSyncIntervalHours(hours)
        val prefs = appPreferencesManager.state.value
        cloudSyncScheduler?.schedulePeriodic(
            enabled = prefs.isCloudArchivingEnabled,
            intervalHours = hours,
            wifiOnly = prefs.cloudWifiOnly
        )
        _uiState.update { it.copy(userBanner = "Cloud sync interval set to ${hours}h") }
    }

    fun toggleCloudArchiving(enabled: Boolean) {
        val bridge = cloudArchiveBridge
        if (enabled && bridge?.isAvailableInBuild() != true) {
            _uiState.update {
                it.copy(userBanner = "Cloudflare archive requires Hybrid build and Google authentication.")
            }
            return
        }
        appPreferencesManager.setCloudArchivingEnabled(enabled)
        val prefs = appPreferencesManager.state.value
        cloudSyncScheduler?.schedulePeriodic(
            enabled = enabled,
            intervalHours = prefs.futureCloudSyncIntervalHours,
            wifiOnly = prefs.cloudWifiOnly
        )
        refreshPrivacyMetrics()
        _uiState.update {
            it.copy(
                userBanner = if (enabled) {
                    "Cloudflare encrypted archive enabled (Every ${prefs.futureCloudSyncIntervalHours}h)"
                } else {
                    "Cloudflare archive paused; existing data kept local"
                }
            )
        }
    }

    fun toggleCloudWifiOnly(wifiOnly: Boolean) {
        appPreferencesManager.setCloudWifiOnly(wifiOnly)
        val prefs = appPreferencesManager.state.value
        cloudSyncScheduler?.schedulePeriodic(
            enabled = prefs.isCloudArchivingEnabled,
            intervalHours = prefs.futureCloudSyncIntervalHours,
            wifiOnly = wifiOnly
        )
        _uiState.update {
            it.copy(userBanner = if (wifiOnly) "Cloud sync restricted to Wi-Fi / unmetered" else "Cloud sync allowed on any network")
        }
    }

    fun updateCloudEndpointConfig(workerUrl: String, webClientId: String) {
        cloudArchiveBridge?.setWorkerBaseUrl(workerUrl)
        cloudArchiveBridge?.setWebClientId(webClientId)
        refreshPrivacyMetrics()
        _uiState.update { it.copy(userBanner = "Cloudflare Worker endpoint settings saved") }
    }

    fun buildCloudGoogleSignInIntent(activity: Activity): Intent? =
        cloudArchiveBridge?.buildGoogleSignInIntent(activity)

    fun handleCloudGoogleSignInResult(data: Intent?) {
        val bridge = cloudArchiveBridge ?: return
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { bridge.handleGoogleSignInResult(data) }
            refreshPrivacyMetrics()
            _uiState.update {
                it.copy(
                    userBanner = if (ok) {
                        "Connected Google identity for isolated Cloudflare D1 archive"
                    } else {
                        bridge.accountStatus.value.statusDetail
                    }
                )
            }
        }
    }

    fun disconnectCloudAccount() {
        val bridge = cloudArchiveBridge ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { bridge.disconnectAccount() }
            cloudSyncScheduler?.cancelAll()
            refreshPrivacyMetrics()
            _uiState.update { it.copy(userBanner = "Disconnected Cloudflare account; local Vault untouched") }
        }
    }

    fun syncCloudNow() {
        val bridge = cloudArchiveBridge ?: return
        if (!bridge.isAvailableInBuild()) {
            _uiState.update { it.copy(userBanner = "Offline build never transmits data to the cloud.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isCloudSyncInProgress = true) }
            val result = withContext(Dispatchers.IO) {
                bridge.syncAndApplyRetention()
            }
            refreshPrivacyMetrics()
            _uiState.update {
                it.copy(
                    isCloudSyncInProgress = false,
                    userBanner = result.message
                )
            }
        }
    }

    fun retrieveAndDecryptArchivedRecord(memoryId: String) {
        val bridge = cloudArchiveBridge ?: return
        viewModelScope.launch {
            val item = withContext(Dispatchers.IO) { bridge.retrieveArchivedRecord(memoryId) }
            if (item != null) {
                _uiState.update {
                    it.copy(decryptedArchivePreview = item.title to item.content)
                }
            } else {
                _uiState.update {
                    it.copy(userBanner = "Unable to fetch or decrypt archive (requires internet + active Google session)")
                }
            }
        }
    }

    fun clearDecryptedArchivePreview() {
        _uiState.update { it.copy(decryptedArchivePreview = null) }
    }

    fun deleteArchivedRecord(memoryId: String) {
        val bridge = cloudArchiveBridge ?: return
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) { bridge.deleteArchivedRecord(memoryId) }
            refreshPrivacyMetrics()
            _uiState.update {
                it.copy(
                    userBanner = if (deleted) {
                        "Deleted encrypted payload from Cloudflare D1"
                    } else {
                        "Could not delete remote archive right now"
                    }
                )
            }
        }
    }

    fun setVaultAutoLockTimeout(timeoutMs: Long) {
        appPreferencesManager.setVaultAutoLockTimeoutMs(timeoutMs)
        vaultLockManager?.setAutoLockTimeout(timeoutMs)
        _uiState.update { it.copy(userBanner = "Private Vault auto-lock timeout updated") }
    }

    fun lockVaultNow() {
        vaultLockManager?.lock()
        _uiState.update { it.copy(isVaultLocked = true, userBanner = "Private Memory Vault locked") }
    }

    fun toggleFlagSecure(enabled: Boolean) {
        appPreferencesManager.setFlagSecureEnabled(enabled)
        _uiState.update {
            it.copy(userBanner = if (enabled) "Screen capture shield (FLAG_SECURE) enabled" else "Screen capture shield disabled")
        }
    }

    fun toggleExcludedPackage(pkg: String, excluded: Boolean) {
        appPreferencesManager.toggleExcludedNotificationPackage(pkg, excluded)
        _uiState.update { it.copy(userBanner = if (excluded) "Excluded $pkg from indexing" else "Re-enabled $pkg") }
    }

    fun clearCacheNow() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                context.cacheDir?.listFiles()?.forEach { file -> file.deleteRecursively() }
            }
            refreshPrivacyMetrics()
            _uiState.update { it.copy(userBanner = "Temporary cache cleared safely") }
        }
    }

    fun pruneExpiredMemoriesNow() {
        val days = _uiState.value.dataRetentionDays
        viewModelScope.launch {
            val cutoff = System.currentTimeMillis() - days.toLong() * 24L * 60L * 60L * 1000L
            val removed = withContext(Dispatchers.IO) { memoryRepository.deleteOlderThan(cutoff) }
            auditLogger.logAccess(DataSourceType.FILE, "RETENTION_PRUNE", "Pruned $removed items older than $days days")
            refreshPrivacyMetrics()
            _uiState.update { it.copy(userBanner = "Pruned $removed temporary item(s) older than $days days") }
        }
    }

    fun deleteSourceData(sourceType: DataSourceType) {
        viewModelScope.launch {
            val removed = withContext(Dispatchers.IO) {
                memoryRepository.deleteBySource(sourceType) +
                    (privateVaultRepository?.deleteBySource(sourceType) ?: 0)
            }
            auditLogger.logAccess(sourceType, "DELETE_SOURCE", "Removed $removed items for ${sourceType.name}")
            refreshPrivacyMetrics()
            _uiState.update { it.copy(userBanner = "Removed $removed item(s) from ${sourceType.name}") }
        }
    }

    fun revokeCloudVoiceConsent() {
        voiceConsentManager.setCloudTtsConsent(false)
        voiceConsentManager.setCloudSttConsent(false)
        voiceConsentManager.setConvAiConsent(false)
        voiceConsentManager.setVoiceMode(VoiceMode.PRIVATE_OFFLINE)
        voiceConsentManager.clearCloudActivityLog()
        _uiState.update { it.copy(userBanner = "Cloud voice consent revoked and switched to Private Offline") }
    }

    fun wipeAllEncryptedMemory() {
        viewModelScope.launch {
            val success = withContext(Dispatchers.IO) { secureEraser.secureWipeAll() }
            if (success) {
                appPreferencesManager.resetPreferencesOnWipe()
                vaultLockManager?.lock()
                refreshPrivacyMetrics()
                _uiState.update { it.copy(userBanner = "All encrypted general + vault memory, embeddings, and keys erased") }
            } else {
                _uiState.update { it.copy(userBanner = "Wipe already in progress or blocked") }
            }
        }
    }

    fun clearBanner() {
        _uiState.update { it.copy(userBanner = null) }
    }
}
