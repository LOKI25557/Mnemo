package com.mnemo.core.model.connector

import com.mnemo.core.model.DataSourceType

enum class ConnectorCapability {
    SEARCH,
    READ_RECENT,
    INDEX_LOCAL,
    LAUNCH_ACTION,
    CREATE_ITEM,
    IMPORT_ARCHIVE
}

enum class DataSensitivity {
    LOW,
    MEDIUM,
    HIGH
}

enum class ConnectorSyncState {
    IDLE,
    SYNCING,
    ERROR,
    DISABLED,
    NOT_CONFIGURED
}

data class ConnectorDescriptor(
    val id: String,
    val displayName: String,
    val sourceType: DataSourceType,
    val capabilities: Set<ConnectorCapability>,
    val requiredPermissions: List<String>,
    val isOnline: Boolean = false,
    val supportedActions: List<String> = emptyList(),
    val dataSensitivity: DataSensitivity = DataSensitivity.MEDIUM,
    val limitations: String = ""
)

data class ConnectorStatus(
    val descriptor: ConnectorDescriptor,
    val isEnabled: Boolean,
    val hasPermission: Boolean,
    val isConfigured: Boolean = true,
    val indexedCount: Int = 0,
    val lastSyncedAt: Long? = null,
    val syncState: ConnectorSyncState = ConnectorSyncState.IDLE,
    val lastError: String? = null
)

interface MnemoConnector {
    val descriptor: ConnectorDescriptor
    suspend fun isPermissionGranted(): Boolean
    suspend fun isAvailable(): Boolean = isPermissionGranted()
}
