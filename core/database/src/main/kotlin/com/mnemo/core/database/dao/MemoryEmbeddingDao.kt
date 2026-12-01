package com.mnemo.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.mnemo.core.database.entity.MemoryEmbeddingEntity

@Dao
interface MemoryEmbeddingDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<MemoryEmbeddingEntity>)

    @Query("SELECT * FROM memory_embeddings")
    suspend fun getAll(): List<MemoryEmbeddingEntity>

    @Query("SELECT * FROM memory_embeddings WHERE memory_id = :memoryId ORDER BY chunk_index ASC")
    suspend fun getByMemoryId(memoryId: String): List<MemoryEmbeddingEntity>

    @Query("DELETE FROM memory_embeddings WHERE memory_id = :memoryId")
    suspend fun deleteByMemoryId(memoryId: String): Int

    @Query("DELETE FROM memory_embeddings")
    suspend fun deleteAll(): Int

    @Query("SELECT COUNT(*) FROM memory_embeddings")
    suspend fun count(): Int

    @Query("SELECT DISTINCT model_version FROM memory_embeddings")
    suspend fun getDistinctModelVersions(): List<String>
}
