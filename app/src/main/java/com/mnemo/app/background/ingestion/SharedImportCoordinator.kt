package com.mnemo.app.background.ingestion

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SharedImportRequest(
    val uri: Uri? = null,
    val rawText: String? = null,
    val titleHint: String = "WhatsApp Chat"
)

/**
 * Coordinates Share-to-Mnemo (.txt export or plain text) intents received by MainActivity
 * so the UI can show a confirmation preview before persisting encrypted memories.
 */
class SharedImportCoordinator {
    private val _pendingRequest = MutableStateFlow<SharedImportRequest?>(null)
    val pendingRequest: StateFlow<SharedImportRequest?> = _pendingRequest.asStateFlow()

    fun enqueue(request: SharedImportRequest) {
        _pendingRequest.value = request
    }

    fun clear() {
        _pendingRequest.value = null
    }
}
