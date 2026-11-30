package com.mnemo.intelligence.router

import com.mnemo.core.model.AssistantCommand
import com.mnemo.core.model.AssistantError
import com.mnemo.core.model.AssistantIntent
import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.tool.MnemoTool

/**
 * Routes parsed assistant commands to corresponding tool handlers.
 * Supports single-intent and multi-tool compound commands with deduplication
 * and aggregated result synthesis.
 */
interface ToolRouter {
    suspend fun routeAndExecute(command: AssistantCommand): AssistantResult
}

class DefaultToolRouter(
    private val registry: ToolRegistry
) : ToolRouter {

    override suspend fun routeAndExecute(command: AssistantCommand): AssistantResult {
        val intents = command.allIntents().distinct()
        if (intents.isEmpty()) {
            return AssistantResult.failure(
                message = "I couldn't find a matching local tool for this command.",
                error = AssistantError.notFound("tool", command.intent.name)
            )
        }

        // Resolve tools for all requested intents, eliminating duplicate tools
        val targetTools = mutableListOf<Pair<AssistantIntent, MnemoTool>>()
        val seenToolIds = mutableSetOf<String>()

        for (intent in intents) {
            val tool = registry.findToolForIntent(intent)
            if (tool != null && seenToolIds.add(tool.id)) {
                targetTools.add(intent to tool)
            }
        }

        if (targetTools.isEmpty()) {
            return AssistantResult.failure(
                message = "I couldn't find a matching local tool for this command.",
                error = AssistantError.notFound("tool", command.intent.name)
            )
        }

        // Single tool execution path
        if (targetTools.size == 1) {
            return targetTools.first().second.execute(command.arguments)
        }

        // Multi-tool compound execution path
        val results = targetTools.map { (intent, tool) ->
            tool to tool.execute(command.arguments)
        }

        val successful = results.filter { it.second.isSuccess }
        val failed = results.filter { !it.second.isSuccess }

        if (successful.isEmpty()) {
            val permDenied = failed.firstOrNull { it.second.error?.code == "PERMISSION_DENIED" }
            return permDenied?.second ?: failed.first().second
        }

        val combinedMessage = buildString {
            successful.forEachIndexed { index, (_, result) ->
                if (index > 0) append("\n\n")
                append(result.message)
            }
            if (failed.isNotEmpty()) {
                append("\n\n")
                val notes = failed.map { "• ${it.second.message}" }.joinToString("\n")
                append("Additional information unavailable:\n$notes")
            }
        }

        val allSources = results.flatMap { it.second.sources }
            .distinctBy { it.sourceUri ?: (it.title + (it.snippet ?: "")) }

        val allData = results.flatMap { it.second.data }
            .distinctBy { it.id }

        val anyRequiresConfirmation = results.any { it.second.requiresConfirmation }

        return AssistantResult(
            isSuccess = true,
            message = combinedMessage.trim(),
            sources = allSources,
            requiresConfirmation = anyRequiresConfirmation,
            data = allData
        )
    }
}
