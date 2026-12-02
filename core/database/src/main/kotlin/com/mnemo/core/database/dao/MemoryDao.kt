package com.mnemo.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.mnemo.core.database.entity.MemoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MemoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: MemoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<MemoryEntity>)

    @Query("SELECT * FROM memory_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MemoryEntity?

    @Query("SELECT * FROM memory_items WHERE content_hash = :contentHash LIMIT 1")
    suspend fun getByContentHash(contentHash: String): MemoryEntity?

    @Query("SELECT * FROM memory_items WHERE source_type = :sourceType ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getBySource(sourceType: String, limit: Int): List<MemoryEntity>

    @Query("""
        SELECT * FROM memory_items
        WHERE title LIKE '%' || :query || '%'
           OR content LIKE '%' || :query || '%'
           OR person_name LIKE '%' || :query || '%'
        ORDER BY timestamp DESC LIMIT :limit
    """)
    suspend fun searchSimple(query: String, limit: Int): List<MemoryEntity>

    @Query("""
        SELECT memory_items.* FROM memory_items
        JOIN memory_items_fts ON memory_items.rowid = memory_items_fts.rowid
        WHERE memory_items_fts MATCH :query
        ORDER BY memory_items.timestamp DESC
        LIMIT :limit
    """)
    suspend fun searchFts(query: String, limit: Int = 50): List<MemoryEntity>

    @Query("SELECT COUNT(*) FROM memory_items_fts")
    suspend fun countFts(): Int

    @Query("DELETE FROM memory_items WHERE id = :id")
    suspend fun deleteById(id: String): Int

    @Query("DELETE FROM memory_items WHERE source_type = :sourceType")
    suspend fun deleteBySource(sourceType: String): Int

    @Query("DELETE FROM memory_items")
    suspend fun deleteAll(): Int

    @Query("SELECT * FROM memory_items ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecent(limit: Int): List<MemoryEntity>

    @Query("SELECT * FROM memory_items ORDER BY timestamp DESC")
    suspend fun getAll(): List<MemoryEntity>

    @Query("DELETE FROM memory_items WHERE metadata_json LIKE :pattern")
    suspend fun deleteByMetadataLike(pattern: String): Int

    @Query("SELECT COUNT(*) FROM memory_items")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM memory_items")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM memory_items WHERE cloud_eligible = 1 AND user_approved_for_cloud = 1")
    suspend fun countCloudApproved(): Int

    @Query("""
        UPDATE memory_items
        SET cloud_eligible = :cloudEligible,
            user_approved_for_cloud = :approved,
            sync_state = :syncState,
            version = version + 1
        WHERE id = :id
    """)
    suspend fun updateCloudApproval(
        id: String,
        cloudEligible: Boolean,
        approved: Boolean,
        syncState: String
    ): Int

    @Query("UPDATE memory_items SET last_accessed_at = :accessedAtMs WHERE id = :id")
    suspend fun touchLastAccessed(id: String, accessedAtMs: Long)

    @Query("SELECT * FROM memory_items ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecentTemporary(limit: Int): List<MemoryEntity>

    @Query("""
        SELECT * FROM memory_items
        WHERE timestamp BETWEEN :startMs AND :endMs
        ORDER BY timestamp DESC
        LIMIT :limit
    """)
    suspend fun getByTimestampRange(startMs: Long, endMs: Long, limit: Int = 100): List<MemoryEntity>

    @Query("""
        SELECT * FROM memory_items
        WHERE cloud_eligible = 1
          AND user_approved_for_cloud = 1
          AND sensitivity_level = 'CLOUD_ELIGIBLE'
          AND sync_state != 'SYNCED'
          AND archive_eligible_at <= :nowMs
        ORDER BY timestamp ASC
        LIMIT :limit
    """)
    suspend fun getCloudApprovedPendingSync(nowMs: Long = System.currentTimeMillis(), limit: Int = 50): List<MemoryEntity>

    @Query("""
        SELECT * FROM memory_items
        WHERE cloud_eligible = 1
          AND user_approved_for_cloud = 1
          AND sensitivity_level = 'CLOUD_ELIGIBLE'
          AND sync_state != 'SYNCED'
        ORDER BY archive_eligible_at ASC
        LIMIT :limit
    """)
    suspend fun getAllCloudApprovedNotYetSynced(limit: Int = 100): List<MemoryEntity>

    @Query("""
        SELECT COUNT(*) FROM memory_items
        WHERE cloud_eligible = 1
          AND user_approved_for_cloud = 1
          AND sensitivity_level = 'CLOUD_ELIGIBLE'
          AND sync_state != 'SYNCED'
          AND archive_eligible_at > :nowMs
    """)
    suspend fun countWaitingRetention(nowMs: Long = System.currentTimeMillis()): Int

    @Query("""
        SELECT * FROM memory_items
        WHERE cloud_eligible = 1
          AND user_approved_for_cloud = 1
          AND sensitivity_level = 'CLOUD_ELIGIBLE'
          AND sync_state = 'SYNCED'
          AND retention_eligible = 1
        ORDER BY timestamp ASC
        LIMIT :limit
    """)
    suspend fun getSyncedRetentionEligible(limit: Int = 100): List<MemoryEntity>

    @Query("""
        UPDATE memory_items
        SET sync_state = :syncState,
            archived_at = :archivedAt,
            last_sync_attempt_at = :attemptAt,
            retry_count = :retryCount,
            version = version + 1
        WHERE id = :id
    """)
    suspend fun updateCloudSyncOutcome(
        id: String,
        syncState: String,
        archivedAt: Long?,
        attemptAt: Long = System.currentTimeMillis(),
        retryCount: Int = 0
    ): Int
}
