package com.mnemo.app.feature.memory

import androidx.fragment.app.FragmentActivity
import com.mnemo.core.model.privacy.PrivacyAction
import com.mnemo.core.model.security.BiometricAuthManager
import com.mnemo.core.model.vault.PrivateVaultRepository
import com.mnemo.core.security.MnemoBiometricManager
import com.mnemo.core.security.MnemoPrivacyShield
import com.mnemo.core.security.VaultLockManager

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mnemo.app.background.ingestion.MemoryIngestionPipeline
import com.mnemo.app.background.ingestion.SharedImportCoordinator
import com.mnemo.app.background.ingestion.WhatsAppArchiveManager
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.connector.CallLogConnector
import com.mnemo.core.model.connector.MediaConnector
import com.mnemo.core.model.connector.NotificationsConnector
import com.mnemo.core.model.repository.EmbeddingRepository
import com.mnemo.core.model.repository.MemoryRepository
import com.mnemo.intelligence.semantic.EmbeddingIndexManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class MemoriesViewModel(
    private val memoryRepository: MemoryRepository,
    private val embeddingIndexManager: EmbeddingIndexManager? = null,
    private val embeddingRepository: EmbeddingRepository? = null,
    private val memoryIngestionPipeline: MemoryIngestionPipeline? = null,
    private val whatsAppArchiveManager: WhatsAppArchiveManager? = null,
    private val sharedImportCoordinator: SharedImportCoordinator? = null,
    private val privateVaultRepository: PrivateVaultRepository? = null,
    private val vaultLockManager: VaultLockManager? = null,
    private val biometricAuthManager: BiometricAuthManager? = null,
    private val privacyShield: MnemoPrivacyShield = MnemoPrivacyShield(),
    private val notificationsConnector: NotificationsConnector? = null,
    private val callLogConnector: CallLogConnector? = null,
    private val mediaConnector: MediaConnector? = null,
    private val cloudArchiveBridge: com.mnemo.app.feature.cloud.CloudArchiveBridge? = null,
    private val appPreferencesManager: com.mnemo.app.feature.settings.AppPreferencesManager? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(MemoriesUiState())
    val uiState: StateFlow<MemoriesUiState> = _uiState.asStateFlow()

    init {
        loadMemories()
        observeCount()
        observePrivateVault()
        observeSharedImports()
        refreshArchives()
    }

    fun selectVaultTab(tab: MemoryVaultTab) {
        _uiState.update { it.copy(activeTab = tab) }
        if (tab == MemoryVaultTab.PRIVATE_VAULT) {
            if (appPreferencesManager?.state?.value?.isBiometricLockEnabled != true) {
                vaultLockManager?.unlock()
            }
            loadPrivateVaultRecords()
        } else {
            loadMemories()
        }
    }

    fun unlockPrivateVault(activity: FragmentActivity?) {
        val lockManager = vaultLockManager
        if (biometricAuthManager?.canAuthenticate() == true && activity != null) {
            viewModelScope.launch {
                val verified = if (biometricAuthManager is MnemoBiometricManager) {
                    biometricAuthManager.authenticateWithActivity(
                        activity = activity,
                        title = "Unlock Private Memory Vault",
                        subtitle = "Verify identity to read local-only confidential records"
                    )
                } else {
                    biometricAuthManager.authenticate(
                        title = "Unlock Private Memory Vault",
                        subtitle = "Verify identity to read local-only confidential records"
                    )
                }
                if (verified) {
                    lockManager?.unlock()
                    loadPrivateVaultRecords()
                } else {
                    _uiState.update {
                        it.copy(userNotification = "Biometric unlock cancelled or failed")
                    }
                }
            }
        } else {
            lockManager?.unlock()
            loadPrivateVaultRecords()
        }
    }

    fun lockPrivateVault() {
        vaultLockManager?.lock()
        _uiState.update { it.copy(isVaultLocked = true, privateVaultRecords = emptyList()) }
    }

    fun onSearchQueryChanged(newQuery: String) {
        _uiState.update { it.copy(searchQuery = newQuery) }
        if (_uiState.value.activeTab == MemoryVaultTab.PRIVATE_VAULT) {
            loadPrivateVaultRecords(newQuery)
        } else {
            loadMemories(newQuery, _uiState.value.selectedSourceFilter)
        }
    }

    fun onSourceFilterSelected(sourceType: DataSourceType?) {
        _uiState.update { it.copy(selectedSourceFilter = sourceType) }
        if (_uiState.value.activeTab == MemoryVaultTab.GENERAL_TEMPORARY) {
            loadMemories(_uiState.value.searchQuery, sourceType)
        }
    }

    fun loadPrivateVaultRecords(query: String = _uiState.value.searchQuery) {
        val repo = privateVaultRepository ?: return
        if (vaultLockManager?.state?.value?.isLocked == true) {
            _uiState.update { it.copy(isVaultLocked = true, privateVaultRecords = emptyList()) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                val trimmed = query.trim()
                val vaultRecords = repo.search(trimmed, limit = 150)

                val localMsgMemories = withContext(Dispatchers.IO) {
                    val storedMsgs = if (trimmed.isBlank()) {
                        memoryRepository.getBySource(DataSourceType.MESSAGE, limit = 150)
                    } else {
                        memoryRepository.search(trimmed, limit = 150).filter { it.sourceType == DataSourceType.MESSAGE }
                    }
                    val liveNotifs = runCatching {
                        if (notificationsConnector?.hasPermission() == true) {
                            if (trimmed.isBlank()) notificationsConnector.getRecentMessages(100)
                            else notificationsConnector.searchMessages(trimmed)
                        } else emptyList()
                    }.getOrDefault(emptyList())
                    (storedMsgs + liveNotifs)
                        .distinctBy { it.id }
                        .map { msg ->
                            com.mnemo.core.model.vault.PrivateVaultRecord(
                                id = msg.id,
                                sourceType = msg.sourceType,
                                title = msg.title,
                                content = msg.content,
                                personName = msg.personName,
                                sourceUri = msg.sourceUri,
                                sourcePackage = msg.metadata["package"] ?: msg.metadata["source_package"],
                                sensitivityLevel = com.mnemo.core.model.privacy.SensitivityLevel.GENERAL_PRIVATE,
                                contentHash = msg.metadata["content_hash"] ?: msg.id,
                                createdAt = msg.timestamp,
                                lastAccessedAt = msg.indexedAt,
                                updatedAt = msg.indexedAt,
                                metadata = msg.metadata + mapOf("local_only" to "true")
                            )
                        }
                }

                val merged = (vaultRecords + localMsgMemories)
                    .distinctBy { it.id }
                    .sortedByDescending { it.createdAt }
                    .take(200)

                _uiState.update {
                    it.copy(
                        privateVaultRecords = merged,
                        privateVaultCount = maxOf(it.privateVaultCount, merged.size),
                        isVaultLocked = false,
                        isLoading = false
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, userNotification = "Vault load failed: ${e.message}") }
            }
        }
    }

    fun loadMemories(
        query: String = _uiState.value.searchQuery,
        filter: DataSourceType? = _uiState.value.selectedSourceFilter
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                val trimmedQuery = query.trim()
                val repoResults = when {
                    trimmedQuery.isNotBlank() -> {
                        memoryRepository.search(trimmedQuery, limit = 80).let { found ->
                            if (filter != null) found.filter { it.sourceType == filter } else found
                        }
                    }
                    filter != null -> memoryRepository.getBySource(filter, limit = 80)
                    else -> memoryRepository.search("", limit = 80)
                }

                val hasLiveConnectors = notificationsConnector != null || callLogConnector != null || mediaConnector != null
                val results = if (!hasLiveConnectors) {
                    repoResults
                } else {
                    val liveConnectorResults = withContext(Dispatchers.IO) {
                        val collected = mutableListOf<MemoryItem>()
                        if (filter == null || filter == DataSourceType.MESSAGE) {
                            runCatching {
                                if (notificationsConnector?.hasPermission() == true) {
                                    collected += if (trimmedQuery.isNotBlank()) {
                                        notificationsConnector.searchMessages(trimmedQuery)
                                    } else {
                                        notificationsConnector.getRecentMessages(40)
                                    }
                                }
                            }
                        }
                        if (filter == DataSourceType.CALL_LOG) {
                            runCatching {
                                if (callLogConnector?.hasPermission() == true) {
                                    collected += if (trimmedQuery.isNotBlank()) {
                                        callLogConnector.getCallsForContact(trimmedQuery, 30)
                                    } else {
                                        callLogConnector.getRecentCalls(30)
                                    }
                                }
                            }
                        }
                        if (filter == DataSourceType.PHOTO_ALBUM) {
                            runCatching {
                                if (mediaConnector?.hasPermission() == true) {
                                    collected += mediaConnector.searchMedia(
                                        query = trimmedQuery,
                                        startTimeMs = null,
                                        endTimeMs = null,
                                        limit = 30
                                    )
                                }
                            }
                        }
                        collected
                    }
                    (repoResults + liveConnectorResults)
                        .distinctBy { it.id }
                        .sortedByDescending { it.timestamp }
                        .take(100)
                }
                _uiState.update { it.copy(memories = results, isLoading = false) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        userNotification = "Failed to load memories: ${e.message}"
                    )
                }
            }
        }
    }

    fun addMemory(
        title: String,
        content: String,
        sourceType: DataSourceType,
        approveForFutureCloud: Boolean = false
    ) {
        viewModelScope.launch {
            try {
                val resolvedTitle = title.ifBlank { "Memory Note" }
                val resolvedContent = content.ifBlank { title }
                val evaluation = privacyShield.evaluate(
                    text = resolvedContent,
                    title = resolvedTitle,
                    sourceType = sourceType,
                    isApprovedForCloud = approveForFutureCloud
                )
                if (evaluation.action == PrivacyAction.DISCARD_SECRET) {
                    _uiState.update {
                        it.copy(userNotification = privacyShield.buildSecretRedirectionMessage(evaluation.reasons))
                    }
                    return@launch
                }

                val item = MemoryItem(
                    id = "mem_${UUID.randomUUID().toString().take(8)}",
                    sourceType = sourceType,
                    title = resolvedTitle,
                    content = resolvedContent,
                    timestamp = System.currentTimeMillis(),
                    metadata = buildMap {
                        put("manual_entry", "true")
                        put("sensitivity_level", evaluation.sensitivityLevel.name)
                        if (approveForFutureCloud && evaluation.action == PrivacyAction.STORE_TEMPORARY_LOCAL) {
                            put("cloud_eligible", evaluation.allowCloudArchive.toString())
                            put("user_approved_for_cloud", "true")
                            put("sync_state", "PENDING_SYNC")
                        }
                    }
                )
                val tWall = System.currentTimeMillis()
                val tNanos = System.nanoTime()
                if (memoryIngestionPipeline != null) {
                    memoryIngestionPipeline.ingestItems(
                        items = listOf(item),
                        sourceType = sourceType,
                        action = "MANUAL_MEMORY_ADD"
                    )
                } else {
                    memoryRepository.insert(item)
                    try {
                        embeddingIndexManager?.indexMemory(item)
                    } catch (_: Exception) {}
                    com.mnemo.core.model.telemetry.MnemoTelemetry.record(
                        operationName = "LOCAL_MEMORY_SAVE",
                        eventType = com.mnemo.core.model.telemetry.TelemetryEventType.LOCAL_OPERATION,
                        startedAtWallMs = tWall,
                        startedNanos = tNanos,
                        success = true
                    )
                }
                val destination = if (evaluation.action == PrivacyAction.STORE_PRIVATE_VAULT) {
                    "Private Memory Vault"
                } else {
                    "Temporary General Memory"
                }
                _uiState.update {
                    it.copy(userNotification = "Saved \"${item.title}\" to $destination")
                }
                loadMemories()
                loadPrivateVaultRecords()
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(userNotification = "Error adding memory: ${e.message}")
                }
            }
        }
    }

    fun deletePrivateVaultRecord(id: String) {
        val repo = privateVaultRepository ?: return
        viewModelScope.launch {
            try {
                repo.deleteById(id)
                _uiState.update { it.copy(userNotification = "Private Vault record removed") }
                loadPrivateVaultRecords()
            } catch (e: Exception) {
                _uiState.update { it.copy(userNotification = "Failed to delete vault record: ${e.message}") }
            }
        }
    }

    fun toggleCloudApproval(item: MemoryItem, approved: Boolean) {
        viewModelScope.launch {
            try {
                if (approved && item.sourceType != DataSourceType.FILE) {
                    _uiState.update {
                        it.copy(userNotification = "Messages, contacts, calls, emails, and photos stay strictly on-device (cloud push restricted).")
                    }
                    return@launch
                }
                val eval = privacyShield.evaluate(
                    text = item.content,
                    title = item.title,
                    sourceType = item.sourceType,
                    sourcePackage = item.metadata["package"] ?: item.metadata["source_package"],
                    isApprovedForCloud = approved
                )
                if (approved && eval.action != PrivacyAction.STORE_TEMPORARY_LOCAL) {
                    _uiState.update {
                        it.copy(userNotification = "Restricted or confidential items cannot be approved for future cloud archiving.")
                    }
                    return@launch
                }
                val tWall = System.currentTimeMillis()
                val tNanos = System.nanoTime()
                val updatedMeta = item.metadata.toMutableMap().apply {
                    put("sensitivity_level", eval.sensitivityLevel.name)
                    put("cloud_eligible", eval.allowCloudArchive.toString())
                    put("user_approved_for_cloud", approved.toString())
                    put("sync_state", if (approved) "PENDING_SYNC" else "NOT_APPROVED")
                }
                val updated = item.copy(metadata = updatedMeta)
                memoryRepository.insert(updated)
                if (!approved) {
                    runCatching { cloudArchiveBridge?.onRecordPrivacyRestricted(item.id) }
                }
                com.mnemo.core.model.telemetry.MnemoTelemetry.record(
                    operationName = "MEMORY_UPDATE",
                    eventType = com.mnemo.core.model.telemetry.TelemetryEventType.LOCAL_OPERATION,
                    startedAtWallMs = tWall,
                    startedNanos = tNanos,
                    success = true
                )
                _uiState.update {
                    it.copy(
                        userNotification = if (approved) {
                            "Approved for Cloudflare encrypted archive"
                        } else {
                            "Marked local-only (not approved for cloud)"
                        }
                    )
                }
                loadMemories()
            } catch (e: Exception) {
                _uiState.update { it.copy(userNotification = "Could not update approval: ${e.message}") }
            }
        }
    }

    fun deleteMemory(id: String) {
        viewModelScope.launch {
            val tWall = System.currentTimeMillis()
            val tNanos = System.nanoTime()
            try {
                memoryRepository.deleteById(id)
                runCatching { cloudArchiveBridge?.onRecordPrivacyRestricted(id) }
                try {
                    embeddingRepository?.deleteByMemoryId(id)
                } catch (_: Exception) {}
                com.mnemo.core.model.telemetry.MnemoTelemetry.record(
                    operationName = "MEMORY_DELETE",
                    eventType = com.mnemo.core.model.telemetry.TelemetryEventType.LOCAL_OPERATION,
                    startedAtWallMs = tWall,
                    startedNanos = tNanos,
                    success = true
                )
                _uiState.update {
                    it.copy(userNotification = "Memory item deleted")
                }
                loadMemories()
                refreshArchives()
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(userNotification = "Failed to delete: ${e.message}")
                }
            }
        }
    }

    fun importSafDocument(uri: Uri) {
        val pipeline = memoryIngestionPipeline ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                val item = withContext(Dispatchers.IO) { pipeline.ingestDocumentUri(uri) }
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        userNotification = if (item != null) {
                            "Indexed \"${item.title}\" into encrypted storage"
                        } else {
                            "Could not read selected file"
                        }
                    )
                }
                loadMemories()
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isLoading = false, userNotification = "File import failed: ${e.message}")
                }
            }
        }
    }

    fun importSafFolder(treeUri: Uri) {
        val pipeline = memoryIngestionPipeline ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                val items = withContext(Dispatchers.IO) { pipeline.ingestFolderUri(treeUri) }
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        userNotification = "Indexed ${items.size} supported document(s) from folder"
                    )
                }
                loadMemories()
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isLoading = false, userNotification = "Folder import failed: ${e.message}")
                }
            }
        }
    }

    fun previewWhatsAppUri(uri: Uri) {
        val manager = whatsAppArchiveManager ?: return
        viewModelScope.launch {
            try {
                val preview = withContext(Dispatchers.IO) { manager.parsePreviewFromUri(uri) }
                if (preview == null) {
                    _uiState.update { it.copy(userNotification = "Unable to read exported chat text file") }
                } else {
                    _uiState.update {
                        it.copy(
                            pendingWhatsAppPreview = preview,
                            pendingWhatsAppUriString = uri.toString()
                        )
                    }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(userNotification = "Failed to parse chat: ${e.message}") }
            }
        }
    }

    fun confirmPendingWhatsAppImport() {
        val preview = _uiState.value.pendingWhatsAppPreview ?: return
        val uriString = _uiState.value.pendingWhatsAppUriString
        val manager = whatsAppArchiveManager ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(pendingWhatsAppPreview = null, isLoading = true) }
            try {
                val summary = withContext(Dispatchers.IO) {
                    manager.importPreview(preview, uriString)
                }
                sharedImportCoordinator?.clear()
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        userNotification = "Imported ${summary.insertedChunks} chunks (${summary.skippedDuplicates} duplicates skipped)"
                    )
                }
                loadMemories()
                refreshArchives()
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isLoading = false, userNotification = "Chat import error: ${e.message}")
                }
            }
        }
    }

    fun dismissWhatsAppPreview() {
        sharedImportCoordinator?.clear()
        _uiState.update { it.copy(pendingWhatsAppPreview = null) }
    }

    fun deleteWhatsAppArchive(archiveId: String) {
        val manager = whatsAppArchiveManager ?: return
        viewModelScope.launch {
            val count = withContext(Dispatchers.IO) { manager.deleteArchive(archiveId) }
            _uiState.update { it.copy(userNotification = "Deleted archive ($count chunk(s) removed)") }
            loadMemories()
            refreshArchives()
        }
    }

    fun refreshArchives() {
        val manager = whatsAppArchiveManager ?: return
        viewModelScope.launch {
            try {
                val list = withContext(Dispatchers.IO) { manager.listImportedArchives() }
                _uiState.update { it.copy(importedArchives = list) }
            } catch (_: Exception) {}
        }
    }

    fun seedDemoData() {
        viewModelScope.launch {
            try {
                val demoItems = listOf(
                    MemoryItem(
                        id = "demo_01",
                        sourceType = DataSourceType.CONTACT,
                        title = "Rahul Sharma (Sample Data)",
                        content = "Phone: +91 9876543210. Senior Android Platform Architect.",
                        personName = "Rahul Sharma",
                        sourceUri = "content://contacts/demo/1"
                    ),
                    MemoryItem(
                        id = "demo_02",
                        sourceType = DataSourceType.CALENDAR,
                        title = "Mnemo Architecture Sync (Sample Data)",
                        content = "Review offline retrieval pipeline, local SQLite encryption, and Keystore envelopes with team.",
                        sourceUri = "content://calendar/events/demo/2"
                    ),
                    MemoryItem(
                        id = "demo_03",
                        sourceType = DataSourceType.MESSAGE,
                        title = "Team Standup Notes (Sample Data)",
                        content = "Discussed Mnemo Light Theme redesign and offline retrieval latency targets for Friday sprint.",
                        sourceUri = "content://sms/demo/3"
                    )
                )
                memoryRepository.insertAll(demoItems)
                try {
                    embeddingIndexManager?.indexBatch(demoItems)
                } catch (_: Exception) {}
                _uiState.update {
                    it.copy(userNotification = "Seeded 3 sample data memories (clearly tagged as Demo Data)")
                }
                loadMemories()
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(userNotification = "Error seeding demo data: ${e.message}")
                }
            }
        }
    }

    fun clearNotification() {
        _uiState.update { it.copy(userNotification = null) }
    }

    private fun observeCount() {
        viewModelScope.launch {
            try {
                memoryRepository.observeCount().collect { count ->
                    _uiState.update { it.copy(totalCount = count) }
                }
            } catch (_: Exception) {}
        }
    }

    private fun observePrivateVault() {
        privateVaultRepository?.let { repo ->
            viewModelScope.launch {
                try {
                    repo.observeCount().collect { count ->
                        _uiState.update { it.copy(privateVaultCount = count) }
                    }
                } catch (_: Exception) {}
            }
        }
        vaultLockManager?.let { manager ->
            viewModelScope.launch {
                manager.state.collect { lockState ->
                    _uiState.update { it.copy(isVaultLocked = lockState.isLocked) }
                    if (!lockState.isLocked && _uiState.value.activeTab == MemoryVaultTab.PRIVATE_VAULT) {
                        loadPrivateVaultRecords()
                    } else if (lockState.isLocked) {
                        _uiState.update { it.copy(privateVaultRecords = emptyList()) }
                    }
                }
            }
        }
    }

    private fun observeSharedImports() {
        val coordinator = sharedImportCoordinator ?: return
        val manager = whatsAppArchiveManager ?: return
        viewModelScope.launch {
            coordinator.pendingRequest.collect { request ->
                if (request == null) return@collect
                val preview = withContext(Dispatchers.IO) {
                    when {
                        request.uri != null -> manager.parsePreviewFromUri(request.uri, request.titleHint)
                        !request.rawText.isNullOrBlank() -> manager.parsePreviewFromText(request.rawText, request.titleHint)
                        else -> null
                    }
                }
                if (preview != null) {
                    _uiState.update {
                        it.copy(
                            pendingWhatsAppPreview = preview,
                            pendingWhatsAppUriString = request.uri?.toString() ?: "whatsapp://shared"
                        )
                    }
                }
            }
        }
    }
}
