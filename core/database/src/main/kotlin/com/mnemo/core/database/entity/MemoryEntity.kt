package com.mnemo.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.privacy.SensitivityLevel
import com.mnemo.core.model.privacy.SyncState
import com.mnemo.core.model.vault.TemporaryMemoryRecord
import java.security.MessageDigest
import java.util.Locale

/**
 * Room entity representing an indexed memory record inside Temporary General Memory.
 * Tracks lifecycle, content hash deduplication, sensitivity classification, and future sync state.
 */
@Entity(
    tableName = "memory_items",
    indices = [
        Index(value = ["source_type"]),
        Index(value = ["timestamp"]),
        Index(value = ["person_name"]),
        Index(value = ["content_hash"]),
        Index(value = ["sync_state"])
    ]
)
data class MemoryEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,

    @ColumnInfo(name = "source_type")
    val sourceType: String,

    @ColumnInfo(name = "title")
    val title: String,

    @ColumnInfo(name = "content")
    val content: String,

    @ColumnInfo(name = "person_name")
    val personName: String? = null,

    @ColumnInfo(name = "timestamp")
    val timestamp: Long,

    @ColumnInfo(name = "source_uri")
    val sourceUri: String,

    @ColumnInfo(name = "metadata_json")
    val metadataJson: String = "{}",

    @ColumnInfo(name = "indexed_at")
    val indexedAt: Long = System.currentTimeMillis(),

    @ColumnInfo(name = "last_accessed_at")
    val lastAccessedAt: Long = indexedAt,

    @ColumnInfo(name = "sensitivity_level")
    val sensitivityLevel: String = SensitivityLevel.GENERAL_PRIVATE.name,

    @ColumnInfo(name = "content_hash")
    val contentHash: String = computeHash(sourceType, title, content),

    @ColumnInfo(name = "retention_eligible")
    val retentionEligible: Boolean = true,

    @ColumnInfo(name = "cloud_eligible")
    val cloudEligible: Boolean = false,

    @ColumnInfo(name = "user_approved_for_cloud")
    val userApprovedForCloud: Boolean = false,

    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.LOCAL_ONLY.name,

    @ColumnInfo(name = "archived_at")
    val archivedAt: Long? = null,

    @ColumnInfo(name = "version")
    val version: Int = 1,

    @ColumnInfo(name = "last_content_modified_at")
    val lastContentModifiedAt: Long = timestamp,

    @ColumnInfo(name = "classification_confidence")
    val classificationConfidence: Float = 0.0f,

    @ColumnInfo(name = "privacy_policy_version")
    val privacyPolicyVersion: Int = 2,

    @ColumnInfo(name = "archive_eligible_at")
    val archiveEligibleAt: Long = Long.MAX_VALUE,

    @ColumnInfo(name = "last_sync_attempt_at")
    val lastSyncAttemptAt: Long? = null,

    @ColumnInfo(name = "retry_count")
    val retryCount: Int = 0
) {
    fun toDomainModel(): MemoryItem {
        return MemoryItem(
            id = id,
            sourceType = try {
                DataSourceType.valueOf(sourceType)
            } catch (_: IllegalArgumentException) {
                DataSourceType.FILE
            },
            title = title,
            content = content,
            personName = personName,
            timestamp = timestamp,
            sourceUri = sourceUri,
            metadata = MetadataJsonSerializer.decode(metadataJson),
            indexedAt = indexedAt
        )
    }

    fun toTemporaryRecord(): TemporaryMemoryRecord {
        return TemporaryMemoryRecord(
            id = id,
            sourceId = sourceUri.ifBlank { id },
            sourceType = try {
                DataSourceType.valueOf(sourceType)
            } catch (_: IllegalArgumentException) {
                DataSourceType.FILE
            },
            title = title,
            content = content,
            personName = personName,
            sourceUri = sourceUri,
            metadata = MetadataJsonSerializer.decode(metadataJson),
            createdAt = timestamp,
            lastAccessedAt = lastAccessedAt,
            sensitivityLevel = SensitivityLevel.fromStorageName(sensitivityLevel).let {
                if (it == SensitivityLevel.CRITICAL) SensitivityLevel.GENERAL_PRIVATE else it
            },
            contentHash = contentHash,
            retentionEligible = retentionEligible,
            cloudEligible = cloudEligible,
            userApprovedForCloud = userApprovedForCloud,
            syncState = SyncState.fromStorageName(syncState),
            archivedAt = archivedAt,
            version = version,
            lastContentModifiedAt = if (lastContentModifiedAt > 0L) lastContentModifiedAt else timestamp,
            classificationConfidence = classificationConfidence,
            privacyPolicyVersion = privacyPolicyVersion,
            archiveEligibleAt = archiveEligibleAt,
            lastSyncAttemptAt = lastSyncAttemptAt,
            retryCount = retryCount
        )
    }

    companion object {
        fun computeHash(sourceType: String, title: String, content: String): String {
            val normalized = "${sourceType.trim()}|${title.trim().lowercase(Locale.ROOT)}|${content.trim()}"
            val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun fromDomainModel(item: MemoryItem): MemoryEntity {
            val meta = item.metadata
            val level = SensitivityLevel.fromStorageName(meta["sensitivity_level"]).let {
                if (it == SensitivityLevel.CRITICAL) SensitivityLevel.GENERAL_PRIVATE else it
            }
            val userApproved = meta["user_approved_for_cloud"] == "true" && level == SensitivityLevel.CLOUD_ELIGIBLE
            val cloudEligible = (meta["cloud_eligible"] == "true" || userApproved) && level == SensitivityLevel.CLOUD_ELIGIBLE
            val syncState = when {
                !cloudEligible -> SyncState.LOCAL_ONLY
                !userApproved -> SyncState.NOT_APPROVED
                else -> SyncState.fromStorageName(meta["sync_state"]).let {
                    // Never mark SYNCED when no cloud provider exists
                    if (it == SyncState.SYNCED) SyncState.LOCAL_ONLY else it
                }
            }
            val hash = meta["content_hash"]?.takeIf { it.isNotBlank() }
                ?: computeHash(item.sourceType.name, item.title, item.content)

            val lastModified = meta["last_content_modified_at"]?.toLongOrNull() ?: item.timestamp
            val defaultEligibleAt = if (cloudEligible && userApproved) {
                meta["archive_eligible_at"]?.toLongOrNull()
                    ?: (maxOf(item.timestamp, lastModified) + 7L * 24L * 60L * 60L * 1000L)
            } else {
                Long.MAX_VALUE
            }
            val confidence = meta["classification_confidence"]?.toFloatOrNull()
                ?: if (level == SensitivityLevel.UNKNOWN) 0.0f else 0.95f
            val policyVer = meta["privacy_policy_version"]?.toIntOrNull() ?: 2

            return MemoryEntity(
                id = item.id,
                sourceType = item.sourceType.name,
                title = item.title,
                content = item.content,
                personName = item.personName,
                timestamp = item.timestamp,
                sourceUri = item.sourceUri,
                metadataJson = MetadataJsonSerializer.encode(item.metadata),
                indexedAt = item.indexedAt,
                lastAccessedAt = meta["last_accessed_at"]?.toLongOrNull() ?: item.indexedAt,
                sensitivityLevel = level.name,
                contentHash = hash,
                retentionEligible = meta["retention_eligible"] != "false" &&
                    meta["favorite"] != "true" &&
                    meta["pinned"] != "true",
                cloudEligible = cloudEligible,
                userApprovedForCloud = userApproved,
                syncState = syncState.name,
                archivedAt = null,
                version = meta["version"]?.toIntOrNull() ?: 1,
                lastContentModifiedAt = lastModified,
                classificationConfidence = confidence,
                privacyPolicyVersion = policyVer,
                archiveEligibleAt = defaultEligibleAt,
                lastSyncAttemptAt = null,
                retryCount = 0
            )
        }
    }
}
