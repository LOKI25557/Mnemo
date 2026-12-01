package com.mnemo.connectors.framework

import com.mnemo.core.model.connector.ConnectorCapability
import com.mnemo.core.model.connector.ConnectorStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class StoredConnectorConfig(
    val connectorId: String,
    val enabled: Boolean = true,
    val lastSyncAt: Long? = null,
    val lastError: String? = null
)

/**
 * Coordinates runtime connector discovery, permission status, persisted enable toggles,
 * indexed record counts, and capability queries.
 */
class ConnectorManager(
    private val registry: ConnectorRegistry,
    private val loadStoredConfig: (suspend (String) -> StoredConnectorConfig?)? = null,
    private val saveStoredConfig: (suspend (StoredConnectorConfig) -> Unit)? = null,
    private val countIndexedForSource: (suspend (com.mnemo.core.model.DataSourceType) -> Int)? = null,
    private val onSyncRequested: (suspend () -> Unit)? = null
) {
    private val _statuses = MutableStateFlow<List<ConnectorStatus>>(emptyList())
    val statuses: StateFlow<List<ConnectorStatus>> = _statuses.asStateFlow()

    suspend fun refreshStatuses(): List<ConnectorStatus> {
        val result = registry.getAllConnectors().map { connector ->
            val desc = connector.descriptor
            val stored = try {
                loadStoredConfig?.invoke(desc.id)
            } catch (_: Exception) {
                null
            }
            val isConfigured = !desc.isOnline
            val enabled = if (!isConfigured) false else (stored?.enabled ?: true)
            val hasPerm = try {
                connector.isPermissionGranted()
            } catch (_: Exception) {
                false
            }
            val count = try {
                if (desc.isOnline) 0 else countIndexedForSource?.invoke(desc.sourceType) ?: 0
            } catch (_: Exception) {
                0
            }
            val syncState = CapabilityResolver.computeSyncState(
                isEnabled = enabled,
                isConfigured = isConfigured,
                hasPermission = hasPerm,
                isSyncing = false,
                lastError = stored?.lastError
            )
            ConnectorStatus(
                descriptor = desc,
                isEnabled = enabled,
                hasPermission = hasPerm,
                isConfigured = isConfigured,
                indexedCount = count,
                lastSyncedAt = stored?.lastSyncAt,
                syncState = syncState,
                lastError = stored?.lastError
            )
        }
        _statuses.value = result
        return result
    }

    suspend fun setConnectorEnabled(connectorId: String, enabled: Boolean) {
        val existing = try {
            loadStoredConfig?.invoke(connectorId)
        } catch (_: Exception) {
            null
        }
        val updated = (existing ?: StoredConnectorConfig(connectorId = connectorId)).copy(enabled = enabled)
        saveStoredConfig?.invoke(updated)
        refreshStatuses()
    }

    suspend fun syncAllEnabled() {
        onSyncRequested?.invoke()
        refreshStatuses()
    }

    fun getAvailableCapabilities(): Set<ConnectorCapability> {
        return CapabilityResolver.resolveCapabilities(_statuses.value)
    }
}
