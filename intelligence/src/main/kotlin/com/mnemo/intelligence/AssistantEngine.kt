package com.mnemo.intelligence

import com.mnemo.core.model.AssistantIntent
import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.MemoryItem
import com.mnemo.intelligence.context.ConversationContextManager
import com.mnemo.intelligence.intent.RuleBasedCommandParser
import com.mnemo.intelligence.retrieval.RetrievalOrchestrator
import com.mnemo.intelligence.router.ToolRouter

/**
 * High-level assistant orchestrator coordinating multi-turn context resolution,
 * command parsing, tool routing, daily briefs, commitment extraction, and hybrid retrieval.
 */
class AssistantEngine(
    private val parser: RuleBasedCommandParser,
    private val router: ToolRouter,
    private val retrievalOrchestrator: RetrievalOrchestrator,
    private val contextManager: ConversationContextManager = ConversationContextManager(),
    private val onDailyBriefRequested: (suspend () -> AssistantResult)? = null,
    private val onCommitmentsRequested: (suspend (String?) -> AssistantResult)? = null
) {
    suspend fun processQuery(rawQuery: String): AssistantResult {
        val cleanQuery = rawQuery.trim()
        if (cleanQuery.isBlank()) {
            return AssistantResult.success(
                message = "Please ask a question or state what you want to find.",
                sources = emptyList()
            )
        }

        // Step 1: Resolve multi-turn follow-ups and pronouns against conversation memory
        val resolvedQuery = contextManager.resolveFollowUp(cleanQuery)

        // Step 2: Parse intent and extract entities
        val command = parser.parse(resolvedQuery)

        val result = when (command.intent) {
            AssistantIntent.HELP -> {
                AssistantResult.success(
                    message = "I am Mnemo, your offline-first personal memory assistant. " +
                        "Ask me to find contacts, check today's schedule or commitments, search calls or imported chats, locate documents, or open apps."
                )
            }
            AssistantIntent.SUMMARIZE_TODAY -> {
                onDailyBriefRequested?.invoke()
                    ?: retrievalOrchestrator.buildSourceLinkedAnswer(
                        resolvedQuery,
                        retrievalOrchestrator.retrieveAndRank("today events schedule notes")
                    )
            }
            AssistantIntent.EXTRACT_COMMITMENTS -> {
                val targetPerson = command.arguments["query"]
                onCommitmentsRequested?.invoke(targetPerson)
                    ?: retrievalOrchestrator.buildSourceLinkedAnswer(
                        resolvedQuery,
                        retrievalOrchestrator.retrieveAndRank(targetPerson ?: "promise commitment deadline")
                    )
            }
            else -> {
                val toolResult = if (command.intent != AssistantIntent.UNKNOWN) {
                    val executed = router.routeAndExecute(command)
                    if (executed.isSuccess || executed.error?.code == "PERMISSION_DENIED" || executed.requiresConfirmation) {
                        executed
                    } else null
                } else null

                toolResult ?: retrievalOrchestrator.buildSourceLinkedAnswer(
                    resolvedQuery,
                    retrievalOrchestrator.retrieveAndRank(resolvedQuery)
                )
            }
        }

        updateContextFromResult(cleanQuery, resolvedQuery, command.intent, command.arguments["query"], result)
        return result
    }

    fun resetConversationContext() {
        contextManager.clear()
    }

    private fun updateContextFromResult(
        rawQuery: String,
        resolvedQuery: String,
        intent: AssistantIntent,
        argQuery: String?,
        result: AssistantResult
    ) {
        val items = result.data
        val person = items.firstNotNullOfOrNull { it.personName?.takeIf { p -> p.isNotBlank() } }
            ?: argQuery?.takeIf {
                intent == AssistantIntent.FIND_CONTACT ||
                    intent == AssistantIntent.CALL_CONTACT ||
                    intent == AssistantIntent.SHOW_CALL_HISTORY ||
                    intent == AssistantIntent.SEARCH_MESSAGES
            }
        val topic = items.firstOrNull()?.title ?: argQuery
        contextManager.recordTurn(
            userQuery = rawQuery,
            resolvedQuery = resolvedQuery,
            intent = intent,
            referencedPerson = person,
            referencedTopic = topic,
            responseSummary = result.message
        )
    }
}
