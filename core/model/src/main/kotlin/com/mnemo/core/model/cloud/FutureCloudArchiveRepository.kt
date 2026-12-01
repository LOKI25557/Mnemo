package com.mnemo.core.model.cloud

import com.mnemo.core.model.privacy.SensitivityLevel
import com.mnemo.core.model.vault.TemporaryMemoryRecord

data class CloudProviderStatus(
    val isConfigured: Boolean = false,
    val providerName: String = "Unconfigured",
    val displayStatus: String = DEFAULT_STATUS_MESSAGE
) {
    companion object {
        const val DEFAULT_STATUS_MESSAGE = "Not configured — coming in a future update."
    }
}

data class CloudSyncBatchResult(
    val attemptedCount: Int,
    val uploadedCount: Int,
    val skippedCount: Int,
    val failedCount: Int,
    val nextCheckpointToken: String? = null,
    val message: String
)

data class CloudArchivePage(
    val records: List<TemporaryMemoryRecord>,
    val nextCheckpointToken: String?
)

/**
 * Future-ready cloud archive repository contract operating strictly on non-confidential
 * [TemporaryMemoryRecord] entries. Has zero dependency on [com.mnemo.core.model.vault.PrivateVaultRepository].
 */
interface FutureCloudArchiveRepository {
    fun getProviderStatus(): CloudProviderStatus
    suspend fun uploadBatch(records: List<TemporaryMemoryRecord>): CloudSyncBatchResult
    suspend fun retrieveArchived(checkpointToken: String? = null, limit: Int = 50): CloudArchivePage
    suspend fun verifyUploadIntegrity(recordId: String, expectedContentHash: String): Boolean
    suspend fun retryFailedUploads(): CloudSyncBatchResult
    suspend fun syncIncremental(checkpointToken: String? = null): CloudSyncBatchResult
    suspend fun deleteArchived(recordIds: List<String>): Int
    suspend fun getCheckpoint(): String?
    suspend fun saveCheckpoint(token: String?)
}

/**
 * Default local-only disabled implementation for Phase 2.
 * Never transmits data and never marks records as SYNCED without a real configured provider.
 */
class DisabledCloudArchiveRepository : FutureCloudArchiveRepository {
    private var localCheckpoint: String? = null

    override fun getProviderStatus(): CloudProviderStatus = CloudProviderStatus(
        isConfigured = false,
        providerName = "Disabled (Local-Only Phase)",
        displayStatus = CloudProviderStatus.DEFAULT_STATUS_MESSAGE
    )

    override suspend fun uploadBatch(records: List<TemporaryMemoryRecord>): CloudSyncBatchResult {
        val eligible = records.count {
            it.cloudEligible &&
                it.userApprovedForCloud &&
                it.sensitivityLevel == SensitivityLevel.CLOUD_ELIGIBLE
        }
        return CloudSyncBatchResult(
            attemptedCount = eligible,
            uploadedCount = 0,
            skippedCount = records.size,
            failedCount = 0,
            nextCheckpointToken = localCheckpoint,
            message = CloudProviderStatus.DEFAULT_STATUS_MESSAGE
        )
    }

    override suspend fun retrieveArchived(checkpointToken: String?, limit: Int): CloudArchivePage =
        CloudArchivePage(records = emptyList(), nextCheckpointToken = null)

    override suspend fun verifyUploadIntegrity(recordId: String, expectedContentHash: String): Boolean = false

    override suspend fun retryFailedUploads(): CloudSyncBatchResult = CloudSyncBatchResult(
        attemptedCount = 0,
        uploadedCount = 0,
        skippedCount = 0,
        failedCount = 0,
        nextCheckpointToken = localCheckpoint,
        message = CloudProviderStatus.DEFAULT_STATUS_MESSAGE
    )

    override suspend fun syncIncremental(checkpointToken: String?): CloudSyncBatchResult = CloudSyncBatchResult(
        attemptedCount = 0,
        uploadedCount = 0,
        skippedCount = 0,
        failedCount = 0,
        nextCheckpointToken = checkpointToken ?: localCheckpoint,
        message = CloudProviderStatus.DEFAULT_STATUS_MESSAGE
    )

    override suspend fun deleteArchived(recordIds: List<String>): Int = 0

    override suspend fun getCheckpoint(): String? = localCheckpoint

    override suspend fun saveCheckpoint(token: String?) {
        localCheckpoint = token
    }
}
