package com.mnemo.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.mnemo.core.database.entity.ArchiveMetadataEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ArchiveMetadataDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ArchiveMetadataEntity)

    @Query("SELECT * FROM archive_metadata WHERE memory_id = :memoryId LIMIT 1")
    suspend fun getById(memoryId: String): ArchiveMetadataEntity?

    @Query("SELECT * FROM archive_metadata WHERE account_id = :accountId ORDER BY archived_at DESC LIMIT :limit")
    suspend fun getAllForAccount(accountId: String, limit: Int = 200): List<ArchiveMetadataEntity>

    @Query("SELECT * FROM archive_metadata WHERE account_id = :accountId ORDER BY archived_at DESC")
    fun observeForAccount(accountId: String): Flow<List<ArchiveMetadataEntity>>

    @Query("""
        SELECT * FROM archive_metadata
        WHERE account_id = :accountId
          AND (sync_status = 'PENDING_SYNC' OR sync_status = 'SYNC_FAILED')
        ORDER BY updated_at ASC
        LIMIT :limit
    """)
    suspend fun getPendingOrFailedForAccount(accountId: String, limit: Int = 50): List<ArchiveMetadataEntity>

    @Query("""
        SELECT * FROM archive_metadata
        WHERE account_id = :accountId
          AND sync_status = 'SYNCED'
          AND (
            title_preview LIKE '%' || :token || '%'
            OR keywords_summary LIKE '%' || :token || '%'
          )
        ORDER BY archived_at DESC
        LIMIT :limit
    """)
    suspend fun searchLocalIndex(accountId: String, token: String, limit: Int = 30): List<ArchiveMetadataEntity>

    @Query("""
        SELECT * FROM archive_metadata
        WHERE account_id = :accountId
          AND sync_status = 'SYNCED'
          AND delete_pending_remote = 0
          AND created_at BETWEEN :startMs AND :endMs
        ORDER BY created_at DESC
        LIMIT :limit
    """)
    suspend fun searchLocalIndexByDateRange(
        accountId: String,
        startMs: Long,
        endMs: Long,
        limit: Int = 50
    ): List<ArchiveMetadataEntity>

    @Query("SELECT * FROM archive_metadata WHERE account_id = :accountId AND delete_pending_remote = 1 LIMIT :limit")
    suspend fun getPendingRemoteDeletions(accountId: String, limit: Int = 50): List<ArchiveMetadataEntity>

    @Query("UPDATE archive_metadata SET delete_pending_remote = 1, sync_status = 'LOCAL_ONLY', updated_at = :nowMs WHERE memory_id = :memoryId")
    suspend fun markPendingRemoteDelete(memoryId: String, nowMs: Long = System.currentTimeMillis()): Int

    @Query("SELECT COALESCE(SUM(ciphertext_size_bytes), 0) FROM archive_metadata WHERE account_id = :accountId AND sync_status = 'SYNCED' AND delete_pending_remote = 0")
    suspend fun sumSyncedBytesForAccount(accountId: String): Long

    @Query("SELECT COUNT(*) FROM archive_metadata WHERE account_id = :accountId AND sync_status = 'SYNCED' AND delete_pending_remote = 0")
    suspend fun countSyncedForAccount(accountId: String): Int

    @Query("SELECT COUNT(*) FROM archive_metadata WHERE account_id = :accountId AND (sync_status = 'PENDING_SYNC' OR sync_status = 'SYNC_FAILED')")
    suspend fun countPendingOrFailedForAccount(accountId: String): Int

    @Query("SELECT COALESCE(SUM(original_local_bytes), 0) FROM archive_metadata WHERE account_id = :accountId AND local_payload_pruned = 1")
    suspend fun sumReclaimedLocalBytesForAccount(accountId: String): Long

    @Query("""
        UPDATE archive_metadata
        SET local_payload_pruned = 1,
            local_payload_pruned_at = :prunedAt,
            original_local_bytes = :originalBytes,
            updated_at = :prunedAt
        WHERE memory_id = :memoryId AND account_id = :accountId
    """)
    suspend fun markLocalPayloadPruned(memoryId: String, accountId: String, prunedAt: Long, originalBytes: Long): Int

    @Query("DELETE FROM archive_metadata WHERE memory_id = :memoryId AND account_id = :accountId")
    suspend fun deleteForAccount(memoryId: String, accountId: String): Int

    @Query("DELETE FROM archive_metadata WHERE account_id = :accountId")
    suspend fun clearForAccount(accountId: String): Int

    @Query("DELETE FROM archive_metadata")
    suspend fun deleteAll(): Int
}
