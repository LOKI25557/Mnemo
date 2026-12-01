package com.mnemo.connectors.framework

import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.connector.ConnectorCapability
import com.mnemo.core.model.connector.ConnectorDescriptor
import com.mnemo.core.model.connector.MnemoConnector
import java.util.concurrent.ConcurrentHashMap

/**
 * Central registry of all on-device and optional external [MnemoConnector] integrations.
 */
class ConnectorRegistry {
    private val connectors = ConcurrentHashMap<String, MnemoConnector>()

    fun register(connector: MnemoConnector) {
        connectors[connector.descriptor.id] = connector
    }

    fun getConnector(id: String): MnemoConnector? = connectors[id]

    fun getAllConnectors(): List<MnemoConnector> {
        return connectors.values.sortedWith(
            compareBy<MnemoConnector> { it.descriptor.isOnline }
                .thenBy { it.descriptor.displayName }
        )
    }

    fun getAllDescriptors(): List<ConnectorDescriptor> = getAllConnectors().map { it.descriptor }

    fun getByCapability(capability: ConnectorCapability): List<MnemoConnector> {
        return getAllConnectors().filter { it.descriptor.capabilities.contains(capability) }
    }

    fun getBySourceType(sourceType: DataSourceType): List<MnemoConnector> {
        return getAllConnectors().filter { it.descriptor.sourceType == sourceType }
    }
}
