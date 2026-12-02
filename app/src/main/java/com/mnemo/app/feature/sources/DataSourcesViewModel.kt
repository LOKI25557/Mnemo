package com.mnemo.app.feature.sources

import android.app.Activity
import android.content.Intent
import android.content.IntentSender
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mnemo.app.BuildConfig
import com.mnemo.app.background.ingestion.MemoryIngestionPipeline
import com.mnemo.connectors.framework.ConnectorManager
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.connector.ConnectorStatus
import com.mnemo.core.model.connector.EmailAuthState
import com.mnemo.core.model.connector.EmailConnector
import com.mnemo.core.model.connector.EmailMessageRecord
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
    val recentEmails: List<EmailMessageRecord> = emptyList(),
    val isFetchingEmails: Boolean = false,
    val isHybridFlavor: Boolean = BuildConfig.IS_HYBRID_FLAVOR,
    val isSyncing: Boolean = false,
    val bannerMessage: String? = null
)

class DataSourcesViewModel(
    private val connectorManager: ConnectorManager,
    private val emailConnector: EmailConnector? = null,
    private val memoryIngestionPipeline: MemoryIngestionPipeline? = null,
    @Suppress("UNUSED_PARAMETER")
    private val gmailClientIdLoader: () -> String = { "" },
    private val gmailClientIdSaver: (String) -> Unit = {},
    private val gmailAuthIntentBuilder: () -> Intent? = { null },
    private val nativeGmailStarter: (
        activity: Activity,
        onLaunchIntentSender: (IntentSender) -> Unit,
        onAuthorized: () -> Unit,
        onFallbackBrowser: (Intent?) -> Unit,
        onError: (String) -> Unit
    ) -> Unit = { _, _, _, onFallback, _ -> onFallback(gmailAuthIntentBuilder()) },
    private val nativeGmailResultHandler: (
        activity: Activity,
        data: Intent?,
        onAuthorized: () -> Unit,
        onError: (String) -> Unit
    ) -> Unit = { _, _, _, _ -> }
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        DataSourcesUiState(gmailClientIdInput = "")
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
            if (gmail.authState == EmailAuthState.CONNECTED && _uiState.value.recentEmails.isEmpty()) {
                fetchGmailMessagesNow(silent = true)
            }
        }
    }

    fun fetchGmailMessagesNow(silent: Boolean = false) {
        val connector = emailConnector ?: return
        if (_uiState.value.isFetchingEmails) return
        viewModelScope.launch {
            _uiState.update { it.copy(isFetchingEmails = true) }
            try {
                val emails = withContext(Dispatchers.IO) {
                    if (connector.isAuthorized()) connector.getRecentEmails(15) else emptyList()
                }
                if (emails.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        memoryIngestionPipeline?.ingestItems(
                            items = emails.map { it.toMemoryItem() },
                            sourceType = DataSourceType.EMAIL,
                            action = "FETCH_GMAIL"
                        )
                    }
                }
                val updatedStatus = withContext(Dispatchers.IO) { connector.getSetupStatus() }
                _uiState.update {
                    it.copy(
                        recentEmails = emails,
                        gmailStatus = updatedStatus,
                        isFetchingEmails = false,
                        bannerMessage = if (silent && emails.isNotEmpty()) null else if (emails.isNotEmpty()) {
                            "Fetched ${emails.size} Gmail message(s) locally into Private Vault."
                        } else {
                            updatedStatus.statusDetail.ifBlank { "No Gmail messages returned." }
                        }
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isFetchingEmails = false,
                        bannerMessage = "Gmail fetch failed: ${e.message ?: "unknown error"}"
                    )
                }
            }
        }
    }

    fun updateGmailClientId(clientId: String) {
        _uiState.update { it.copy(gmailClientIdInput = clientId) }
    }

    fun saveGmailClientId() {
        val clean = _uiState.value.gmailClientIdInput.trim()
        gmailClientIdSaver(clean)
        _uiState.update {
            it.copy(
                gmailClientIdInput = "",
                bannerMessage = if (clean.isNotBlank()) {
                    "Google OAuth Client ID saved encrypted. Tap Sign In with Gmail."
                } else {
                    "Cleared custom Google OAuth Client ID override."
                }
            )
        }
        refresh()
    }

    fun startGmailSignIn(
        activity: Activity?,
        onLaunchIntentSender: (IntentSender) -> Unit,
        onLaunchBrowser: (Intent) -> Unit
    ) {
        val clean = _uiState.value.gmailClientIdInput.trim()
        if (clean.isNotBlank()) {
            gmailClientIdSaver(clean)
            _uiState.update { it.copy(gmailClientIdInput = "") }
        }
        if (activity == null) {
            val intent = gmailAuthIntentBuilder()
            if (intent != null) onLaunchBrowser(intent)
            else _uiState.update { it.copy(bannerMessage = "Add a Google Cloud OAuth 2.0 Client ID first.") }
            return
        }
        nativeGmailStarter(
            activity,
            onLaunchIntentSender,
            {
                refresh()
                fetchGmailMessagesNow(silent = false)
            },
            { fallbackIntent ->
                if (fallbackIntent != null) {
                    onLaunchBrowser(fallbackIntent)
                } else {
                    _uiState.update {
                        it.copy(bannerMessage = "Add a Google Cloud OAuth 2.0 Client ID first (Hybrid build required).")
                    }
                }
            },
            { err ->
                _uiState.update { it.copy(bannerMessage = err) }
            }
        )
    }

    fun handleNativeGmailResult(activity: Activity?, data: Intent?) {
        if (activity == null) return
        nativeGmailResultHandler(
            activity,
            data,
            {
                refresh()
                fetchGmailMessagesNow(silent = false)
            },
            { err ->
                _uiState.update { it.copy(bannerMessage = err) }
            }
        )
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
            _uiState.update { it.copy(recentEmails = emptyList()) }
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
