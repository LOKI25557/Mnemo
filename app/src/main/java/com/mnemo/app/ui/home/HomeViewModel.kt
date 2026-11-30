package com.mnemo.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mnemo.app.feature.bubble.BubbleOverlayController
import com.mnemo.app.feature.bubble.OverlayPermissionManager
import com.mnemo.core.model.repository.MemoryRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class HomeViewModel(
    private val memoryRepository: MemoryRepository,
    private val overlayController: BubbleOverlayController? = null,
    private val permissionManager: OverlayPermissionManager? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        observeMemoryCount()
        loadRecentMemories()
        refreshOverlayStatus()
        observeOverlayVisibility()
    }

    fun refreshOverlayStatus() {
        val hasPerm = permissionManager?.hasOverlayPermission() ?: false
        val isActive = overlayController?.isOverlayVisible() ?: false
        _uiState.update {
            it.copy(
                hasOverlayPermission = hasPerm,
                isFloatingBubbleActive = isActive
            )
        }
    }

    fun toggleFloatingBubble(enable: Boolean): Boolean {
        refreshOverlayStatus()
        if (enable) {
            val hasPerm = permissionManager?.hasOverlayPermission() ?: false
            if (!hasPerm) {
                return false // UI must prompt user to grant permission
            }
            val shown = overlayController?.showOverlay() ?: false
            _uiState.update { it.copy(isFloatingBubbleActive = shown) }
            return shown
        } else {
            overlayController?.hideOverlay()
            _uiState.update { it.copy(isFloatingBubbleActive = false) }
            return true
        }
    }

    fun loadRecentMemories() {
        viewModelScope.launch {
            try {
                val recent = memoryRepository.search("", limit = 3)
                _uiState.update { it.copy(recentMemories = recent) }
            } catch (_: Exception) {
                // Ignore transient db errors
            }
        }
    }

    fun deleteMemory(id: String) {
        viewModelScope.launch {
            try {
                memoryRepository.deleteById(id)
                loadRecentMemories()
            } catch (_: Exception) {
                // Ignore transient db errors
            }
        }
    }

    private fun observeMemoryCount() {
        viewModelScope.launch {
            try {
                memoryRepository.observeCount().collect { count ->
                    _uiState.update { it.copy(totalMemoriesCount = count) }
                    loadRecentMemories()
                }
            } catch (_: Exception) {
                // Ignore during wipe
            }
        }
    }

    private fun observeOverlayVisibility() {
        overlayController?.observeOverlayVisible()?.let { flow ->
            viewModelScope.launch {
                flow.collect { isVisible ->
                    _uiState.update { it.copy(isFloatingBubbleActive = isVisible) }
                }
            }
        }
    }
}
