package com.mnemo.app.background.ingestion

import android.content.Context
import android.net.Uri
import com.mnemo.connectors.calendar.AndroidCalendarConnector
import com.mnemo.connectors.calls.AndroidCallLogConnector
import com.mnemo.connectors.contacts.AndroidContactsConnector
import com.mnemo.connectors.files.AndroidFilesConnector
import com.mnemo.core.database.dao.ConnectorSettingDao
import com.mnemo.core.database.entity.ConnectorSettingEntity
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.connector.CalendarConnector
import com.mnemo.core.model.connector.CallLogConnector
import com.mnemo.core.model.connector.ContactsConnector
import com.mnemo.core.model.connector.FilesConnector
import com.mnemo.core.model.privacy.PrivacyAction
import com.mnemo.core.model.privacy.SensitivityLevel
import com.mnemo.core.model.privacy.SyncState
import com.mnemo.core.model.repository.EmbeddingRepository
import com.mnemo.core.model.repository.MemoryRepository
import com.mnemo.core.model.security.AuditLogger
import com.mnemo.core.model.vault.PrivateVaultRecord
import com.mnemo.core.model.vault.PrivateVaultRepository
import com.mnemo.core.security.MnemoPrivacyShield

data class SyncResultSummary(
    val indexedCount: Int,
    val prunedFileCount: Int,
    val sourcesSynced: List<String>,
    val discardedCriticalCount: Int = 0,
    val privateVaultCount: Int = 0,
    val completedAtMs: Long = System.currentTimeMillis()
)

/**
 * Coordinates local memory indexing across authorized on-device connectors,
 * enforces [MnemoPrivacyShield] to discard CRITICAL secrets and route CONFIDENTIAL data
 * exclusively into [PrivateVaultRepository], updates semantic embeddings, and prunes stale URIs.
 */
class MemoryIngestionPipeline(
    private val context: Context? = null,
    private val memoryRepository: MemoryRepository,
    private val privateVaultRepository: PrivateVaultRepository? = null,
    private val privacyShield: MnemoPrivacyShield = MnemoPrivacyShield(),
    private val embeddingRepository: EmbeddingRepository? = null,
    private val connectorSettingDao: ConnectorSettingDao? = null,
    private val contactsConnector: ContactsConnector? = null,
    private val calendarConnector: CalendarConnector? = null,
    private val callLogConnector: CallLogConnector? = null,
    private val filesConnector: FilesConnector? = null,
    private val auditLogger: AuditLogger? = null,
    private val onItemsIndexed: (suspend (List<MemoryItem>) -> Unit)? = null
) {

    suspend fun ingestItems(items: List<MemoryItem>, sourceType: DataSourceType, action: String): Int {
        if (items.isEmpty()) return 0

        val generalItems = mutableListOf<MemoryItem>()
        val privateRecords = mutableListOf<PrivateVaultRecord>()
        var discardedCritical = 0

        for (item in items) {
            val evaluation = privacyShield.evaluateMemoryItem(item)
            val hash = item.metadata["content_hash"]?.takeIf { it.isNotBlank() }
                ?: MnemoPrivacyShield.computeContentHash(item.sourceType, item.title, item.content)

            when (evaluation.action) {
                PrivacyAction.DISCARD_SECRET -> {
                    discardedCritical++
                }
                PrivacyAction.STORE_PRIVATE_VAULT -> {
                    if (privateVaultRepository != null) {
                        privateRecords += PrivateVaultRecord(
                            id = item.id,
                            sourceType = item.sourceType,
                            title = item.title,
                            content = item.content,
                            personName = item.personName,
                            sourceUri = item.sourceUri,
                            sourcePackage = item.metadata["package"] ?: item.metadata["source_package"],
                            sensitivityLevel = evaluation.sensitivityLevel,
                            contentHash = hash,
                            createdAt = item.timestamp,
                            lastAccessedAt = item.indexedAt,
                            updatedAt = item.indexedAt,
                            metadata = item.metadata + mapOf(
                                "sensitivity_level" to evaluation.sensitivityLevel.name,
                                "content_hash" to hash
                            )
                        )
                    } else {
                        generalItems += item.copy(
                            metadata = item.metadata + mapOf(
                                "sensitivity_level" to evaluation.sensitivityLevel.name,
                                "cloud_eligible" to "false",
                                "user_approved_for_cloud" to "false",
                                "sync_state" to SyncState.LOCAL_ONLY.name,
                                "content_hash" to hash
                            )
                        )
                    }
                }
                PrivacyAction.STORE_TEMPORARY_LOCAL -> {
                    val approved = evaluation.allowCloudArchive &&
                        evaluation.sensitivityLevel == SensitivityLevel.CLOUD_ELIGIBLE
                    generalItems += item.copy(
                        metadata = item.metadata + mapOf(
                            "sensitivity_level" to evaluation.sensitivityLevel.name,
                            "cloud_eligible" to evaluation.allowCloudArchive.toString(),
                            "user_approved_for_cloud" to approved.toString(),
                            "sync_state" to if (approved) SyncState.LOCAL_ONLY.name else SyncState.NOT_APPROVED.name,
                            "content_hash" to hash
                        )
                    )
                }
            }
        }

        if (privateRecords.isNotEmpty()) {
            privateVaultRepository?.insertAll(privateRecords)
        }
        if (generalItems.isNotEmpty()) {
            memoryRepository.insertAll(generalItems)
            onItemsIndexed?.invoke(generalItems)
        }

        val acceptedTotal = generalItems.size + privateRecords.size
        auditLogger?.logAccess(
            sourceType = sourceType,
            action = action,
            details = "Indexed $acceptedTotal items (general=${generalItems.size}, vault=${privateRecords.size}, discardedSecrets=$discardedCritical)"
        )
        return acceptedTotal
    }

    suspend fun ingestDocumentUri(uri: Uri): MemoryItem? {
        val fileConnector = filesConnector as? AndroidFilesConnector ?: return null
        val item = fileConnector.ingestDocumentUri(uri) ?: return null
        ingestItems(listOf(item), DataSourceType.FILE, "INDEX_DOCUMENT_URI")
        return item
    }

    suspend fun ingestFolderUri(treeUri: Uri): List<MemoryItem> {
        val fileConnector = filesConnector as? AndroidFilesConnector ?: return emptyList()
        val items = fileConnector.ingestTreeUri(treeUri)
        ingestItems(items, DataSourceType.FILE, "INDEX_DOCUMENT_FOLDER")
        return items
    }

    suspend fun runPeriodicSync(): SyncResultSummary {
        val syncedSources = mutableListOf<String>()
        var totalIndexed = 0
        var prunedFiles = 0
        val now = System.currentTimeMillis()

        // 1. Contacts
        if (contactsConnector != null && contactsConnector.hasPermission()) {
            val contacts = (contactsConnector as? AndroidContactsConnector)?.getContacts(limit = 200)
                ?: emptyList()
            if (contacts.isNotEmpty()) {
                totalIndexed += ingestItems(contacts, DataSourceType.CONTACT, "SYNC_CONTACTS")
                syncedSources.add("contacts")
                updateConnectorSyncState("contacts", enabled = true, now = now)
            }
        }

        // 2. Calendar (past 14 days .. next 30 days)
        if (calendarConnector != null && calendarConnector.hasPermission()) {
            val start = now - 14L * 24 * 60 * 60 * 1000
            val end = now + 30L * 24 * 60 * 60 * 1000
            val events = (calendarConnector as? AndroidCalendarConnector)?.getEvents(start, end)
                ?: calendarConnector.getEvents(start, end)
            if (events.isNotEmpty()) {
                totalIndexed += ingestItems(events, DataSourceType.CALENDAR, "SYNC_CALENDAR")
                syncedSources.add("calendar")
                updateConnectorSyncState("calendar", enabled = true, now = now)
            }
        }

        // 3. Call Logs
        if (callLogConnector != null && callLogConnector.hasPermission()) {
            val calls = (callLogConnector as? AndroidCallLogConnector)?.getRecentCalls(limit = 50)
                ?: callLogConnector.getRecentCalls(limit = 50)
            if (calls.isNotEmpty()) {
                totalIndexed += ingestItems(calls, DataSourceType.CALL_LOG, "SYNC_CALL_LOG")
                syncedSources.add("call_log")
                updateConnectorSyncState("call_log", enabled = true, now = now)
            }
        }

        // 4. Re-check SAF document URIs and remove revoked/inaccessible items
        val androidFiles = filesConnector as? AndroidFilesConnector
        if (androidFiles != null && context != null) {
            val safItems = memoryRepository.getBySource(DataSourceType.FILE, limit = 1000)
                .filter { it.sourceUri.startsWith("content://") && it.id.startsWith("saf_doc_") }
            for (doc in safItems) {
                if (!androidFiles.isUriAccessible(doc.sourceUri)) {
                    if (memoryRepository.deleteById(doc.id)) {
                        embeddingRepository?.deleteByMemoryId(doc.id)
                        prunedFiles++
                    }
                }
            }
            updateConnectorSyncState("files", enabled = true, now = now)
            syncedSources.add("files")
        }

        return SyncResultSummary(
            indexedCount = totalIndexed,
            prunedFileCount = prunedFiles,
            sourcesSynced = syncedSources,
            completedAtMs = now
        )
    }

    private suspend fun updateConnectorSyncState(id: String, enabled: Boolean, now: Long) {
        val dao = connectorSettingDao ?: return
        try {
            val existing = dao.getById(id)
            if (existing != null) {
                dao.upsert(existing.copy(enabled = enabled, lastSyncAt = now, lastError = null))
            } else {
                dao.upsert(ConnectorSettingEntity(connectorId = id, enabled = enabled, lastSyncAt = now))
            }
        } catch (_: Exception) {}
    }
}
