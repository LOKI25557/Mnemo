package com.mnemo.app.feature.memory

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mnemo.app.background.ingestion.MemoryIngestionPipeline
import com.mnemo.app.background.ingestion.SharedImportCoordinator
import com.mnemo.app.background.ingestion.WhatsAppArchiveManager
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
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
    private val sharedImportCoordinator: SharedImportCoordinator? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(MemoriesUiState())
    val uiState: StateFlow<MemoriesUiState> = _uiState.asStateFlow()

    init {
        loadMemories()
        observeCount()
        observeSharedImports()
        refreshArchives()
    }

    fun onSearchQueryChanged(newQuery: String) {
        _uiState.update { it.copy(searchQuery = newQuery) }
        loadMemories(newQuery, _uiState.value.selectedSourceFilter)
    }

    fun onSourceFilterSelected(sourceType: DataSourceType?) {
        _uiState.update { it.copy(selectedSourceFilter = sourceType) }
        loadMemories(_uiState.value.searchQuery, sourceType)
    }

    fun loadMemories(
        query: String = _uiState.value.searchQuery,
        filter: DataSourceType? = _uiState.value.selectedSourceFilter
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                val results = when {
                    query.isNotBlank() -> {
                        memoryRepository.search(query.trim(), limit = 80).let { found ->
                            if (filter != null) found.filter { it.sourceType == filter } else found
                        }
                    }
                    filter != null -> memoryRepository.getBySource(filter, limit = 80)
                    else -> memoryRepository.search("", limit = 80)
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

    fun addMemory(title: String, content: String, sourceType: DataSourceType) {
        viewModelScope.launch {
            try {
                val item = MemoryItem(
                    id = "mem_${UUID.randomUUID().toString().take(8)}",
                    sourceType = sourceType,
                    title = title.ifBlank { "Memory Note" },
                    content = content.ifBlank { title },
                    timestamp = System.currentTimeMillis()
                )
                memoryRepository.insert(item)
                try {
                    embeddingIndexManager?.indexMemory(item)
                } catch (_: Exception) {}
                _uiState.update {
                    it.copy(userNotification = "Saved \"${item.title}\" to encrypted memory")
                }
                loadMemories()
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(userNotification = "Error adding memory: ${e.message}")
                }
            }
        }
    }

    fun deleteMemory(id: String) {
        viewModelScope.launch {
            try {
                memoryRepository.deleteById(id)
                try {
                    embeddingRepository?.deleteByMemoryId(id)
                } catch (_: Exception) {}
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
                        title = "Office WiFi Password (Sample Data)",
                        content = "Guest WiFi SSID: MnemoHQ, Password: MnemoLocalEncrypted2026",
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
