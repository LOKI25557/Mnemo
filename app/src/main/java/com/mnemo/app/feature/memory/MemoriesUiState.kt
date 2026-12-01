package com.mnemo.app.feature.memory

import com.mnemo.app.background.ingestion.WhatsAppArchiveInfo
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.intelligence.ingestion.WhatsAppParsePreview

data class MemoriesUiState(
    val memories: List<MemoryItem> = emptyList(),
    val searchQuery: String = "",
    val selectedSourceFilter: DataSourceType? = null,
    val isLoading: Boolean = false,
    val totalCount: Int = 0,
    val pendingWhatsAppPreview: WhatsAppParsePreview? = null,
    val pendingWhatsAppUriString: String = "whatsapp://export",
    val importedArchives: List<WhatsAppArchiveInfo> = emptyList(),
    val userNotification: String? = null
)
