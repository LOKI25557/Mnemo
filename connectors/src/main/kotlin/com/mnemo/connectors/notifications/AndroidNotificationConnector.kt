package com.mnemo.connectors.notifications

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.connector.NotificationsConnector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Concrete notification message connector with persistent encrypted DB hooks,
 * allowlist/denylist package filtering, sensitive OTP/banking exclusion,
 * and SHA-256 deduplication.
 */
class AndroidNotificationConnector(
    private val context: Context,
    private val onPersistMemory: (suspend (MemoryItem) -> Unit)? = null,
    private val onLoadPersisted: (suspend (Int) -> List<MemoryItem>)? = null,
    private val onSearchPersisted: (suspend (String) -> List<MemoryItem>)? = null,
    private val onDeletePersisted: (suspend () -> Int)? = null,
    private val onDeletePersistedById: (suspend (String) -> Boolean)? = null
) : NotificationsConnector {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val capturedMessages = CopyOnWriteArrayList<MemoryItem>()
    private val seenHashes = Collections.synchronizedSet(LinkedHashSet<String>())

    @Volatile
    private var filterConfig: NotificationFilterConfig = NotificationFilterConfig()

    override suspend fun hasPermission(): Boolean {
        return NotificationManagerCompat.getEnabledListenerPackages(context)
            .contains(context.packageName)
    }

    fun updateFilterConfig(config: NotificationFilterConfig) {
        filterConfig = config
    }

    fun getFilterConfig(): NotificationFilterConfig = filterConfig

    override suspend fun getRecentMessages(limit: Int): List<MemoryItem> {
        val persisted = try {
            onLoadPersisted?.invoke(limit).orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
        val merged = (capturedMessages + persisted)
            .distinctBy { it.id }
            .sortedByDescending { it.timestamp }
        return merged.take(limit)
    }

    override suspend fun searchMessages(query: String): List<MemoryItem> =
        searchMessagesInRange(query, startTimeMs = null, endTimeMs = null)

    override suspend fun searchMessagesInRange(
        query: String,
        startTimeMs: Long?,
        endTimeMs: Long?,
        limit: Int
    ): List<MemoryItem> {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank() && startTimeMs == null && endTimeMs == null) return emptyList()

        val persisted = try {
            if (cleanQuery.isBlank()) {
                onLoadPersisted?.invoke(250).orEmpty()
            } else {
                onSearchPersisted?.invoke(cleanQuery).orEmpty()
            }
        } catch (_: Exception) {
            emptyList()
        }
        val localMatches = if (cleanQuery.isBlank()) {
            capturedMessages.toList()
        } else {
            capturedMessages.filter {
                it.title.contains(cleanQuery, ignoreCase = true) ||
                    it.content.contains(cleanQuery, ignoreCase = true) ||
                    (it.personName?.contains(cleanQuery, ignoreCase = true) == true)
            }
        }
        return (localMatches + persisted)
            .distinctBy { it.id }
            .filter { item ->
                val afterStart = startTimeMs == null || item.timestamp >= startTimeMs
                val beforeEnd = endTimeMs == null || item.timestamp <= endTimeMs
                afterStart && beforeEnd
            }
            .sortedByDescending { it.timestamp }
            .take(limit)
    }

    /**
     * Called by [NotificationListenerService] when a new notification is posted.
     * Applies package allowlist/denylist, sensitive OTP/banking exclusion, deduplication,
     * and persists accepted entries into encrypted memory storage.
     */
    fun recordNotification(
        id: String,
        sender: String,
        text: String,
        pkg: String,
        timestampMs: Long = System.currentTimeMillis(),
        appLabel: String = pkg
    ): Boolean {
        val decision = NotificationFilterPolicy.evaluate(
            packageName = pkg,
            title = sender,
            text = text,
            config = filterConfig
        )
        if (decision is NotificationFilterDecision.Reject) {
            return false
        }

        val dedupHash = NotificationFilterPolicy.computeDedupHash(pkg, sender, text)
        synchronized(seenHashes) {
            if (!seenHashes.add(dedupHash)) {
                return false
            }
            if (seenHashes.size > 500) {
                val oldest = seenHashes.firstOrNull()
                if (oldest != null) seenHashes.remove(oldest)
            }
        }

        val category = NotificationFilterPolicy.classifyCategory(pkg, sender, text)
        val item = MemoryItem(
            id = "notif_${dedupHash.take(16)}_$id",
            sourceType = DataSourceType.MESSAGE,
            title = sender,
            content = text,
            personName = sender,
            timestamp = timestampMs,
            sourceUri = "package:$pkg",
            metadata = mapOf(
                "package" to pkg,
                "appLabel" to appLabel,
                "category" to category.name,
                "sha256" to dedupHash,
                "origin" to "notification"
            )
        )
        capturedMessages.add(0, item)
        if (capturedMessages.size > 200) {
            capturedMessages.removeAt(capturedMessages.lastIndex)
        }

        onPersistMemory?.let { persist ->
            scope.launch {
                try {
                    persist(item)
                } catch (_: Exception) {}
            }
        }
        return true
    }

    suspend fun removeMessage(id: String): Boolean {
        capturedMessages.removeAll { it.id == id }
        return try {
            onDeletePersistedById?.invoke(id) ?: true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun clearCapturedMessages(): Int {
        val count = capturedMessages.size
        capturedMessages.clear()
        synchronized(seenHashes) { seenHashes.clear() }
        val dbDeleted = try {
            onDeletePersisted?.invoke() ?: 0
        } catch (_: Exception) {
            0
        }
        return maxOf(count, dbDeleted)
    }
}
