package com.mnemo.core.database.repository

import com.mnemo.core.database.MnemoDatabase
import com.mnemo.core.database.dao.MemoryDao
import com.mnemo.core.database.entity.MemoryEntity
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.repository.MemoryRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.transform

/**
 * Concrete implementation of [MemoryRepository] backed by local Room database.
 * Thread-safe and concurrency-aware: all operations are coordinated through [MnemoDatabase.withOperation]
 * to prevent concurrent execution during secure wipe / data erasure.
 */
class RoomMemoryRepository(
    private val memoryDao: MemoryDao
) : MemoryRepository {

    override suspend fun insert(item: MemoryItem) {
        MnemoDatabase.withOperation {
            val entity = MemoryEntity.fromDomainModel(item)
            val existingByHash = memoryDao.getByContentHash(entity.contentHash)
            val target = if (existingByHash != null && existingByHash.id != entity.id) {
                entity.copy(
                    id = existingByHash.id,
                    version = existingByHash.version + 1
                )
            } else {
                entity
            }
            memoryDao.insert(target)
        }
    }

    override suspend fun insertAll(items: List<MemoryItem>) {
        if (items.isEmpty()) return
        MnemoDatabase.withOperation {
            val entities = items.map { item ->
                val entity = MemoryEntity.fromDomainModel(item)
                val existingByHash = memoryDao.getByContentHash(entity.contentHash)
                if (existingByHash != null && existingByHash.id != entity.id) {
                    entity.copy(id = existingByHash.id, version = existingByHash.version + 1)
                } else {
                    entity
                }
            }
            memoryDao.insertAll(entities)
        }
    }

    suspend fun getTemporaryRecords(limit: Int = 500) =
        MnemoDatabase.withOperation {
            memoryDao.getRecentTemporary(limit).map { it.toTemporaryRecord() }
        }

    suspend fun countCloudApproved(): Int =
        MnemoDatabase.withOperation {
            memoryDao.countCloudApproved()
        }

    suspend fun setCloudApproval(id: String, approved: Boolean): Boolean =
        MnemoDatabase.withOperation {
            val state = if (approved) {
                com.mnemo.core.model.privacy.SyncState.LOCAL_ONLY.name
            } else {
                com.mnemo.core.model.privacy.SyncState.NOT_APPROVED.name
            }
            memoryDao.updateCloudApproval(
                id = id,
                cloudEligible = approved,
                approved = approved,
                syncState = state
            ) > 0
        }

    override suspend fun search(query: String, limit: Int): List<MemoryItem> {
        val trimmed = query.trim()
        return MnemoDatabase.withOperation {
            if (trimmed.isEmpty()) {
                return@withOperation memoryDao.getRecent(limit).map { it.toDomainModel() }
            }

            val ftsQuery = buildFtsQuery(trimmed)
            val ftsResults = if (ftsQuery.isNotEmpty()) {
                try {
                    memoryDao.searchFts(ftsQuery, limit)
                } catch (_: Exception) {
                    emptyList()
                }
            } else {
                emptyList()
            }

            if (ftsResults.isNotEmpty()) {
                ftsResults.map { it.toDomainModel() }
            } else {
                memoryDao.searchSimple(trimmed, limit).map { it.toDomainModel() }
            }
        }
    }

    override suspend fun getAll(limit: Int): List<MemoryItem> {
        return MnemoDatabase.withOperation {
            memoryDao.getRecent(limit).map { it.toDomainModel() }
        }
    }

    override suspend fun deleteByMetadata(key: String, value: String): Int {
        val escaped = "\"${key.replace("\"", "\\\"")}\":\"${value.replace("\"", "\\\"")}\""
        return MnemoDatabase.withOperation {
            val candidates = memoryDao.getAll()
                .map { it.toDomainModel() }
                .filter { it.metadata[key] == value }
            if (candidates.isEmpty()) {
                memoryDao.deleteByMetadataLike("%$escaped%")
            } else {
                var deleted = 0
                for (item in candidates) {
                    deleted += memoryDao.deleteById(item.id)
                }
                deleted
            }
        }
    }

    override suspend fun getById(id: String): MemoryItem? {
        return MnemoDatabase.withOperation {
            memoryDao.getById(id)?.toDomainModel()
        }
    }

    override suspend fun getBySource(sourceType: DataSourceType, limit: Int): List<MemoryItem> {
        return MnemoDatabase.withOperation {
            memoryDao.getBySource(sourceType.name, limit).map { it.toDomainModel() }
        }
    }

    override suspend fun deleteById(id: String): Boolean {
        return MnemoDatabase.withOperation {
            memoryDao.deleteById(id) > 0
        }
    }

    override suspend fun deleteBySource(sourceType: DataSourceType): Int {
        return MnemoDatabase.withOperation {
            memoryDao.deleteBySource(sourceType.name)
        }
    }

    override suspend fun deleteAll() {
        MnemoDatabase.withOperation {
            memoryDao.deleteAll()
        }
    }

    override suspend fun count(): Int {
        return MnemoDatabase.withOperation {
            memoryDao.count()
        }
    }

    override fun observeCount(): Flow<Int> {
        return memoryDao.observeCount().transform { count ->
            if (MnemoDatabase.isWiping()) {
                throw IllegalStateException("Database operation rejected: secure wipe in progress")
            }
            emit(count)
        }
    }

    companion object {
        /**
         * Builds a safe FTS4 query from free-form user input.
         * Strips FTS operators/punctuation and uses AND-ed prefix tokens.
         */
        fun buildFtsQuery(rawQuery: String): String {
            val normalized = rawQuery.replace(Regex("['’]s\\b", RegexOption.IGNORE_CASE), "")
            val tokens = normalized
                .split(Regex("[^\\p{L}\\p{N}_]+"))
                .map { it.trim().lowercase(java.util.Locale.ROOT) }
                .filter { it.isNotEmpty() }
                .distinct()
            if (tokens.isEmpty()) return ""
            return tokens.joinToString(" ") { token -> "${token}*" }
        }
    }
}
