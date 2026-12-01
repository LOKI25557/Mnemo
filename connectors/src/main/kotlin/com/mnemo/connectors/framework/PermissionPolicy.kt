package com.mnemo.connectors.framework

import com.mnemo.core.model.connector.ConnectorCapability
import com.mnemo.core.model.connector.ConnectorDescriptor
import com.mnemo.core.model.connector.ConnectorStatus
import com.mnemo.core.model.connector.ConnectorSyncState

/**
 * Evaluates permission readiness and active capabilities for registered connectors.
 */
object PermissionPolicy {

    fun isCloudPermitted(descriptor: ConnectorDescriptor, isHybridFlavor: Boolean, cloudEnabledByUser: Boolean): Boolean {
        if (!descriptor.isOnline) return true
        return isHybridFlavor && cloudEnabledByUser
    }
}

object CapabilityResolver {

    fun resolveCapabilities(statuses: List<ConnectorStatus>): Set<ConnectorCapability> {
        return statuses
            .filter { it.isEnabled && it.hasPermission && it.isConfigured }
            .flatMap { it.descriptor.capabilities }
            .toSet()
    }

    fun computeSyncState(
        isEnabled: Boolean,
        isConfigured: Boolean,
        hasPermission: Boolean,
        isSyncing: Boolean,
        lastError: String?
    ): ConnectorSyncState {
        return when {
            !isConfigured -> ConnectorSyncState.NOT_CONFIGURED
            !isEnabled -> ConnectorSyncState.DISABLED
            isSyncing -> ConnectorSyncState.SYNCING
            !lastError.isNullOrBlank() -> ConnectorSyncState.ERROR
            !hasPermission -> ConnectorSyncState.DISABLED
            else -> ConnectorSyncState.IDLE
        }
    }
}
