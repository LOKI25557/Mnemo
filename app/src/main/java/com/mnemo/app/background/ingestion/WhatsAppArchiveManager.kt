package com.mnemo.app.background.ingestion

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.repository.EmbeddingRepository
import com.mnemo.core.model.repository.MemoryRepository
import com.mnemo.core.model.security.AuditLogger
import com.mnemo.intelligence.ingestion.WhatsAppChatParser
import com.mnemo.intelligence.ingestion.WhatsAppParsePreview
import java.util.UUID

data class WhatsAppArchiveInfo(
    val archiveId: String,
    val chatName: String,
    val chunkCount: Int,
    val participants: List<String>,
    val latestTimestampMs: Long
)

data class WhatsAppImportSummary(
    val archiveId: String,
    val chatName: String,
    val parsedMessages: Int,
    val insertedChunks: Int,
    val skippedDuplicates: Int
)

/**
 * Manages importing, previewing, listing, deduplicating, and deleting WhatsApp exported chats.
 */
class WhatsAppArchiveManager(
    private val context: Context? = null,
    private val memoryRepository: MemoryRepository,
    private val embeddingRepository: EmbeddingRepository? = null,
    private val auditLogger: AuditLogger? = null,
    private val onItemsIngested: (suspend (List<MemoryItem>) -> Unit)? = null
) {

    fun parsePreviewFromUri(uri: Uri, overrideChatName: String? = null): WhatsAppParsePreview? {
        val resolver = context?.contentResolver ?: return null
        val displayName = overrideChatName?.takeIf { it.isNotBlank() } ?: resolveFileName(uri)
        val chatName = displayName
            .removeSuffix(".txt")
            .removePrefix("WhatsApp Chat with ")
            .ifBlank { "WhatsApp Chat" }
        val text = try {
            resolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: return null
        } catch (_: Exception) {
            return null
        }
        return WhatsAppChatParser.parsePreview(rawText = text, chatName = chatName)
    }

    fun parsePreviewFromText(rawText: String, chatName: String = "Shared Chat"): WhatsAppParsePreview {
        return WhatsAppChatParser.parsePreview(rawText = rawText, chatName = chatName)
    }

    suspend fun importPreview(
        preview: WhatsAppParsePreview,
        sourceUri: String = "whatsapp://export"
    ): WhatsAppImportSummary {
        val archiveId = UUID.randomUUID().toString().take(12)
        val candidateItems = WhatsAppChatParser.toMemoryItems(
            preview = preview,
            archiveId = archiveId,
            sourceUri = sourceUri
        )
        if (candidateItems.isEmpty()) {
            return WhatsAppImportSummary(archiveId, preview.chatName, preview.parsedMessages, 0, 0)
        }

        val existingHashes = memoryRepository.getBySource(DataSourceType.MESSAGE, limit = 5000)
            .mapNotNull { it.metadata["sha256"] }
            .toHashSet()

        val uniqueItems = candidateItems.filter { item ->
            val hash = item.metadata["sha256"]
            hash == null || existingHashes.add(hash)
        }
        val skipped = candidateItems.size - uniqueItems.size

        if (uniqueItems.isNotEmpty()) {
            memoryRepository.insertAll(uniqueItems)
            onItemsIngested?.invoke(uniqueItems)
            auditLogger?.logAccess(
                sourceType = DataSourceType.MESSAGE,
                action = "IMPORT_WHATSAPP",
                details = "Imported ${uniqueItems.size} chunks (${preview.parsedMessages} messages) from '${preview.chatName}'"
            )
        }

        return WhatsAppImportSummary(
            archiveId = archiveId,
            chatName = preview.chatName,
            parsedMessages = preview.parsedMessages,
            insertedChunks = uniqueItems.size,
            skippedDuplicates = skipped
        )
    }

    suspend fun listImportedArchives(): List<WhatsAppArchiveInfo> {
        val waMemories = memoryRepository.getBySource(DataSourceType.MESSAGE, limit = 5000)
            .filter { it.metadata["origin"] == "whatsapp_export" && !it.metadata["archiveId"].isNullOrBlank() }

        return waMemories.groupBy { it.metadata["archiveId"]!! }
            .map { (archiveId, items) ->
                val chatName = items.firstOrNull()?.metadata?.get("chatName") ?: "WhatsApp Chat"
                val participants = items
                    .flatMap { it.metadata["participants"].orEmpty().split(",") }
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .distinct()
                WhatsAppArchiveInfo(
                    archiveId = archiveId,
                    chatName = chatName,
                    chunkCount = items.size,
                    participants = participants,
                    latestTimestampMs = items.maxOfOrNull { it.timestamp } ?: 0L
                )
            }
            .sortedByDescending { it.latestTimestampMs }
    }

    suspend fun deleteArchive(archiveId: String): Int {
        val matching = memoryRepository.getBySource(DataSourceType.MESSAGE, limit = 5000)
            .filter { it.metadata["archiveId"] == archiveId }
        for (item in matching) {
            embeddingRepository?.deleteByMemoryId(item.id)
        }
        val deleted = memoryRepository.deleteByMetadata("archiveId", archiveId)
        if (deleted > 0) {
            auditLogger?.logAccess(
                sourceType = DataSourceType.MESSAGE,
                action = "DELETE_WHATSAPP_ARCHIVE",
                details = "Deleted archive $archiveId ($deleted items)"
            )
        }
        return deleted
    }

    private fun resolveFileName(uri: Uri): String {
        val resolver = context?.contentResolver ?: return "WhatsApp Chat"
        try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && !cursor.isNull(idx)) {
                        return cursor.getString(idx)
                    }
                }
            }
        } catch (_: Exception) {}
        return uri.lastPathSegment?.substringAfterLast('/') ?: "WhatsApp Chat"
    }
}
