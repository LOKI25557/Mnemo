package com.mnemo.core.database.repository

import com.mnemo.core.database.PrivateVaultDatabase
import com.mnemo.core.database.entity.PrivateVaultDao
import com.mnemo.core.database.entity.PrivateVaultEntity
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.vault.PrivateVaultRecord
import com.mnemo.core.model.vault.PrivateVaultRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.transform

/**
 * Encrypted local repository for Mnemo's Private Memory Vault (`mnemo_private_vault.db`).
 * Performs content-hash deduplication and FTS4 search while strictly isolating confidential
 * records from cloud sync modules.
 */
class RoomPrivateVaultRepository(
    private val privateVaultDao: PrivateVaultDao
) : PrivateVaultRepository {

    override suspend fun insert(record: PrivateVaultRecord) {
        PrivateVaultDatabase.withOperation {
            val entity = PrivateVaultEntity.fromDomainModel(record)
            val existingByHash = privateVaultDao.getByContentHash(entity.contentHash)
            val finalEntity = if (existingByHash != null && existingByHash.id != entity.id) {
                entity.copy(id = existingByHash.id, createdAt = existingByHash.createdAt)
            } else {
                entity
            }
            privateVaultDao.insert(finalEntity)
        }
    }

    override suspend fun insertAll(records: List<PrivateVaultRecord>) {
        if (records.isEmpty()) return
        PrivateVaultDatabase.withOperation {
            val deduplicated = records.map { record ->
                val entity = PrivateVaultEntity.fromDomainModel(record)
                val existingByHash = privateVaultDao.getByContentHash(entity.contentHash)
                if (existingByHash != null && existingByHash.id != entity.id) {
                    entity.copy(id = existingByHash.id, createdAt = existingByHash.createdAt)
                } else {
                    entity
                }
            }
            privateVaultDao.insertAll(deduplicated)
        }
    }

    override suspend fun search(query: String, limit: Int): List<PrivateVaultRecord> {
        val trimmed = query.trim()
        return PrivateVaultDatabase.withOperation {
            if (trimmed.isEmpty()) {
                return@withOperation privateVaultDao.getRecent(limit).map { it.toDomainModel() }
            }
            val ftsQuery = buildFtsQuery(trimmed)
            val ftsMatches = if (ftsQuery.isNotEmpty()) {
                try {
                    privateVaultDao.searchFts(ftsQuery, limit)
                } catch (_: Exception) {
                    emptyList()
                }
            } else {
                emptyList()
            }
            if (ftsMatches.isNotEmpty()) {
                ftsMatches.map { it.toDomainModel() }
            } else {
                privateVaultDao.searchSimple(trimmed, limit).map { it.toDomainModel() }
            }
        }
    }

    override suspend fun getById(id: String): PrivateVaultRecord? =
        PrivateVaultDatabase.withOperation {
            privateVaultDao.getById(id)?.toDomainModel()
        }

    override suspend fun getAll(limit: Int): List<PrivateVaultRecord> =
        PrivateVaultDatabase.withOperation {
            privateVaultDao.getRecent(limit).map { it.toDomainModel() }
        }

    override suspend fun touchLastAccessed(id: String, accessedAtMs: Long) {
        PrivateVaultDatabase.withOperation {
            privateVaultDao.touchLastAccessed(id, accessedAtMs)
        }
    }

    override suspend fun deleteById(id: String): Boolean =
        PrivateVaultDatabase.withOperation {
            privateVaultDao.deleteById(id) > 0
        }

    override suspend fun deleteBySource(sourceType: DataSourceType): Int =
        PrivateVaultDatabase.withOperation {
            privateVaultDao.deleteBySource(sourceType.name)
        }

    override suspend fun deleteAll(): Int =
        PrivateVaultDatabase.withOperation {
            privateVaultDao.deleteAll()
        }

    override suspend fun count(): Int =
        PrivateVaultDatabase.withOperation {
            privateVaultDao.count()
        }

    override fun observeCount(): Flow<Int> =
        privateVaultDao.observeCount().transform { count ->
            if (PrivateVaultDatabase.isWiping()) {
                throw IllegalStateException("Private Vault operation rejected: wipe in progress")
            }
            emit(count)
        }

    private fun buildFtsQuery(input: String): String {
        val tokens = input
            .lowercase()
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 2 }
            .distinct()
            .take(6)
        if (tokens.isEmpty()) return ""
        return tokens.joinToString(" OR ") { "$it*" }
    }
}
