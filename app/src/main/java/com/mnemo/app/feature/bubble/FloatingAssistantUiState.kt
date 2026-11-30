package com.mnemo.app.feature.bubble

import com.mnemo.core.model.AssistantError
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.SourceReference

/**
 * UI state for the floating overlay assistant panel.
 */
data class FloatingAssistantUiState(
    val isExpanded: Boolean = false,
    val queryInput: String = "",
    val isLoading: Boolean = false,
    val lastSubmittedQuery: String? = null,
    val responseMessage: String? = null,
    val sources: List<SourceReference> = emptyList(),
    val dataItems: List<MemoryItem> = emptyList(),
    val requiresConfirmation: Boolean = false,
    val error: AssistantError? = null
) {
    val hasResult: Boolean
        get() = responseMessage != null || error != null
}
