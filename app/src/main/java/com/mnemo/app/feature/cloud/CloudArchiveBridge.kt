package com.mnemo.app.feature.cloud

import android.app.Activity
import android.content.Intent
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.cloud.ArchiveMetadataRecord
import com.mnemo.core.model.cloud.CloudStorageUsage
import com.mnemo.core.model.cloud.CloudSyncBatchResult
import com.mnemo.core.model.cloud.FutureCloudArchiveRepository
import kotlinx.coroutines.flow.StateFlow

data class CloudAccountStatus(
    val isSupportedInBuild: Boolean = false,
    val isSignedIn: Boolean = false,
    val ownerId: String? = null,
    val email: String? = null,
    val workerUrl: String = "",
    val webClientId: String = "",
    val statusDetail: String = "Offline build: Cloudflare syncing is disabled."
)

data class CloudArchiveSearchOutcome(
    val decryptedItems: List<MemoryItem> = emptyList(),
    val offlineArchivedNotices: List<String> = emptyList()
)

/**
 * Flavor-isolated contract connecting [com.mnemo.app.di.AppContainer], WorkManager sync,
 * RetrievalOrchestrator, and UI dashboard to either Offline Stub or Hybrid Cloudflare Workers + D1 engine.
 */
interface CloudArchiveBridge {
    val archiveRepository: FutureCloudArchiveRepository
    val accountStatus: StateFlow<CloudAccountStatus>

    fun isAvailableInBuild(): Boolean
    fun activeAccountId(): String
    fun getWorkerBaseUrl(): String
    fun setWorkerBaseUrl(url: String)
    fun setWebClientId(clientId: String)

    fun buildGoogleSignInIntent(activity: Activity): Intent?
    suspend fun handleGoogleSignInResult(data: Intent?): Boolean
    suspend fun disconnectAccount(): Boolean

    suspend fun syncAndApplyRetention(): CloudSyncBatchResult
    suspend fun getArchivedRecords(limit: Int = 100): List<ArchiveMetadataRecord>
    suspend fun retrieveArchivedRecord(memoryId: String): MemoryItem?
    suspend fun deleteArchivedRecord(memoryId: String): Boolean
    suspend fun onRecordPrivacyRestricted(memoryId: String): Boolean = true
    fun blockedUploadAttemptsCount(): Int = 0
    suspend fun searchAndRetrieveArchived(query: String, keywords: List<String>, limit: Int = 5): CloudArchiveSearchOutcome
    suspend fun searchAndRetrieveArchivedByDateRange(
        startMs: Long,
        endMs: Long,
        limit: Int = 15
    ): CloudArchiveSearchOutcome = CloudArchiveSearchOutcome()
    suspend fun getStorageUsage(): CloudStorageUsage
}
