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
            val existingById = memoryDao.getById(entity.id)
            val existingByHash = memoryDao.getByContentHash(entity.contentHash)
            val now = System.currentTimeMillis()
            val target = when {
                existingById != null && existingById.contentHash != entity.contentHash -> {
                    val resetEligibleAt = maxOf(entity.timestamp, now) + MIN_RETENTION_MS
                    entity.copy(
                        lastContentModifiedAt = now,
                        archiveEligibleAt = resetEligibleAt,
                        syncState = com.mnemo.core.model.privacy.SyncState.LOCAL_ONLY.name,
                        archivedAt = null,
                        version = existingById.version + 1
                    )
                }
                existingByHash != null && existingByHash.id != entity.id -> {
                    entity.copy(
                        id = existingByHash.id,
                        version = existingByHash.version + 1
                    )
                }
                else -> entity
            }
            memoryDao.insert(target)
        }
    }

    override suspend fun insertAll(items: List<MemoryItem>) {
        if (items.isEmpty()) return
        MnemoDatabase.withOperation {
            val now = System.currentTimeMillis()
            val entities = items.map { item ->
                val entity = MemoryEntity.fromDomainModel(item)
                val existingById = memoryDao.getById(entity.id)
                val existingByHash = memoryDao.getByContentHash(entity.contentHash)
                when {
                    existingById != null && existingById.contentHash != entity.contentHash -> {
                        val resetEligibleAt = maxOf(entity.timestamp, now) + MIN_RETENTION_MS
                        entity.copy(
                            lastContentModifiedAt = now,
                            archiveEligibleAt = resetEligibleAt,
                            syncState = com.mnemo.core.model.privacy.SyncState.LOCAL_ONLY.name,
                            archivedAt = null,
                            version = existingById.version + 1
                        )
                    }
                    existingByHash != null && existingByHash.id != entity.id -> {
                        entity.copy(id = existingByHash.id, version = existingByHash.version + 1)
                    }
                    else -> entity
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

            val combined = LinkedHashMap<String, MemoryItem>()

            // 1. High-precision AND-ed FTS4 prefix query
            val ftsQuery = buildFtsQuery(trimmed)
            if (ftsQuery.isNotEmpty()) {
                runCatching { memoryDao.searchFts(ftsQuery, limit) }
                    .getOrDefault(emptyList())
                    .forEach { combined[it.id] = it.toDomainModel() }
            }

            // 2. Broaden with OR FTS4 across meaningful tokens so partial/similar matches also appear
            if (combined.size < limit) {
                val orFtsQuery = buildOrFtsQuery(trimmed)
                if (orFtsQuery.isNotEmpty() && orFtsQuery != ftsQuery) {
                    runCatching { memoryDao.searchFts(orFtsQuery, limit) }
                        .getOrDefault(emptyList())
                        .forEach { combined.putIfAbsent(it.id, it.toDomainModel()) }
                }
            }

            // 3. Direct SQL LIKE fallback on full query and individual tokens for substrings/punctuation
            if (combined.size < limit) {
                memoryDao.searchSimple(trimmed, limit)
                    .forEach { combined.putIfAbsent(it.id, it.toDomainModel()) }
                val tokens = extractMeaningfulTokens(trimmed)
                for (tok in tokens.take(4)) {
                    if (combined.size >= limit) break
                    memoryDao.searchSimple(tok, limit)
                        .forEach { combined.putIfAbsent(it.id, it.toDomainModel()) }
                }
            }

            combined.values.take(limit)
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

    suspend fun getCloudApprovedPendingSync(
        nowMs: Long = System.currentTimeMillis(),
        limit: Int = 50
    ): List<com.mnemo.core.model.vault.TemporaryMemoryRecord> {
        return MnemoDatabase.withOperation {
            memoryDao.getCloudApprovedPendingSync(nowMs, limit).map { it.toTemporaryRecord() }
        }
    }

    suspend fun getAllCloudApprovedNotYetSynced(limit: Int = 100): List<com.mnemo.core.model.vault.TemporaryMemoryRecord> {
        return MnemoDatabase.withOperation {
            memoryDao.getAllCloudApprovedNotYetSynced(limit).map { it.toTemporaryRecord() }
        }
    }

    suspend fun countWaitingRetention(nowMs: Long = System.currentTimeMillis()): Int {
        return MnemoDatabase.withOperation {
            memoryDao.countWaitingRetention(nowMs)
        }
    }

    suspend fun getByTimestampRange(startMs: Long, endMs: Long, limit: Int = 100): List<MemoryItem> {
        return MnemoDatabase.withOperation {
            memoryDao.getByTimestampRange(startMs, endMs, limit).map { it.toDomainModel() }
        }
    }

    suspend fun getSyncedRetentionEligible(limit: Int = 100): List<com.mnemo.core.model.vault.TemporaryMemoryRecord> {
        return MnemoDatabase.withOperation {
            memoryDao.getSyncedRetentionEligible(limit).map { it.toTemporaryRecord() }
        }
    }

    suspend fun updateCloudSyncOutcome(
        id: String,
        syncState: com.mnemo.core.model.privacy.SyncState,
        archivedAt: Long?,
        attemptAt: Long = System.currentTimeMillis(),
        retryCount: Int = 0
    ): Boolean {
        return MnemoDatabase.withOperation {
            memoryDao.updateCloudSyncOutcome(id, syncState.name, archivedAt, attemptAt, retryCount) > 0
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
        const val MIN_RETENTION_MS = 7L * 24L * 60L * 60L * 1000L

        /**
         * Builds a safe FTS4 query from free-form user input.
         * Strips FTS operators/punctuation and uses AND-ed prefix tokens.
         */
        fun buildFtsQuery(rawQuery: String): String {
            val tokens = extractSearchTokens(rawQuery)
            if (tokens.isEmpty()) return ""
            return tokens.joinToString(" ") { token -> "${token}*" }
        }

        fun buildOrFtsQuery(rawQuery: String): String {
            val tokens = extractMeaningfulTokens(rawQuery)
            if (tokens.isEmpty()) return ""
            return tokens.joinToString(" OR ") { token -> "${token}*" }
        }

        private fun extractSearchTokens(rawQuery: String): List<String> {
            val normalized = rawQuery.replace(Regex("['’]s\\b", RegexOption.IGNORE_CASE), "")
            return normalized
                .split(Regex("[^\\p{L}\\p{N}_]+"))
                .map { it.trim().lowercase(java.util.Locale.ROOT) }
                .filter { it.isNotEmpty() }
                .distinct()
        }

        private fun extractMeaningfulTokens(rawQuery: String): List<String> {
            val stop = setOf("a", "an", "the", "my", "your", "our", "of", "to", "for", "in", "on", "at", "by", "from", "find", "show", "get", "search", "all", "similar")
            val all = extractSearchTokens(rawQuery)
            val filtered = all.filter { it.length >= 2 && it !in stop }
            return filtered.ifEmpty { all }
        }
    }
}
