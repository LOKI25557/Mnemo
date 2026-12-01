package com.mnemo.app.feature.memory

import com.mnemo.app.background.ingestion.WhatsAppArchiveInfo
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.vault.PrivateVaultRecord
import com.mnemo.intelligence.ingestion.WhatsAppParsePreview

enum class MemoryVaultTab {
    GENERAL_TEMPORARY,
    PRIVATE_VAULT
}

data class MemoriesUiState(
    val activeTab: MemoryVaultTab = MemoryVaultTab.GENERAL_TEMPORARY,
    val memories: List<MemoryItem> = emptyList(),
    val privateVaultRecords: List<PrivateVaultRecord> = emptyList(),
    val isVaultLocked: Boolean = false,
    val searchQuery: String = "",
    val selectedSourceFilter: DataSourceType? = null,
    val isLoading: Boolean = false,
    val totalCount: Int = 0,
    val privateVaultCount: Int = 0,
    val pendingWhatsAppPreview: WhatsAppParsePreview? = null,
    val pendingWhatsAppUriString: String = "whatsapp://export",
    val importedArchives: List<WhatsAppArchiveInfo> = emptyList(),
    val userNotification: String? = null
)
