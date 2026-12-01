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
    private val dateParser: RelativeDateParser = RelativeDateParser()
) {

    suspend fun processQuery(query: String): AssistantResult {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) {
            return AssistantResult.success(
                message = "Please specify what you are looking for (e.g. \"Find Rahul's number\", \"Show tomorrow's events\").",
                sources = emptyList()
            )
        }

        val command = parser.parse(cleanQuery)

        if (router != null && command.intent != AssistantIntent.UNKNOWN) {
            val toolResult = router.routeAndExecute(command)
            if (toolResult.isSuccess || toolResult.error?.code == "PERMISSION_DENIED" || toolResult.requiresConfirmation) {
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
                return fallbackResult
            }
        }

        return buildSourceLinkedAnswer(cleanQuery, rankedItems)
    }

    /**
     * Combines FTS4 keyword search, local semantic embedding similarity, fuzzy multi-field scoring,
     * and relative date window matching into a deterministic unified ranking.
     */
    suspend fun retrieveAndRank(query: String, limit: Int = 10): List<MemoryItem> {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return emptyList()

        val dateRange = dateParser.extractDateRange(cleanQuery)
        val ftsCandidates = memoryRepository.search(cleanQuery, limit = limit * 3)
        val ftsRanks = ftsCandidates.mapIndexed { idx, item -> item.id to idx }.toMap()

        val semanticHits = try {
            embeddingIndexManager?.semanticSearch(cleanQuery, limit = limit * 3).orEmpty()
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

        // If a relative date query matched nothing via keyword/vector, pull recent records inside window
        if (candidateMap.isEmpty() && dateRange != null) {
            memoryRepository.getAll(limit = 300)
                .filter { it.timestamp in dateRange.startMs..dateRange.endMs }
                .take(limit)
                .forEach { candidateMap[it.id] = it }
        }

        val combinedPool = candidateMap.values.toList()
        if (combinedPool.isEmpty()) return emptyList()

        val fuzzyScores = fuzzyEngine.matchAndRankMultiField(
            query = cleanQuery,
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
            val dateBoost = if (dateRange != null && item.timestamp in dateRange.startMs..dateRange.endMs) 0.35f else 0f

            val total = (fuzzyScore * 0.42f) + (semanticScore * 0.38f) + (ftsScore * 0.25f) + dateBoost
            item to total
        }.sortedWith(
            compareByDescending<Pair<MemoryItem, Float>> { it.second }
                .thenByDescending { it.first.timestamp }
        )

        val aboveNoise = scored.filter { it.second >= 0.20f }
        return (if (aboveNoise.isNotEmpty()) aboveNoise else scored)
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

        val sources = items.map { toSourceReference(it) }

        val summary = buildString {
            append("Found ${items.size} grounded result(s) for \"$query\":\n\n")
            items.take(3).forEachIndexed { index, item ->
                append("${index + 1}. ")
                if (!item.personName.isNullOrBlank()) {
                    append("${item.personName} — ")
                }
                append("${item.title}: ${item.content.take(150)}\n")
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
