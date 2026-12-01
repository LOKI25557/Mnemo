package com.mnemo.app.feature.privacy

import android.content.Context
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mnemo.app.feature.settings.AppPreferencesManager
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
    private val futureCloudArchiveRepository: FutureCloudArchiveRepository? = null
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
                        excludedNotificationPackages = prefs.excludedNotificationPackages
                    )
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
                val storageSnapshot = withContext(Dispatchers.IO) {
                    DatabaseStorageMetrics.collectDiskBytes(
                        context = context,
                        generalMemoryCount = count,
                        privateVaultCount = vaultCount,
                        embeddingRowCount = embCount,
                        cloudEligibleApprovedCount = approvedCloudCount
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
                        futureCloudStatusText = cloudStatus,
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
        _uiState.update { it.copy(userBanner = "Temporary memory retention set to $days days") }
    }

    fun setFutureCloudSyncIntervalHours(hours: Int) {
        appPreferencesManager.setFutureCloudSyncIntervalHours(hours)
        _uiState.update { it.copy(userBanner = "Future cloud sync interval saved ($hours h, disabled locally)") }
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
