package com.mnemo.intelligence.retrieval

import com.mnemo.core.model.AssistantCommand
import com.mnemo.core.model.AssistantIntent
import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.SourceReference
import com.mnemo.core.model.repository.MemoryRepository
import com.mnemo.intelligence.context.RelativeDateParser
import com.mnemo.intelligence.intent.RuleBasedCommandParser
import com.mnemo.intelligence.matching.FuzzyMatchEngine
import com.mnemo.intelligence.router.ToolRouter
import com.mnemo.intelligence.semantic.EmbeddingIndexManager

/**
 * Orchestrates multi-source local retrieval across FTS4 memory records, semantic vector
 * embeddings, fuzzy matching, relative date filtering, and active system connectors.
 */
class RetrievalOrchestrator(
    private val memoryRepository: MemoryRepository,
    private val parser: RuleBasedCommandParser = RuleBasedCommandParser(),
    private val router: ToolRouter? = null,
    private val fuzzyEngine: FuzzyMatchEngine = FuzzyMatchEngine(),
    private val embeddingIndexManager: EmbeddingIndexManager? = null,
    private val dateParser: RelativeDateParser = RelativeDateParser(),
    private val multiSourceSearchProvider: (suspend (query: String, keywords: List<String>) -> List<MemoryItem>)? = null,
    private val archiveSearchProvider: (suspend (query: String, keywords: List<String>) -> Pair<List<MemoryItem>, List<String>>)? = null,
    private val archiveByDateRangeProvider: (suspend (startMs: Long, endMs: Long) -> Pair<List<MemoryItem>, List<String>>)? = null
) {

    suspend fun processQuery(query: String): AssistantResult {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) {
            return AssistantResult.success(
                message = "Please specify what you are looking for (e.g. \"Find Rahul's number\", \"Show tomorrow's events\").",
                sources = emptyList()
            )
        }

        val tWall = System.currentTimeMillis()
        val tNanos = System.nanoTime()
        var succeeded = false
        var errCat = "NONE"
        return try {
            val command = parser.parse(cleanQuery)

            if (router != null && command.intent != AssistantIntent.UNKNOWN) {
                val toolResult = router.routeAndExecute(command)
                if (toolResult.isSuccess || toolResult.error?.code == "PERMISSION_DENIED" || toolResult.requiresConfirmation) {
                    succeeded = toolResult.isSuccess || toolResult.requiresConfirmation
                    if (!succeeded) errCat = toolResult.error?.code ?: "TOOL_FAILED"
                    return toolResult
                }
            }

            val rankedItems = retrieveAndRank(cleanQuery)

            if (rankedItems.isEmpty() && router != null && command.intent == AssistantIntent.UNKNOWN) {
                val fallbackContactCmd = AssistantCommand(
                    rawQuery = cleanQuery,
                    intent = AssistantIntent.FIND_CONTACT,
                    arguments = mapOf("query" to cleanQuery),
                    confidenceScore = 0.5f
                )
                val fallbackResult = router.routeAndExecute(fallbackContactCmd)
                if (fallbackResult.isSuccess && fallbackResult.sources.isNotEmpty()) {
                    succeeded = true
                    return fallbackResult
                }
            }

            val ans = buildSourceLinkedAnswer(cleanQuery, rankedItems)
            succeeded = ans.isSuccess
            ans
        } catch (t: Throwable) {
            errCat = t.javaClass.simpleName
            throw t
        } finally {
            com.mnemo.core.model.telemetry.MnemoTelemetry.record(
                operationName = "LOCAL_MEMORY_SEARCH",
                eventType = com.mnemo.core.model.telemetry.TelemetryEventType.LOCAL_OPERATION,
                startedAtWallMs = tWall,
                startedNanos = tNanos,
                success = succeeded,
                errorCategory = errCat
            )
        }
    }

    /**
     * Combines FTS4 keyword search, local semantic embedding similarity, fuzzy multi-field scoring,
     * and relative date window matching into a deterministic unified ranking.
     */
    suspend fun retrieveAndRank(query: String, limit: Int = 15): List<MemoryItem> {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return emptyList()

        val stopTokens = setOf("a", "an", "the", "my", "your", "our", "of", "to", "for", "in", "on", "at", "by", "from", "find", "show", "get", "search", "all", "similar", "about", "me", "related", "examples")
        val meaningfulTokens = cleanQuery.lowercase()
            .split(Regex("[^\\p{L}\\p{N}_]+"))
            .filter { it.length >= 2 && it !in stopTokens }
            .distinct()
        val effectiveQuery = meaningfulTokens.joinToString(" ").ifBlank { cleanQuery }

        val dateRange = dateParser.extractDateRange(cleanQuery)
        val ftsCandidates = memoryRepository.search(effectiveQuery, limit = limit * 3)
        val ftsRanks = ftsCandidates.mapIndexed { idx, item -> item.id to idx }.toMap()

        val semanticHits = try {
            embeddingIndexManager?.semanticSearch(effectiveQuery, limit = limit * 3).orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
        val semanticById = semanticHits.associateBy { it.memoryId }

        val candidateMap = LinkedHashMap<String, MemoryItem>()
        ftsCandidates.forEach { candidateMap[it.id] = it }
        for (hit in semanticHits) {
            if (!candidateMap.containsKey(hit.memoryId)) {
                memoryRepository.getById(hit.memoryId)?.let { candidateMap[it.id] = it }
            }
        }

        // Pull fuzzy-similar records from all stored memories so partial/typo queries find related items
        if (candidateMap.size < limit) {
            val allStored = runCatching { memoryRepository.getAll(limit = 400) }.getOrDefault(emptyList())
            if (allStored.isNotEmpty()) {
                fuzzyEngine.matchAndRankMultiField(
                    query = effectiveQuery,
                    items = allStored,
                    minScoreThreshold = 0.50f,
                    fieldSelectors = mapOf(
                        "title" to { it.title },
                        "content" to { it.content },
                        "personName" to { it.personName ?: "" }
                    )
                ).forEach { match ->
                    candidateMap.putIfAbsent(match.item.id, match.item)
                }
            }
        }

        // Cross-source search across Contacts, Private Vault, Calls, Messages, Calendar, Files, Photos, Emails, Apps
        val externalIds = LinkedHashSet<String>()
        val provider = multiSourceSearchProvider
        if (provider != null) {
            val externalMatches = runCatching {
                provider.invoke(effectiveQuery, meaningfulTokens)
            }.getOrDefault(emptyList())
            externalMatches.forEach { item ->
                externalIds.add(item.id)
                candidateMap.putIfAbsent(item.id, item)
            }
        }

        // Local Archive Index lookup -> on-demand encrypted Cloudflare D1 fetch & local decryption (Hybrid)
        val archiver = archiveSearchProvider
        if (archiver != null) {
            val (archivedItems, offlineNotices) = runCatching {
                archiver.invoke(effectiveQuery, meaningfulTokens)
            }.getOrDefault(emptyList<MemoryItem>() to emptyList())
            archivedItems.forEach { item ->
                externalIds.add(item.id)
                candidateMap.putIfAbsent(item.id, item)
            }
            if (archivedItems.isEmpty() && offlineNotices.isNotEmpty()) {
                offlineNotices.forEachIndexed { idx, notice ->
                    val noticeId = "archive_notice_${idx}_${effectiveQuery.hashCode()}"
                    externalIds.add(noticeId)
                    candidateMap.putIfAbsent(
                        noticeId,
                        MemoryItem(
                            id = noticeId,
                            sourceType = com.mnemo.core.model.DataSourceType.FILE,
                            title = "Archived in Cloudflare D1 (Offline)",
                            content = notice,
                            timestamp = System.currentTimeMillis()
                        )
                    )
                }
            }
        }

        // Historical natural-language date-range retrieval: local storage FIRST, then opaque ID archive lookup
        if (dateRange != null) {
            memoryRepository.getAll(limit = 500)
                .filter { it.timestamp in dateRange.startMs..dateRange.endMs }
                .forEach { item ->
                    externalIds.add(item.id)
                    candidateMap.putIfAbsent(item.id, item)
                }

            val dateArchiver = archiveByDateRangeProvider
            if (dateArchiver != null) {
                val (dateArchivedItems, dateOfflineNotices) = runCatching {
                    dateArchiver.invoke(dateRange.startMs, dateRange.endMs)
                }.getOrDefault(emptyList<MemoryItem>() to emptyList())
                dateArchivedItems.forEach { item ->
                    externalIds.add(item.id)
                    candidateMap.putIfAbsent(item.id, item)
                }
                if (dateOfflineNotices.isNotEmpty()) {
                    dateOfflineNotices.forEachIndexed { idx, notice ->
                        val noticeId = "archive_date_notice_${idx}_${dateRange.startMs}"
                        externalIds.add(noticeId)
                        candidateMap.putIfAbsent(
                            noticeId,
                            MemoryItem(
                                id = noticeId,
                                sourceType = com.mnemo.core.model.DataSourceType.FILE,
                                title = "Archived in Cloudflare D1 (Offline)",
                                content = notice,
                                timestamp = dateRange.startMs
                            )
                        )
                    }
                }
            }
        }

        val combinedPool = candidateMap.values.toList()
        if (combinedPool.isEmpty()) return emptyList()

        val fuzzyScores = fuzzyEngine.matchAndRankMultiField(
            query = effectiveQuery,
            items = combinedPool,
            minScoreThreshold = 0.0f,
            fieldSelectors = mapOf(
                "title" to { it.title },
                "content" to { it.content },
                "personName" to { it.personName ?: "" }
            )
        ).associate { it.item.id to it.score }

        val scored = combinedPool.map { item ->
            val ftsRank = ftsRanks[item.id]
            val ftsScore = if (ftsRank != null) 1.0f / (1.0f + ftsRank * 0.25f) else 0f
            val semanticScore = (semanticById[item.id]?.similarity ?: 0f).coerceAtLeast(0f)
            val fuzzyScore = fuzzyScores[item.id] ?: 0f
            val haystack = "${item.title} ${item.content} ${item.personName.orEmpty()}".lowercase()
            val tokenOverlap = if (meaningfulTokens.isEmpty()) 0f else {
                meaningfulTokens.count { tok -> haystack.contains(tok) }.toFloat() / meaningfulTokens.size
            }
            val externalFloor = if (item.id in externalIds) 0.24f else 0f
            val connectorBoost = item.metadata["matchScore"]?.toFloatOrNull()?.times(0.55f) ?: 0f
            val dateBoost = if (dateRange != null && item.timestamp in dateRange.startMs..dateRange.endMs) 0.35f else 0f

            val total = maxOf(
                (fuzzyScore * 0.42f) + (tokenOverlap * 0.28f) + (semanticScore * 0.35f) + (ftsScore * 0.25f) + dateBoost,
                connectorBoost,
                externalFloor + (tokenOverlap * 0.25f) + (fuzzyScore * 0.20f)
            )
            val passed = total >= 0.24f && (
                tokenOverlap > 0f ||
                    fuzzyScore >= 0.45f ||
                    semanticScore >= 0.35f ||
                    dateBoost > 0f ||
                    connectorBoost >= 0.25f
                )
            Triple(item, total, passed)
        }.filter { it.third }
            .sortedWith(
                compareByDescending<Triple<MemoryItem, Float, Boolean>> { it.second }
                    .thenByDescending { it.first.timestamp }
            )

        return scored
            .take(limit)
            .map { it.first }
    }

    fun buildSourceLinkedAnswer(query: String, items: List<MemoryItem>): AssistantResult {
        if (items.isEmpty()) {
            return AssistantResult.success(
                message = "I couldn't find any local information matching \"$query\".",
                sources = emptyList()
            )
        }

        if (items.size >= 2) {
            val fuzzyResults = fuzzyEngine.matchAndRankMultiField(
                query = query,
                items = items,
                minScoreThreshold = 0.30f,
                fieldSelectors = mapOf(
                    "title" to { it.title },
                    "content" to { it.content },
                    "personName" to { it.personName ?: "" }
                )
            )

            if (fuzzyEngine.isAmbiguous(fuzzyResults, ambiguityMargin = 0.06f)) {
                val candidateList = items.take(3).mapIndexed { idx, it ->
                    "${idx + 1}. ${it.title} (${it.sourceType.name.lowercase().replace('_', ' ')})"
                }.joinToString("\n")

                return AssistantResult.confirmationRequired(
                    message = "I found multiple matching records with similar relevance. Which one did you mean?\n\n$candidateList",
                    sources = items.take(3).map { toSourceReference(it) },
                    data = items.take(3)
                )
            }
        }

        val sources = items.take(15).map { toSourceReference(it) }

        val summary = buildString {
            append("Found ${items.size} matching & similar record(s) for \"$query\":\n\n")
            items.take(8).forEachIndexed { index, item ->
                val badge = item.sourceType.name.lowercase().replace('_', ' ')
                append("${index + 1}. [$badge] ")
                if (!item.personName.isNullOrBlank() && !item.title.contains(item.personName!!, ignoreCase = true)) {
                    append("${item.personName} — ")
                }
                append("${item.title}: ${item.content.take(140)}\n")
            }
        }

        return AssistantResult.success(
            message = summary.trim(),
            sources = sources,
            data = items
        )
    }

    private fun toSourceReference(item: MemoryItem): SourceReference {
        return SourceReference(
            sourceType = item.sourceType,
            title = item.title,
            sourceUri = item.sourceUri ?: "memory://${item.id}",
            snippet = item.content.take(180)
        )
    }
}
