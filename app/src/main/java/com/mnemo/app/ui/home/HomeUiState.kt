package com.mnemo.app.ui.home

import com.mnemo.app.feature.voice.provider.VoiceMode
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.ReminderItem
import com.mnemo.core.model.connector.ConnectorStatus

/**
 * State for the primary Mnemo Bento Dashboard.
 */
data class HomeUiState(
    val totalMemoriesCount: Int = 0,
    val recentMemories: List<MemoryItem> = emptyList(),
    val todayEvents: List<MemoryItem> = emptyList(),
    val reminders: List<ReminderItem> = emptyList(),
    val proposedCommitmentsCount: Int = 0,
    val connectorStatuses: List<ConnectorStatus> = emptyList(),
    val selectedFilter: DataSourceType? = null,
    val voiceMode: VoiceMode = VoiceMode.PRIVATE_OFFLINE,
    val isHybridFlavor: Boolean = false,
    val isEncrypted: Boolean = true,
    val isFloatingBubbleActive: Boolean = false,
    val hasOverlayPermission: Boolean = false
)
