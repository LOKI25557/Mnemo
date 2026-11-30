package com.mnemo.intelligence.retrieval

import com.mnemo.core.model.AssistantCommand
import com.mnemo.core.model.AssistantIntent
import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.SourceReference
import com.mnemo.core.model.repository.MemoryRepository
import com.mnemo.intelligence.intent.RuleBasedCommandParser
import com.mnemo.intelligence.matching.FuzzyMatchEngine
import com.mnemo.intelligence.matching.FuzzyMatchResult
import com.mnemo.intelligence.router.ToolRouter

/**
 * Orchestrates multi-source local retrieval across indexed memories and active connectors.
 *
 * Implements deterministic ranking, ambiguity detection, evidence-grounded synthesis,
 * and traceable source references for offline privacy-first operation.
 *
 * Implemented by Loki (Core Intelligence Lead).
 */
class RetrievalOrchestrator(
    private val memoryRepository: MemoryRepository,
    private val parser: RuleBasedCommandParser = RuleBasedCommandParser(),
    private val router: ToolRouter? = null,
    private val fuzzyEngine: FuzzyMatchEngine = FuzzyMatchEngine()
) {

    /**
     * Complete query execution pipeline:
     * 1. Parse intent and extract parameters.
     * 2. Route to specialized tools if applicable.
     * 3. Fallback or augment with local memory FTS + fuzzy ranking.
     * 4. Check for ambiguity and construct evidence-grounded response.
     */
    suspend fun processQuery(query: String): AssistantResult {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) {
            return AssistantResult.success(
                message = "Please specify what you are looking for (e.g. \"Find Rahul's number\", \"Show tomorrow's events\").",
                sources = emptyList()
            )
        }

        // 1. Intent recognition
        val command = parser.parse(cleanQuery)

        // 2. Specialized tool routing (if router provided and intent is recognized)
        if (router != null && command.intent != AssistantIntent.UNKNOWN) {
            val toolResult = router.routeAndExecute(command)
            // If the tool succeeded or encountered permission denial or requires clarification, return it
            if (toolResult.isSuccess || toolResult.error?.code == "PERMISSION_DENIED" || toolResult.requiresConfirmation) {
                return toolResult
            }
        }

        // 3. General local memory retrieval and fuzzy ranking
        val rankedItems = retrieveAndRank(cleanQuery)

        // 4. Contact fallback if memory search produced zero results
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
     * Searches all local indexed memory and ranks candidates using [FuzzyMatchEngine].
     */
    suspend fun retrieveAndRank(query: String, limit: Int = 10): List<MemoryItem> {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return emptyList()

        // Primary: Full-text search over indexed database
        val ftsCandidates = memoryRepository.search(cleanQuery, limit = limit * 2)

        // Run fuzzy ranking across multiple fields
        val ranked = fuzzyEngine.matchAndRankMultiField(
            query = cleanQuery,
            items = ftsCandidates,
            minScoreThreshold = 0.35f,
            fieldSelectors = mapOf(
                "title" to { it.title },
                "content" to { it.content },
                "personName" to { it.personName ?: "" }
            )
        )

        return if (ranked.isNotEmpty()) {
            ranked.take(limit).map { it.item }
        } else {
            ftsCandidates.take(limit)
        }
    }

    /**
     * Synthesizes retrieved memory items into a clear offline summary with source links
     * and ambiguity detection.
     */
    fun buildSourceLinkedAnswer(query: String, items: List<MemoryItem>): AssistantResult {
        if (items.isEmpty()) {
            return AssistantResult.success(
                message = "I couldn't find any local information matching \"$query\".",
                sources = emptyList()
            )
        }

        // Evaluate ambiguity if multiple candidates exist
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
            append("Found ${items.size} item(s) related to \"$query\":\n\n")
            items.take(3).forEachIndexed { index, item ->
                append("${index + 1}. ")
                if (item.personName != null) {
                    append("${item.personName} — ")
                }
                append("${item.title}: ${item.content.take(120)}\n")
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
            snippet = item.content.take(160)
        )
    }
}
