package com.mnemo.app.feature.cloud

import android.content.Context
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
        return OfflineCloudArchiveBridge()
    }
}
