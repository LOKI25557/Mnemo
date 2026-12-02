package com.mnemo.intelligence

import com.mnemo.core.model.AssistantIntent
import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.SourceReference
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
    private val onCommitmentsRequested: (suspend (String?) -> AssistantResult)? = null,
    private val userNicknameProvider: () -> String = { "" }
) {
    suspend fun processQuery(rawQuery: String): AssistantResult {
        val tWall = System.currentTimeMillis()
        val tNanos = System.nanoTime()
        var succeeded = false
        var errCat = "NONE"
        return try {
            val res = executeQueryInternal(rawQuery)
            succeeded = res.isSuccess || res.requiresConfirmation
            if (!succeeded) errCat = res.error?.code ?: "ASSISTANT_ERROR"
            res
        } catch (t: Throwable) {
            errCat = t.javaClass.simpleName
            throw t
        } finally {
            com.mnemo.core.model.telemetry.MnemoTelemetry.record(
                operationName = "ASSISTANT_RESPONSE",
                eventType = com.mnemo.core.model.telemetry.TelemetryEventType.LOCAL_OPERATION,
                startedAtWallMs = tWall,
                startedNanos = tNanos,
                success = succeeded,
                errorCategory = errCat
            )
        }
    }

    private suspend fun executeQueryInternal(rawQuery: String): AssistantResult {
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

        val nick = userNicknameProvider().trim()
        val result = when (command.intent) {
            AssistantIntent.HELP -> {
                val greetingName = if (nick.isNotBlank()) "Hi $nick! " else ""
                AssistantResult.success(
                    message = "${greetingName}I am Mnemo, your personal memory assistant. " +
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

                val isLookupIntent = command.intent == AssistantIntent.FIND_CONTACT ||
                    command.intent == AssistantIntent.FIND_FILES ||
                    command.intent == AssistantIntent.SEARCH_MESSAGES ||
                    command.intent == AssistantIntent.FIND_EMAILS ||
                    command.intent == AssistantIntent.FIND_PHOTOS ||
                    command.intent == AssistantIntent.SHOW_CALL_HISTORY ||
                    command.intent == AssistantIntent.SHOW_CALENDAR_EVENTS

                val fallbackNeeded = toolResult == null ||
                    (toolResult.isSuccess && toolResult.sources.isEmpty() && toolResult.data.isEmpty() && !toolResult.requiresConfirmation)

                if (fallbackNeeded) {
                    val crossItems = retrievalOrchestrator.retrieveAndRank(resolvedQuery, limit = 15)
                    if (crossItems.isNotEmpty()) {
                        retrievalOrchestrator.buildSourceLinkedAnswer(resolvedQuery, crossItems)
                    } else {
                        toolResult ?: retrievalOrchestrator.buildSourceLinkedAnswer(resolvedQuery, emptyList())
                    }
                } else if (isLookupIntent && toolResult != null && toolResult.isSuccess && !toolResult.requiresConfirmation) {
                    val targetTerm = command.arguments["query"]?.takeIf { it.isNotBlank() } ?: resolvedQuery
                    val crossItems = retrievalOrchestrator.retrieveAndRank(targetTerm, limit = 12)
                    val existingIds = toolResult.data.map { it.id }.toSet()
                    val extras = crossItems.filter { it.id !in existingIds }.take(6)
                    if (extras.isEmpty()) {
                        toolResult
                    } else {
                        val extraText = extras.joinToString("\n") { item ->
                            val badge = item.sourceType.name.lowercase().replace('_', ' ')
                            "• [$badge] ${item.title}: ${item.content.take(110)}"
                        }
                        val extraSources = extras.map { item ->
                            SourceReference(
                                sourceType = item.sourceType,
                                title = item.title,
                                sourceUri = item.sourceUri ?: "memory://${item.id}",
                                snippet = item.content.take(160)
                            )
                        }
                        toolResult.copy(
                            message = "${toolResult.message}\n\nRelated & similar across other sources (${extras.size}):\n$extraText",
                            sources = (toolResult.sources + extraSources).take(16),
                            data = (toolResult.data + extras).take(16)
                        )
                    }
                } else {
                    toolResult
                }
            }
        }

        val personalizedResult = if (nick.isNotBlank() &&
            result.isSuccess &&
            result.message.isNotBlank() &&
            !result.message.contains(nick, ignoreCase = true)
        ) {
            result.copy(message = "$nick, ${result.message}")
        } else {
            result
        }

        updateContextFromResult(cleanQuery, resolvedQuery, command.intent, command.arguments["query"], personalizedResult)
        return personalizedResult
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
