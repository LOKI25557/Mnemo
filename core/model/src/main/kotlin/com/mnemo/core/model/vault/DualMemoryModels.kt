package com.mnemo.core.model.vault

import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.privacy.SensitivityLevel
import com.mnemo.core.model.privacy.SyncState
import kotlinx.coroutines.flow.Flow

/**
 * Non-confidential temporary memory record with full retention and future-cloud lifecycle metadata.
 * While no cloud provider is configured, [syncState] stays [SyncState.LOCAL_ONLY] or [SyncState.NOT_APPROVED].
 */
data class TemporaryMemoryRecord(
    val id: String,
    val sourceId: String,
    val sourceType: DataSourceType,
    val title: String,
    val content: String,
    val personName: String? = null,
    val sourceUri: String = "",
    val metadata: Map<String, String> = emptyMap(),
    val createdAt: Long = System.currentTimeMillis(),
    val lastAccessedAt: Long = createdAt,
    val sensitivityLevel: SensitivityLevel = SensitivityLevel.GENERAL_PRIVATE,
    val contentHash: String = "",
    val retentionEligible: Boolean = true,
    val cloudEligible: Boolean = false,
    val userApprovedForCloud: Boolean = false,
    val syncState: SyncState = SyncState.LOCAL_ONLY,
    val archivedAt: Long? = null,
    val version: Int = 1,
    val lastContentModifiedAt: Long = createdAt,
    val classificationConfidence: Float = 0.0f,
    val privacyPolicyVersion: Int = 2,
    val archiveEligibleAt: Long = Long.MAX_VALUE,
    val lastSyncAttemptAt: Long? = null,
    val retryCount: Int = 0
) {
    init {
        require(id.isNotBlank()) { "TemporaryMemoryRecord id must not be blank" }
        require(sensitivityLevel != SensitivityLevel.CRITICAL) {
            "CRITICAL authentication secrets must never enter persistent storage"
        }
    }
}

/**
 * Permanently local confidential record stored inside the separate encrypted Private Memory Vault.
 * Architecturally omits cloud sync/archive flags so private records cannot be queued for upload.
 */
data class PrivateVaultRecord(
    val id: String,
    val sourceType: DataSourceType,
    val title: String,
    val content: String,
    val personName: String? = null,
    val sourceUri: String = "",
    val sourcePackage: String? = null,
    val sensitivityLevel: SensitivityLevel = SensitivityLevel.CONFIDENTIAL,
    val contentHash: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val lastAccessedAt: Long = createdAt,
    val updatedAt: Long = createdAt,
    val metadata: Map<String, String> = emptyMap()
) {
    init {
        require(id.isNotBlank()) { "PrivateVaultRecord id must not be blank" }
        require(sensitivityLevel != SensitivityLevel.CRITICAL) {
            "CRITICAL authentication secrets must never enter PrivateVaultRecord"
        }
    }
}

/**
 * Isolated repository contract for confidential records stored in the separate SQLCipher vault.
 * Must NEVER be referenced by [com.mnemo.core.model.cloud.FutureCloudArchiveRepository].
 */
interface PrivateVaultRepository {
    suspend fun insert(record: PrivateVaultRecord)
    suspend fun insertAll(records: List<PrivateVaultRecord>)
    suspend fun search(query: String, limit: Int = 30): List<PrivateVaultRecord>
    suspend fun getById(id: String): PrivateVaultRecord?
    suspend fun getAll(limit: Int = 500): List<PrivateVaultRecord>
    suspend fun touchLastAccessed(id: String, accessedAtMs: Long = System.currentTimeMillis())
    suspend fun deleteById(id: String): Boolean
    suspend fun deleteBySource(sourceType: DataSourceType): Int
    suspend fun deleteAll(): Int
    suspend fun count(): Int
    fun observeCount(): Flow<Int>
}

/**
 * User-confirmed local relationship or speech-correction alias mapping (e.g. "the do" -> Contact "Dadu").
 * Isolated per [accountId] inside the encrypted local SQLCipher database and never uploaded externally.
 */
data class RelationshipMapping(
    val alias: String,
    val contactId: String,
    val contactName: String,
    val phoneNumber: String? = null,
    val confirmedByUser: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis(),
    val accountId: String = DEFAULT_ACCOUNT_ID,
    val contextType: String = CONTEXT_CONTACT,
    val usageCount: Int = 1
) {
    companion object {
        const val DEFAULT_ACCOUNT_ID = "default"
        const val CONTEXT_CONTACT = "CONTACT"
        const val CONTEXT_APP = "APP"
        const val CONTEXT_GENERAL = "GENERAL"
    }
}

/**
 * User-defined person-to-album mapping for intelligent media retrieval.
 */
data class PersonAlbumMapping(
    val alias: String,
    val albumName: String,
    val bucketId: String? = null,
    val updatedAt: Long = System.currentTimeMillis()
)

interface RelationshipMappingRepository {
    suspend fun upsertRelationship(mapping: RelationshipMapping)
    suspend fun findByAlias(alias: String, accountId: String = RelationshipMapping.DEFAULT_ACCOUNT_ID): RelationshipMapping?
    suspend fun getAllRelationships(accountId: String = RelationshipMapping.DEFAULT_ACCOUNT_ID): List<RelationshipMapping>
    suspend fun getAliasesForContact(contactId: String, accountId: String = RelationshipMapping.DEFAULT_ACCOUNT_ID): List<RelationshipMapping>
    suspend fun renameAlias(
        oldAlias: String,
        newAlias: String,
        accountId: String = RelationshipMapping.DEFAULT_ACCOUNT_ID
    ): Boolean
    suspend fun deleteRelationship(alias: String, accountId: String = RelationshipMapping.DEFAULT_ACCOUNT_ID): Boolean
    suspend fun resetRelationships(accountId: String = RelationshipMapping.DEFAULT_ACCOUNT_ID): Int
    suspend fun incrementUsage(alias: String, accountId: String = RelationshipMapping.DEFAULT_ACCOUNT_ID)

    suspend fun upsertPersonAlbum(mapping: PersonAlbumMapping)
    suspend fun findAlbumsForAlias(alias: String): List<PersonAlbumMapping>
    suspend fun getAllPersonAlbums(): List<PersonAlbumMapping>
    suspend fun deletePersonAlbum(alias: String, albumName: String): Boolean
}
