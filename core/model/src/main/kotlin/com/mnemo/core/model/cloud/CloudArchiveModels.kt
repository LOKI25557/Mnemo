package com.mnemo.core.model.cloud

import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.privacy.SyncState

/**
 * Compact local search & lifecycle metadata index for archived non-confidential records.
 *
 * Notice the strict boundary:
 * - [titlePreview] and [keywordsSummary] stay STRICTLY LOCAL in SQLCipher `archive_metadata`
 *   so keyword/date searches run locally without uploading queries or plaintext to Cloudflare.
 * - Only [memoryId], [objectKey], [ciphertextSizeBytes], [ciphertextChecksum], [encryptionVersion],
 *   and [archivedAt] are persisted in Cloudflare D1.
 */
data class ArchiveMetadataRecord(
    val memoryId: String,
    val accountId: String,
    val ownerHash: String,
    val objectKey: String,
    val sourceType: DataSourceType,
    val titlePreview: String,
    val keywordsSummary: String,
    val contentHash: String,
    val createdAt: Long,
    val archivedAt: Long,
    val ciphertextSizeBytes: Long,
    val ciphertextChecksum: String,
    val encryptionVersion: Int = 1,
    val syncState: SyncState = SyncState.LOCAL_ONLY,
    val localPayloadPruned: Boolean = false,
    val localPayloadPrunedAt: Long? = null,
    val originalLocalBytes: Long = 0L,
    val lastError: String? = null,
    val updatedAt: Long = archivedAt,
    val deletePendingRemote: Boolean = false,
    val classificationConfidence: Float = 0.0f,
    val privacyPolicyVersion: Int = 2,
    val lastSyncAttemptAt: Long? = null,
    val retryCount: Int = 0
)

data class CloudStorageUsage(
    val usedBytes: Long = 0L,
    val quotaBytes: Long = DEFAULT_QUOTA_BYTES,
    val archivedCount: Int = 0,
    val pendingCount: Int = 0,
    val failedCount: Int = 0,
    val reclaimedLocalBytes: Long = 0L,
    val lastSyncAtMs: Long? = null,
    val nextSyncEstimateMs: Long? = null,
    val accountId: String? = null,
    val accountEmail: String? = null,
    val isConnected: Boolean = false,
    val isEnabled: Boolean = false
) {
    val usageFraction: Float
        get() = if (quotaBytes <= 0L) 0f else (usedBytes.toFloat() / quotaBytes.toFloat()).coerceIn(0f, 1f)

    val nearQuotaWarning: Boolean
        get() = usageFraction >= 0.80f

    companion object {
        const val DEFAULT_QUOTA_BYTES = 25L * 1024L * 1024L // 25 MB free-tier D1 per-user archive ceiling
        const val MAX_RECORD_PAYLOAD_BYTES = 256L * 1024L // 256 KB per-record D1 encrypted BLOB limit
        const val MIN_RETENTION_DAYS = 7
        const val RETENTION_NEVER_DAYS = -1
        val SUPPORTED_RETENTION_OPTIONS = listOf(7, 14, 30, 90, RETENTION_NEVER_DAYS)
    }
}

data class CloudArchiveSyncConfig(
    val enabled: Boolean = false,
    val syncIntervalHours: Int = 24,
    val retentionDays: Int = 7,
    val wifiOnly: Boolean = true,
    val quotaBytes: Long = CloudStorageUsage.DEFAULT_QUOTA_BYTES
)
