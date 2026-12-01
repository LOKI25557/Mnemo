package com.mnemo.intelligence.tools

import com.mnemo.core.model.AssistantError
import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.SourceReference
import com.mnemo.core.model.ToolParameter
import com.mnemo.core.model.connector.ContactsConnector
import com.mnemo.core.model.tool.MnemoTool
import com.mnemo.intelligence.matching.FuzzyMatchEngine

/**
 * Resolves a spoken or typed contact name (handling typos, phonetic STT spellings,
 * and emojis/nicknames) and launches a phone call (ACTION_CALL when CALL_PHONE is granted,
 * or pre-filled ACTION_DIAL dialer otherwise).
 */
class CallContactTool(
    private val contactsConnector: ContactsConnector,
    private val fuzzyMatchEngine: FuzzyMatchEngine = FuzzyMatchEngine()
) : MnemoTool {
    override val id: String = "tool.contacts.call"
    override val name: String = "Call Contact"
    override val description: String = "Calls a person from contacts or dials a spoken phone number."
    override val parameters: List<ToolParameter> = listOf(
        ToolParameter(name = "query", type = "string", description = "Contact name or number to call")
    )

    override suspend fun execute(arguments: Map<String, String>): AssistantResult {
        val query = (arguments["query"] ?: arguments["name"] ?: "").trim()
        if (query.isBlank()) {
            return AssistantResult.failure(
                message = "Please say or type who you want to call.",
                error = AssistantError.notFound("contact", query)
            )
        }

        // Direct numeric dialing if user speaks digits e.g. "call 9876543210"
        val spokenDigits = query.filter { it.isDigit() || it == '+' }
        if (spokenDigits.count { it.isDigit() } >= 7) {
            val launched = contactsConnector.placeCall(spokenDigits)
            return if (launched) {
                AssistantResult.success(
                    message = "Opening dialer for $spokenDigits..."
                )
            } else {
                AssistantResult.failure(
                    message = "Unable to launch the phone dialer for $spokenDigits.",
                    error = AssistantError("CALL_FAILED", "Dialer launch failed")
                )
            }
        }

        if (!contactsConnector.hasPermission()) {
            return AssistantResult.failure(
                message = "Contacts permission is needed to find and call '$query'. Please enable Contacts in Data Sources.",
                error = AssistantError.permissionDenied("android.permission.READ_CONTACTS", "Missing contacts permission")
            )
        }

        val items = contactsConnector.searchContacts(query)
        if (items.isEmpty()) {
            return AssistantResult.success(
                message = "I couldn't find any contact matching '$query' to call.",
                sources = emptyList()
            )
        }

        val sources = items.take(4).map {
            SourceReference(
                sourceType = DataSourceType.CONTACT,
                title = it.title,
                sourceUri = it.sourceUri,
                snippet = it.content
            )
        }

        val target = if (items.size == 1) {
            val single = items.first()
            val score = single.metadata["matchScore"]?.toFloatOrNull()
            if (score != null && score < 0.72f) {
                return AssistantResult.confirmationRequired(
                    message = "Closest match for '$query' is ${single.title} (${extractPrimaryPhone(single) ?: single.content}). Tap Call below to confirm.",
                    sources = sources,
                    data = items
                )
            }
            single
        } else {
            val scoredByConnector = items.mapNotNull { item ->
                item.metadata["matchScore"]?.toFloatOrNull()?.let { s -> item to s }
            }.sortedByDescending { it.second }

            if (scoredByConnector.size >= 2) {
                val top = scoredByConnector[0]
                val second = scoredByConnector[1]
                val closeHighMatches = top.second - second.second < 0.06f && second.second >= 0.78f
                if (closeHighMatches) {
                    val options = scoredByConnector.take(3).mapIndexed { idx, (item, _) ->
                        "${idx + 1}. ${item.title} (${extractPrimaryPhone(item) ?: item.content})"
                    }.joinToString("\n")
                    return AssistantResult.confirmationRequired(
                        message = "I found multiple contacts matching '$query'. Which one should I call?\n\n$options",
                        sources = sources,
                        data = scoredByConnector.map { it.first }
                    )
                }
                top.first
            } else {
                val ranked = fuzzyMatchEngine.matchAndRankMultiField(
                    query = query,
                    items = items,
                    minScoreThreshold = 0.25f,
                    fieldSelectors = mapOf("name" to { it.title })
                )
                val isAmbiguous = fuzzyMatchEngine.isAmbiguous(ranked, ambiguityMargin = 0.08f)
                if (isAmbiguous) {
                    val options = items.take(3).mapIndexed { idx, item ->
                        "${idx + 1}. ${item.title} (${extractPrimaryPhone(item) ?: item.content})"
                    }.joinToString("\n")
                    return AssistantResult.confirmationRequired(
                        message = "I found multiple contacts matching '$query'. Which one should I call?\n\n$options",
                        sources = sources,
                        data = items
                    )
                }
                ranked.firstOrNull()?.item ?: items.first()
            }
        }

        val distinctPhones = target.metadata["allPhones"]
            ?.split("|")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            ?.distinct()
            .orEmpty()

        if (distinctPhones.size > 1 && arguments["selectedNumber"].isNullOrBlank()) {
            val labeled = target.metadata["allLabeledPhones"] ?: distinctPhones.joinToString(", ")
            return AssistantResult.confirmationRequired(
                message = "${target.title} has multiple numbers ($labeled). Opening dialer requires selecting a number or tapping below.",
                sources = sources,
                data = listOf(target)
            )
        }

        val phone = arguments["selectedNumber"]?.takeIf { it.isNotBlank() } ?: extractPrimaryPhone(target)
        if (phone.isNullOrBlank()) {
            return AssistantResult.success(
                message = "${target.title} doesn't have a saved phone number.",
                sources = sources,
                data = listOf(target)
            )
        }

        val started = contactsConnector.placeCall(phone)
        return if (started) {
            AssistantResult.success(
                message = "Opening dialer for ${target.title} ($phone)...",
                sources = listOf(
                    SourceReference(
                        sourceType = DataSourceType.CONTACT,
                        title = target.title,
                        sourceUri = target.sourceUri,
                        snippet = target.content
                    )
                ),
                data = listOf(target)
            )
        } else {
            AssistantResult.failure(
                message = "Could not open phone dialer for ${target.title}.",
                error = AssistantError("CALL_FAILED", "Could not start call intent"),
                sources = sources
            )
        }
    }

    private fun extractPrimaryPhone(item: MemoryItem): String? {
        val metaPhone = item.metadata["primaryPhone"]
        if (!metaPhone.isNullOrBlank()) return metaPhone

        val match = Regex("""\+?\d[\d\s\-()]{5,}\d""").find(item.content)
        return match?.value?.replace(Regex("""\s+"""), " ")?.trim()
    }
}
