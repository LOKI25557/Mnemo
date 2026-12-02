package com.mnemo.intelligence.tools

import com.mnemo.core.model.AssistantError
import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.SourceReference
import com.mnemo.core.model.ToolParameter
import com.mnemo.core.model.connector.ContactsConnector
import com.mnemo.core.model.tool.MnemoTool
import com.mnemo.intelligence.matching.FuzzyMatchEngine

/**
 * Tool for resolving and finding contact information on-device.
 * Supports exact and nearest/fuzzy contact lookups with explainable scoring
 * and proactive ambiguity clarification.
 */
class FindContactTool(
    private val contactsConnector: ContactsConnector,
    private val fuzzyMatchEngine: FuzzyMatchEngine = FuzzyMatchEngine()
) : MnemoTool {
    override val id: String = "tool.contacts.find"
    override val name: String = "Find Contact"
    override val description: String = "Finds contact numbers, emails, and details stored in device contacts."
    override val parameters: List<ToolParameter> = listOf(
        ToolParameter(name = "query", type = "string", description = "Name or term to look up")
    )

    override suspend fun execute(arguments: Map<String, String>): AssistantResult {
        val query = arguments["query"] ?: arguments["name"] ?: ""
        if (query.isBlank()) {
            return AssistantResult.failure(
                message = "Please specify whose contact details you would like to find.",
                error = AssistantError.notFound("contact", query)
            )
        }

        if (!contactsConnector.hasPermission()) {
            return AssistantResult.failure(
                message = "Contacts permission has not been granted. Please enable it in Settings to search contacts.",
                error = AssistantError.permissionDenied("android.permission.READ_CONTACTS", "Missing contacts permission")
            )
        }

        val items = contactsConnector.searchContacts(query)
        if (items.isEmpty()) {
            return AssistantResult.success(
                message = "No contact found matching or similar to '$query'.",
                sources = emptyList()
            )
        }

        // Single unambiguous result
        if (items.size == 1) {
            val top = items.first()
            return AssistantResult.success(
                message = "Found ${top.title}:\n${top.content}",
                sources = listOf(
                    SourceReference(
                        sourceType = DataSourceType.CONTACT,
                        title = top.title,
                        sourceUri = top.sourceUri,
                        snippet = top.content
                    )
                ),
                data = items
            )
        }

        // Multiple results: evaluate similarity using connector score first, then fuzzy matching
        val connectorScored = items.mapNotNull { item ->
            item.metadata["matchScore"]?.toFloatOrNull()?.let { s -> item to s }
        }.sortedByDescending { it.second }

        val fuzzyScored = fuzzyMatchEngine.matchAndRankMultiField(
            query = query,
            items = items,
            minScoreThreshold = 0.35f,
            fieldSelectors = mapOf(
                "name" to { it.title },
                "details" to { it.content }
            )
        ).map { it.item to it.score }

        val rankedScored = if (connectorScored.size >= 2) {
            connectorScored
        } else if (fuzzyScored.isNotEmpty()) {
            fuzzyScored
        } else {
            items.map { it to 0.5f }
        }
        val rankedItems = rankedScored.map { it.first }

        val isAmbiguous = if (connectorScored.size >= 2) {
            (connectorScored[0].second - connectorScored[1].second) < 0.06f && connectorScored[1].second >= 0.78f
        } else {
            val fuzzyResults = fuzzyMatchEngine.matchAndRankMultiField(
                query = query,
                items = items,
                minScoreThreshold = 0.35f,
                fieldSelectors = mapOf("name" to { it.title }, "details" to { it.content })
            )
            fuzzyMatchEngine.isAmbiguous(fuzzyResults, ambiguityMargin = 0.08f) &&
                !rankedItems.first().title.equals(query, ignoreCase = true)
        }

        val sources = rankedItems.take(12).map {
            SourceReference(
                sourceType = DataSourceType.CONTACT,
                title = it.title,
                sourceUri = it.sourceUri,
                snippet = it.content
            )
        }

        return if (isAmbiguous) {
            val options = rankedItems.take(6).mapIndexed { idx, item ->
                "${idx + 1}. ${item.title}\n   ${item.content}"
            }.joinToString("\n\n")

            AssistantResult.confirmationRequired(
                message = "I found multiple contacts matching '$query'. Which one did you mean?\n\n$options",
                sources = sources,
                data = rankedItems.take(12)
            )
        } else {
            val top = rankedItems.first()
            val topScore = rankedScored.firstOrNull()?.second ?: 0f
            val secondScore = rankedScored.getOrNull(1)?.second ?: 0f
            val hasClearPrimary = top.title.equals(query, ignoreCase = true) ||
                (rankedScored.size >= 2 && topScore >= 0.90f && (topScore - secondScore) >= 0.06f)

            if (rankedItems.size == 1) {
                AssistantResult.success(
                    message = "Found ${top.title}:\n${top.content}",
                    sources = sources.take(1),
                    data = listOf(top)
                )
            } else if (hasClearPrimary) {
                val similar = rankedItems.drop(1).take(6)
                val similarText = similar.joinToString("\n") { item ->
                    "• ${item.title}: ${item.content}"
                }
                AssistantResult.success(
                    message = "Found ${top.title}:\n${top.content}\n\nSimilar contacts (${similar.size}):\n$similarText",
                    sources = sources,
                    data = rankedItems.take(12)
                )
            } else {
                val message = buildString {
                    append("Found ${rankedItems.size} matching & similar contacts for '$query':\n\n")
                    rankedItems.take(8).forEachIndexed { index, item ->
                        append("${index + 1}. ${item.title}\n   ${item.content}\n\n")
                    }
                }.trim()
                AssistantResult.success(
                    message = message,
                    sources = sources,
                    data = rankedItems.take(12)
                )
            }
        }
    }
}
