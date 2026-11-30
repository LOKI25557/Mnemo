package com.mnemo.app.ui.home

import com.mnemo.core.model.MemoryItem

/**
 * State for the primary Mnemo dashboard, including encrypted memory count,
 * recent previews, and floating assistant overlay status.
 */
data class HomeUiState(
    val totalMemoriesCount: Int = 0,
    val recentMemories: List<MemoryItem> = emptyList(),
    val isEncrypted: Boolean = true,
    val isFloatingBubbleActive: Boolean = false,
    val hasOverlayPermission: Boolean = false
)
