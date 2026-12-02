package com.mnemo.app.feature.cloud

import android.app.Activity
import android.content.Intent
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.cloud.ArchiveMetadataRecord
import com.mnemo.core.model.cloud.CloudStorageUsage
import com.mnemo.core.model.cloud.CloudSyncBatchResult
import com.mnemo.core.model.cloud.DisabledCloudArchiveRepository
import com.mnemo.core.model.cloud.FutureCloudArchiveRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Strictly local-only offline flavor implementation with zero network dependencies.
 */
class OfflineCloudArchiveBridge : CloudArchiveBridge {
    override val archiveRepository: FutureCloudArchiveRepository = DisabledCloudArchiveRepository()

    private val _accountStatus = MutableStateFlow(
        CloudAccountStatus(
            isSupportedInBuild = false,
            isSignedIn = false,
            statusDetail = "Offline build: zero network access; all records remain encrypted on-device."
        )
    )
    override val accountStatus: StateFlow<CloudAccountStatus> = _accountStatus.asStateFlow()

    override fun isAvailableInBuild(): Boolean = false
    override fun activeAccountId(): String = "default"
    override fun getWorkerBaseUrl(): String = ""
    override fun setWorkerBaseUrl(url: String) {}
    override fun setWebClientId(clientId: String) {}
    override fun buildGoogleSignInIntent(activity: Activity): Intent? = null
    override suspend fun handleGoogleSignInResult(data: Intent?): Boolean = false
    override suspend fun disconnectAccount(): Boolean = true

    override suspend fun syncAndApplyRetention(): CloudSyncBatchResult =
        archiveRepository.syncIncremental()

    override suspend fun getArchivedRecords(limit: Int): List<ArchiveMetadataRecord> = emptyList()
    override suspend fun retrieveArchivedRecord(memoryId: String): MemoryItem? = null
    override suspend fun deleteArchivedRecord(memoryId: String): Boolean = false
    override suspend fun searchAndRetrieveArchived(query: String, keywords: List<String>, limit: Int): CloudArchiveSearchOutcome =
        CloudArchiveSearchOutcome()

    override suspend fun getStorageUsage(): CloudStorageUsage = CloudStorageUsage(
        isConnected = false,
        isEnabled = false
    )
}
