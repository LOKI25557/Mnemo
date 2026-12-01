package com.mnemo.app.feature.sources

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mnemo.app.BuildConfig
import com.mnemo.connectors.framework.ConnectorManager
import com.mnemo.core.model.connector.ConnectorStatus
import com.mnemo.core.model.connector.EmailAuthState
import com.mnemo.core.model.connector.EmailConnector
import com.mnemo.core.model.connector.GmailSetupStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DataSourcesUiState(
    val connectors: List<ConnectorStatus> = emptyList(),
    val gmailStatus: GmailSetupStatus = GmailSetupStatus(),
    val gmailClientIdInput: String = "",
    val isHybridFlavor: Boolean = BuildConfig.IS_HYBRID_FLAVOR,
    val isSyncing: Boolean = false,
    val bannerMessage: String? = null
)

class DataSourcesViewModel(
    private val connectorManager: ConnectorManager,
    private val emailConnector: EmailConnector? = null,
    private val gmailClientIdLoader: () -> String = { "" },
    private val gmailClientIdSaver: (String) -> Unit = {},
    private val gmailAuthIntentBuilder: () -> Intent? = { null }
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        DataSourcesUiState(gmailClientIdInput = gmailClientIdLoader())
    )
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
            val gmail = withContext(Dispatchers.IO) {
                emailConnector?.getSetupStatus() ?: GmailSetupStatus(EmailAuthState.MISSING_OAUTH_CONFIG)
            }
            _uiState.update { it.copy(gmailStatus = gmail) }
        }
    }

    fun updateGmailClientId(clientId: String) {
        _uiState.update { it.copy(gmailClientIdInput = clientId) }
    }

    fun saveGmailClientId() {
        val clean = _uiState.value.gmailClientIdInput.trim()
        gmailClientIdSaver(clean)
        refresh()
        _uiState.update {
            it.copy(
                bannerMessage = if (clean.isNotBlank()) {
                    "Google OAuth Client ID saved encrypted. Tap Sign In with Gmail."
                } else {
                    "Cleared Google OAuth Client ID."
                }
            )
        }
    }

    fun buildGmailSignInIntent(): Intent? {
        val clean = _uiState.value.gmailClientIdInput.trim()
        if (clean.isNotBlank()) {
            gmailClientIdSaver(clean)
        }
        val intent = gmailAuthIntentBuilder()
        if (intent == null) {
            _uiState.update {
                it.copy(bannerMessage = "Add a Google Cloud OAuth 2.0 Client ID first (Hybrid build required).")
            }
        }
        return intent
    }

    fun disconnectGmail() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { emailConnector?.disconnect() }
            refresh()
            _uiState.update { it.copy(bannerMessage = "Disconnected Gmail and wiped OAuth tokens") }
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
