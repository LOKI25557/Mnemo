package com.mnemo.core.database.repository

import com.mnemo.core.database.MnemoDatabase
import com.mnemo.core.database.dao.ArchiveMetadataDao
import com.mnemo.core.database.entity.ArchiveMetadataEntity
import com.mnemo.core.model.cloud.ArchiveMetadataRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Account-isolated SQLCipher repository managing Mnemo's compact local Cloudflare archive index.
 */
class RoomArchiveMetadataRepository(
    private val dao: ArchiveMetadataDao
) {
    suspend fun upsert(record: ArchiveMetadataRecord) {
        MnemoDatabase.withOperation {
            dao.upsert(ArchiveMetadataEntity.fromDomainModel(record))
        }
    }

    suspend fun getById(memoryId: String): ArchiveMetadataRecord? {
        return MnemoDatabase.withOperation {
            dao.getById(memoryId)?.toDomainModel()
        }
    }

    suspend fun getAllForAccount(accountId: String, limit: Int = 200): List<ArchiveMetadataRecord> {
        return MnemoDatabase.withOperation {
            dao.getAllForAccount(accountId, limit).map { it.toDomainModel() }
        }
    }

    fun observeForAccount(accountId: String): Flow<List<ArchiveMetadataRecord>> {
        return dao.observeForAccount(accountId).map { list -> list.map { it.toDomainModel() } }
    }

    suspend fun getPendingOrFailedForAccount(accountId: String, limit: Int = 50): List<ArchiveMetadataRecord> {
        return MnemoDatabase.withOperation {
            dao.getPendingOrFailedForAccount(accountId, limit).map { it.toDomainModel() }
        }
    }

    suspend fun searchLocalIndex(accountId: String, query: String, limit: Int = 30): List<ArchiveMetadataRecord> {
        val tokens = query.lowercase()
            .split(Regex("[^\\p{L}\\p{N}_]+"))
            .filter { it.length >= 2 }
            .distinct()
            .take(5)
        if (tokens.isEmpty()) return emptyList()

        return MnemoDatabase.withOperation {
            val found = LinkedHashMap<String, ArchiveMetadataRecord>()
            for (tok in tokens) {
                dao.searchLocalIndex(accountId, tok, limit).forEach { row ->
                    found.putIfAbsent(row.memoryId, row.toDomainModel())
                }
            }
            found.values.take(limit)
        }
    }

    suspend fun searchLocalIndexByDateRange(
        accountId: String,
        startMs: Long,
        endMs: Long,
        limit: Int = 50
    ): List<ArchiveMetadataRecord> {
        return MnemoDatabase.withOperation {
            dao.searchLocalIndexByDateRange(accountId, startMs, endMs, limit).map { it.toDomainModel() }
        }
    }

    suspend fun getPendingRemoteDeletions(accountId: String, limit: Int = 50): List<ArchiveMetadataRecord> {
        return MnemoDatabase.withOperation {
            dao.getPendingRemoteDeletions(accountId, limit).map { it.toDomainModel() }
        }
    }

    suspend fun markPendingRemoteDelete(memoryId: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        return MnemoDatabase.withOperation {
            dao.markPendingRemoteDelete(memoryId, nowMs) > 0
        }
    }

    suspend fun sumSyncedBytesForAccount(accountId: String): Long {
        return MnemoDatabase.withOperation { dao.sumSyncedBytesForAccount(accountId) }
    }

    suspend fun countSyncedForAccount(accountId: String): Int {
        return MnemoDatabase.withOperation { dao.countSyncedForAccount(accountId) }
    }

    suspend fun countPendingOrFailedForAccount(accountId: String): Int {
        return MnemoDatabase.withOperation { dao.countPendingOrFailedForAccount(accountId) }
    }

    suspend fun sumReclaimedLocalBytesForAccount(accountId: String): Long {
        return MnemoDatabase.withOperation { dao.sumReclaimedLocalBytesForAccount(accountId) }
    }

    suspend fun markLocalPayloadPruned(
        memoryId: String,
        accountId: String,
        prunedAt: Long,
        originalBytes: Long
    ): Boolean {
        return MnemoDatabase.withOperation {
            dao.markLocalPayloadPruned(memoryId, accountId, prunedAt, originalBytes) > 0
        }
    }

    suspend fun deleteForAccount(memoryId: String, accountId: String): Boolean {
        return MnemoDatabase.withOperation {
            dao.deleteForAccount(memoryId, accountId) > 0
        }
    }

    suspend fun clearForAccount(accountId: String): Int {
        return MnemoDatabase.withOperation {
            dao.clearForAccount(accountId)
        }
    }
}
