package com.mnemo.app.feature.sources

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mnemo.connectors.framework.ConnectorManager
import com.mnemo.core.model.connector.ConnectorStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DataSourcesUiState(
    val connectors: List<ConnectorStatus> = emptyList(),
    val isSyncing: Boolean = false,
    val bannerMessage: String? = null
)

class DataSourcesViewModel(
    private val connectorManager: ConnectorManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(DataSourcesUiState())
    val uiState: StateFlow<DataSourcesUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            connectorManager.statuses.collect { list ->
                _uiState.update { it.copy(connectors = list) }
            }
        }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { connectorManager.refreshStatuses() }
        }
    }

    fun toggleEnabled(connectorId: String, enabled: Boolean) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { connectorManager.setConnectorEnabled(connectorId, enabled) }
        }
    }

    fun syncAllNow() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncing = true) }
            try {
                withContext(Dispatchers.IO) { connectorManager.syncAllEnabled() }
                _uiState.update { it.copy(isSyncing = false, bannerMessage = "All authorized sources synced locally") }
            } catch (e: Exception) {
                _uiState.update { it.copy(isSyncing = false, bannerMessage = "Sync error: ${e.message}") }
            }
        }
    }

    fun clearBanner() {
        _uiState.update { it.copy(bannerMessage = null) }
    }
}
