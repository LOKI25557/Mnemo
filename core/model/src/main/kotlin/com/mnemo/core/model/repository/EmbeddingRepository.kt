package com.mnemo.core.model.repository

import com.mnemo.core.model.MemoryEmbedding

interface EmbeddingRepository {
    suspend fun upsertAll(embeddings: List<MemoryEmbedding>)
    suspend fun getAll(): List<MemoryEmbedding>
    suspend fun getByMemoryId(memoryId: String): List<MemoryEmbedding>
    suspend fun deleteByMemoryId(memoryId: String): Int
    suspend fun deleteAll()
    suspend fun count(): Int
    suspend fun getDistinctModelVersions(): List<String>
}
