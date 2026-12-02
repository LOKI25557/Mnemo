package com.mnemo.intelligence.tools

import com.mnemo.core.model.AssistantError
import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.SourceReference
import com.mnemo.core.model.ToolParameter
import com.mnemo.core.model.connector.NotificationsConnector
import com.mnemo.core.model.repository.MemoryRepository
import com.mnemo.core.model.tool.MnemoTool
import com.mnemo.intelligence.context.RelativeDateParser
import java.util.Locale

/**
 * Tool for searching locally captured notifications, WhatsApp exports, and message memories
 * with relative date window support.
 */
class SearchMessagesTool(
    private val notificationsConnector: NotificationsConnector,
    private val dateParser: RelativeDateParser = RelativeDateParser(),
    private val memoryRepository: MemoryRepository? = null,
    private val privateMessagesProvider: (suspend (Int) -> List<MemoryItem>)? = null
) : MnemoTool {
    override val id: String = "tool.messages.search"
    override val name: String = "Search Messages"
    override val description: String = "Searches locally captured notifications, WhatsApp imports, and message history."
    override val parameters: List<ToolParameter> = listOf(
        ToolParameter(name = "query", type = "string", description = "Keyword or sender to search"),
        ToolParameter(name = "range", type = "string", description = "Optional relative time window", isRequired = false),
        ToolParameter(name = "rawQuery", type = "string", description = "Original user query", isRequired = false)
    )

    override suspend fun execute(arguments: Map<String, String>): AssistantResult {
        val rawArg = (arguments["query"] ?: "").trim()
        val genericMsgWords = setOf(
            "notification", "notifications", "message", "messages", "whatsapp", "chat", "chats",
            "texts", "text", "sms", "all", "recent", "latest", "load", "show", "fetch", "my",
            "summarize", "summary", "digest", "recap", "today", "today's", "todays"
        )
        val query = rawArg.lowercase(Locale.ROOT)
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() && it !in genericMsgWords }
            .joinToString(" ")
        val rawQuery = (arguments["rawQuery"] ?: arguments["range"] ?: rawArg).trim()
        val rawLower = rawQuery.lowercase(Locale.ROOT)
        val isSummaryQuery = rawLower.contains("summarize") ||
            rawLower.contains("summary") ||
            rawLower.contains("digest") ||
            rawLower.contains("recap")
        val hasNotifPerm = notificationsConnector.hasPermission()
        val dateRange = dateParser.extractDateRange(rawQuery)

        val liveResults = if (hasNotifPerm) {
            when {
                dateRange != null -> {
                    notificationsConnector.searchMessagesInRange(
                        query = query,
                        startTimeMs = dateRange.startMs,
                        endTimeMs = dateRange.endMs
                    )
                }
                query.isBlank() -> notificationsConnector.getRecentMessages(limit = 30)
                else -> notificationsConnector.searchMessages(query)
            }
        } else {
            emptyList()
        }

        val repoMessages = memoryRepository?.getBySource(DataSourceType.MESSAGE, limit = 250).orEmpty()
        val vaultMessages = runCatching { privateMessagesProvider?.invoke(250).orEmpty() }.getOrDefault(emptyList())
        val allPersistedMessages = (repoMessages + vaultMessages).distinctBy { it.id }

        fun matchesQuery(item: MemoryItem): Boolean =
            query.isBlank() ||
                item.title.contains(query, ignoreCase = true) ||
                item.content.contains(query, ignoreCase = true) ||
                (item.personName?.contains(query, ignoreCase = true) == true)

        val storedMessages: List<MemoryItem> = allPersistedMessages.filter { item ->
            val matchesDate = dateRange == null ||
                (item.timestamp >= dateRange.startMs && item.timestamp <= dateRange.endMs)
            matchesQuery(item) && matchesDate
        }

        var usedDateFallback = false
        var results = (liveResults + storedMessages)
            .distinctBy { it.id }
            .sortedByDescending { it.timestamp }
            .take(30)

        if (results.isEmpty() && isSummaryQuery && dateRange != null) {
            val fallbackLive = if (hasNotifPerm) {
                if (query.isBlank()) notificationsConnector.getRecentMessages(limit = 20)
                else notificationsConnector.searchMessages(query)
            } else emptyList()
            val fallbackStored = allPersistedMessages.filter(::matchesQuery)
            val fallbackCombined = (fallbackLive + fallbackStored)
                .distinctBy { it.id }
                .sortedByDescending { it.timestamp }
                .take(20)
            if (fallbackCombined.isNotEmpty()) {
                results = fallbackCombined
                usedDateFallback = true
            }
        }

        if (!hasNotifPerm && results.isEmpty()) {
            return AssistantResult.failure(
                message = "Notification access has not been granted and no WhatsApp chats are imported yet. Enable Notification Access in Settings or import a WhatsApp .txt export.",
                error = AssistantError.permissionDenied("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE", "Notification access missing")
            )
        }

        if (results.isEmpty()) {
            val historicalLimitation = if (dateRange != null && (dateRange.label.contains("month") || dateRange.label.contains("last week"))) {
                "\n\nNote: Android restricts third-party apps from reading historical SMS/WhatsApp notifications posted before Mnemo Notification Access was enabled. Only messages captured since enabling access (or imported via WhatsApp archive `.txt`) are searchable."
            } else {
                ""
            }
            val targetDesc = if (query.isNotBlank()) "'$query'" else (dateRange?.label ?: "recent activity")
            return AssistantResult.success(
                message = "No captured messages found for $targetDesc.$historicalLimitation",
                sources = emptyList()
            )
        }

        val sources = results.take(10).map {
            SourceReference(
                sourceType = DataSourceType.MESSAGE,
                title = it.title,
                sourceUri = it.sourceUri,
                snippet = it.content
            )
        }

        if (isSummaryQuery) {
            val grouped = results.groupBy { item ->
                item.personName?.takeIf { it.isNotBlank() }
                    ?: item.title.ifBlank { "Captured Message" }
            }
            val periodLabel = when {
                usedDateFallback && dateRange != null ->
                    "No messages captured specifically for ${dateRange.label}. Summary of ${results.size} recent message(s) across ${grouped.size} conversation(s):"
                dateRange != null ->
                    "${dateRange.label.replaceFirstChar { it.titlecase(Locale.ROOT) }}'s Messages Summary (${results.size} message(s) across ${grouped.size} conversation(s)):"
                else ->
                    "Messages Summary (${results.size} message(s) across ${grouped.size} conversation(s)):"
            }
            val summaryLines = grouped.entries.take(6).joinToString("\n") { (sender, msgs) ->
                val highlights = msgs.take(2).joinToString(" | ") { msg ->
                    msg.content.replace(Regex("\\s+"), " ").trim().take(120)
                }
                "• $sender (${msgs.size}): $highlights"
            }
            return AssistantResult.success(
                message = "$periodLabel\n\n$summaryLines",
                sources = sources,
                data = results
            )
        }

        val rangeSuffix = dateRange?.let { " (${it.label})" }.orEmpty()
        val header = if (query.isNotBlank()) {
            "Found ${results.size} message(s) mentioning '$query'$rangeSuffix:"
        } else {
            "Found ${results.size} captured message(s)$rangeSuffix:"
        }
        val body = results.take(5).mapIndexed { index, item ->
            "${index + 1}. ${item.title}: ${item.content.take(140)}"
        }.joinToString("\n")

        return AssistantResult.success(
            message = "$header\n\n$body",
            sources = sources,
            data = results
        )
    }
}
