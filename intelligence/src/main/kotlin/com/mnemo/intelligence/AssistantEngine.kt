package com.mnemo.intelligence

import com.mnemo.core.model.AssistantCommand
import com.mnemo.core.model.AssistantIntent
import com.mnemo.core.model.AssistantResult
import com.mnemo.intelligence.intent.RuleBasedCommandParser
import com.mnemo.intelligence.retrieval.RetrievalOrchestrator
import com.mnemo.intelligence.router.ToolRouter

/**
 * High-level assistant orchestrator coordinating parsing, routing, and retrieval.
 * Serves as the primary programmatic entry point for Pravee's voice interface.
 * Operates strictly offline with zero external network dependencies.
 */
class AssistantEngine(
    private val parser: RuleBasedCommandParser,
    private val router: ToolRouter,
    private val retrievalOrchestrator: RetrievalOrchestrator
) {
    suspend fun processQuery(rawQuery: String): AssistantResult {
        val cleanQuery = rawQuery.trim()
        if (cleanQuery.isBlank()) {
            return AssistantResult.success(
                message = "Please ask a question or state what you want to find.",
                sources = emptyList()
            )
        }

        // Step 1: Parse intent and extract entities
        val command = parser.parse(cleanQuery)

        // Step 2: If recognized as a specific tool command, route to tool
        if (command.intent != AssistantIntent.UNKNOWN) {
            val result = router.routeAndExecute(command)
            if (result.isSuccess || result.error?.code == "PERMISSION_DENIED" || result.requiresConfirmation) {
                return result
            }
        }

        // Step 3: Fallback to general local memory retrieval
        val retrieved = retrievalOrchestrator.retrieveAndRank(cleanQuery)
        return retrievalOrchestrator.buildSourceLinkedAnswer(cleanQuery, retrieved)
    }
}
