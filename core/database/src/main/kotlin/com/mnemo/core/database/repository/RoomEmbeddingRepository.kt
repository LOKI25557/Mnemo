package com.mnemo.core.database.repository

import com.mnemo.core.database.MnemoDatabase
import com.mnemo.core.database.dao.MemoryEmbeddingDao
import com.mnemo.core.database.entity.MemoryEmbeddingEntity
import com.mnemo.core.model.MemoryEmbedding
import com.mnemo.core.model.repository.EmbeddingRepository

class RoomEmbeddingRepository(
    private val embeddingDao: MemoryEmbeddingDao
) : EmbeddingRepository {

    override suspend fun upsertAll(embeddings: List<MemoryEmbedding>) {
        if (embeddings.isEmpty()) return
        MnemoDatabase.withOperation {
            embeddingDao.insertAll(embeddings.map { MemoryEmbeddingEntity.fromDomainModel(it) })
        }
    }

    override suspend fun getAll(): List<MemoryEmbedding> {
        return MnemoDatabase.withOperation {
            embeddingDao.getAll().map { it.toDomainModel() }
        }
    }

    override suspend fun getByMemoryId(memoryId: String): List<MemoryEmbedding> {
        return MnemoDatabase.withOperation {
            embeddingDao.getByMemoryId(memoryId).map { it.toDomainModel() }
        }
    }

    override suspend fun deleteByMemoryId(memoryId: String): Int {
        return MnemoDatabase.withOperation {
            embeddingDao.deleteByMemoryId(memoryId)
        }
    }

    override suspend fun deleteAll() {
        MnemoDatabase.withOperation {
            embeddingDao.deleteAll()
        }
    }

    override suspend fun count(): Int {
        return MnemoDatabase.withOperation {
            embeddingDao.count()
        }
    }

    override suspend fun getDistinctModelVersions(): List<String> {
        return MnemoDatabase.withOperation {
            embeddingDao.getDistinctModelVersions()
        }
    }
}
