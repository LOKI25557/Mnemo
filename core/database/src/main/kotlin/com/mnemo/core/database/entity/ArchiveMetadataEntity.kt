package com.mnemo.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.cloud.ArchiveMetadataRecord
import com.mnemo.core.model.privacy.SyncState

/**
 * Local compact archive index tracking encrypted Cloudflare Workers + D1 records.
 * Keeps compact local search cues ([titlePreview], [keywordsSummary]) encrypted inside SQLCipher
 * while sending ONLY opaque IDs, sizes, timestamps, and SHA-256 checksums to Cloudflare.
 */
@Entity(
    tableName = "archive_metadata",
    indices = [
        Index(value = ["account_id"]),
        Index(value = ["sync_status"]),
        Index(value = ["source_type"]),
        Index(value = ["archived_at"])
    ]
)
data class ArchiveMetadataEntity(
    @PrimaryKey
    @ColumnInfo(name = "memory_id")
    val memoryId: String,

    @ColumnInfo(name = "account_id")
    val accountId: String,

    @ColumnInfo(name = "owner_hash")
    val ownerHash: String,

    @ColumnInfo(name = "object_key")
    val objectKey: String,

    @ColumnInfo(name = "source_type")
    val sourceType: String,

    @ColumnInfo(name = "title_preview")
    val titlePreview: String,

    @ColumnInfo(name = "keywords_summary")
    val keywordsSummary: String,

    @ColumnInfo(name = "content_hash")
    val contentHash: String,

    @ColumnInfo(name = "created_at")
    val createdAt: Long,

    @ColumnInfo(name = "archived_at")
    val archivedAt: Long,

    @ColumnInfo(name = "ciphertext_size_bytes")
    val ciphertextSizeBytes: Long,

    @ColumnInfo(name = "ciphertext_checksum")
    val ciphertextChecksum: String,

    @ColumnInfo(name = "encryption_version")
    val encryptionVersion: Int = 1,

    @ColumnInfo(name = "sync_status")
    val syncStatus: String = SyncState.LOCAL_ONLY.name,

    @ColumnInfo(name = "local_payload_pruned")
    val localPayloadPruned: Boolean = false,

    @ColumnInfo(name = "local_payload_pruned_at")
    val localPayloadPrunedAt: Long? = null,

    @ColumnInfo(name = "original_local_bytes")
    val originalLocalBytes: Long = 0L,

    @ColumnInfo(name = "last_error")
    val lastError: String? = null,

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = archivedAt,

    @ColumnInfo(name = "delete_pending_remote")
    val deletePendingRemote: Boolean = false,

    @ColumnInfo(name = "classification_confidence")
    val classificationConfidence: Float = 0.0f,

    @ColumnInfo(name = "privacy_policy_version")
    val privacyPolicyVersion: Int = 2,

    @ColumnInfo(name = "last_sync_attempt_at")
    val lastSyncAttemptAt: Long? = null,

    @ColumnInfo(name = "retry_count")
    val retryCount: Int = 0
) {
    fun toDomainModel(): ArchiveMetadataRecord = ArchiveMetadataRecord(
        memoryId = memoryId,
        accountId = accountId,
        ownerHash = ownerHash,
        objectKey = objectKey,
        sourceType = runCatching { DataSourceType.valueOf(sourceType) }.getOrDefault(DataSourceType.FILE),
        titlePreview = titlePreview,
        keywordsSummary = keywordsSummary,
        contentHash = contentHash,
        createdAt = createdAt,
        archivedAt = archivedAt,
        ciphertextSizeBytes = ciphertextSizeBytes,
        ciphertextChecksum = ciphertextChecksum,
        encryptionVersion = encryptionVersion,
        syncState = SyncState.fromStorageName(syncStatus),
        localPayloadPruned = localPayloadPruned,
        localPayloadPrunedAt = localPayloadPrunedAt,
        originalLocalBytes = originalLocalBytes,
        lastError = lastError,
        updatedAt = updatedAt,
        deletePendingRemote = deletePendingRemote,
        classificationConfidence = classificationConfidence,
        privacyPolicyVersion = privacyPolicyVersion,
        lastSyncAttemptAt = lastSyncAttemptAt,
        retryCount = retryCount
    )

    companion object {
        fun fromDomainModel(record: ArchiveMetadataRecord): ArchiveMetadataEntity = ArchiveMetadataEntity(
            memoryId = record.memoryId,
            accountId = record.accountId,
            ownerHash = record.ownerHash,
            objectKey = record.objectKey,
            sourceType = record.sourceType.name,
            titlePreview = record.titlePreview.take(120),
            keywordsSummary = record.keywordsSummary.take(240),
            contentHash = record.contentHash,
            createdAt = record.createdAt,
            archivedAt = record.archivedAt,
            ciphertextSizeBytes = record.ciphertextSizeBytes,
            ciphertextChecksum = record.ciphertextChecksum,
            encryptionVersion = record.encryptionVersion,
            syncStatus = record.syncState.name,
            localPayloadPruned = record.localPayloadPruned,
            localPayloadPrunedAt = record.localPayloadPrunedAt,
            originalLocalBytes = record.originalLocalBytes,
            lastError = record.lastError,
            updatedAt = record.updatedAt,
            deletePendingRemote = record.deletePendingRemote,
            classificationConfidence = record.classificationConfidence,
            privacyPolicyVersion = record.privacyPolicyVersion,
            lastSyncAttemptAt = record.lastSyncAttemptAt,
            retryCount = record.retryCount
        )
    }
}
