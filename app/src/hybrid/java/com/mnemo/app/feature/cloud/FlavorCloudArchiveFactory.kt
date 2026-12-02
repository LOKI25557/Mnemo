package com.mnemo.app.feature.cloud

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.mnemo.app.feature.settings.AppPreferencesManager
import com.mnemo.core.database.MnemoDatabase
import com.mnemo.core.database.repository.RoomArchiveMetadataRepository
import com.mnemo.core.database.repository.RoomMemoryRepository
import com.mnemo.core.model.repository.EmbeddingRepository
import com.mnemo.core.model.security.AuditLogger
import com.mnemo.core.model.security.KeyStoreProvider
import com.mnemo.core.security.MnemoPrivacyShield

object FlavorCloudArchiveFactory {
    fun create(
        context: Context,
        keyStoreProvider: KeyStoreProvider,
        privacyShield: MnemoPrivacyShield,
        database: MnemoDatabase,
        memoryRepository: RoomMemoryRepository,
        archiveMetadataRepository: RoomArchiveMetadataRepository,
        embeddingRepository: EmbeddingRepository,
        preferencesManager: AppPreferencesManager,
        auditLogger: AuditLogger
    ): CloudArchiveBridge {
        val apiClient = CloudflareApiClient()
        val authManager = CloudGoogleAuthManager(
            context = context,
            keyStoreProvider = keyStoreProvider,
            preferencesManager = preferencesManager,
            apiClient = apiClient
        )
        return CloudflareArchiveRepository(
            database = database,
            memoryRepository = memoryRepository,
            archiveMetadataRepository = archiveMetadataRepository,
            embeddingRepository = embeddingRepository,
            keyStoreProvider = keyStoreProvider,
            privacyShield = privacyShield,
            preferencesManager = preferencesManager,
            authManager = authManager,
            apiClient = apiClient,
            auditLogger = auditLogger,
            isUnmeteredNetworkProvider = { isUnmeteredNetwork(context) }
        )
    }

    private fun isUnmeteredNetwork(context: Context): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
        }.getOrDefault(false)
    }
}
