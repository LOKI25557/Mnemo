package com.mnemo.core.database.security

import com.mnemo.core.database.MnemoDatabase
import com.mnemo.core.database.dao.AuditLogDao
import com.mnemo.core.database.entity.AuditLogEntity
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.security.AuditLogger
import com.mnemo.core.model.security.AuditRecord
import java.util.UUID

/**
 * Room/SQLCipher-backed [AuditLogger] storing access events in encrypted local storage.
 */
class PersistentAuditLogger(
    private val auditLogDao: AuditLogDao,
    private val maxStoredEntries: Int = 2000
) : AuditLogger {

    override suspend fun logAccess(
        sourceType: DataSourceType,
        action: String,
        details: String
    ) {
        val record = AuditRecord(
            id = UUID.randomUUID().toString(),
            timestamp = System.currentTimeMillis(),
            sourceType = sourceType,
            action = action,
            details = details
        )
        MnemoDatabase.withOperation {
            auditLogDao.insert(AuditLogEntity.fromDomainModel(record))
            if (auditLogDao.count() > maxStoredEntries) {
                val recent = auditLogDao.getRecent(maxStoredEntries)
                val cutoff = recent.lastOrNull()?.timestamp
                if (cutoff != null) {
                    auditLogDao.deleteOlderThan(cutoff)
                }
            }
        }
    }

    override suspend fun getRecentAuditRecords(limit: Int): List<AuditRecord> {
        return MnemoDatabase.withOperation {
            auditLogDao.getRecent(limit).map { it.toDomainModel() }
        }
    }

    suspend fun clearAll(): Int {
        return MnemoDatabase.withOperation {
            auditLogDao.deleteAll()
        }
    }
}
