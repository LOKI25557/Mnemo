package com.mnemo.intelligence.intent

import com.mnemo.core.model.AssistantCommand
import com.mnemo.core.model.AssistantIntent
import com.mnemo.core.model.EntityMatch
import java.util.Locale

/**
 * Deterministic, rule-based natural language command parser.
 * Operates completely offline with zero network latency and zero privacy exposure.
 * Supports multi-source compound commands, single and multi-word entity extraction,
 * and conversational variations.
 */
class RuleBasedCommandParser {

    fun parse(rawQuery: String): AssistantCommand {
        val trimmed = rawQuery.trim()
        if (trimmed.isBlank()) {
            return AssistantCommand(
                rawQuery = rawQuery,
                intent = AssistantIntent.UNKNOWN,
                confidenceScore = 0.0f
            )
        }

        val lower = trimmed.lowercase(Locale.ROOT)

        // 1. Compound / Multi-source query detection (e.g. "Find Rahul's number and show me when I last spoke to him")
        if (lower.contains(" and ") || lower.contains(" also ")) {
            val compoundCommand = tryParseCompoundQuery(rawQuery, lower)
            if (compoundCommand != null) return compoundCommand
        }

        // 2. Call history & Missed calls
        if (lower.contains("missed call") || lower.contains("call history") || lower.contains("who called") ||
            lower.contains("recent calls") || lower.contains("last spoke to") || lower.contains("last call with") ||
            (lower.contains("when") && lower.contains("call")) || (lower.contains("when") && lower.contains("spoke"))) {
            val contactName = extractCallTarget(lower)
            val isMissed = lower.contains("missed")
            val args = buildMap {
                if (contactName != null) put("query", contactName)
                put("type", if (isMissed) "missed" else "all")
            }
            return AssistantCommand(
                rawQuery = rawQuery,
                intent = AssistantIntent.SHOW_CALL_HISTORY,
                arguments = args,
                confidenceScore = 0.94f,
                entities = if (contactName != null) listOf(EntityMatch("contact", contactName, 0.9f)) else emptyList()
            )
        }

        // 3. Summary: "Give me a summary of today's important events", "Summarize today", "Daily briefing"
        if (lower.contains("summary") || lower.contains("summarize") || lower.contains("briefing")) {
            return AssistantCommand(
                rawQuery = rawQuery,
                intent = AssistantIntent.SUMMARIZE_TODAY,
                arguments = emptyMap(),
                confidenceScore = 0.89f
            )
        }

        // 4. Commitments: "What commitments did I make this week?", "What did I promise Sarah yesterday?"
        if (lower.contains("commitment") || lower.contains("promise") || lower.contains("what did i promise")) {
            val target = extractPromiseTarget(lower)
            return AssistantCommand(
                rawQuery = rawQuery,
                intent = AssistantIntent.EXTRACT_COMMITMENTS,
                arguments = buildMap {
                    if (target != null) put("query", target)
                },
                confidenceScore = 0.85f,
                entities = if (target != null) listOf(EntityMatch("person", target, 0.85f)) else emptyList()
            )
        }

        // 5. Messages & Notifications: "What did Rahul message me?", "What notifications did I receive today?"
        if (lower.contains("message") || lower.contains("text from") || lower.contains("chat") ||
            lower.contains("notification") || lower.contains("mentioned")) {
            val sender = extractMessageSender(lower)
            val keyword = extractMessageKeyword(lower)
            val queryTarget = sender ?: keyword ?: ""

            return AssistantCommand(
                rawQuery = rawQuery,
                intent = AssistantIntent.SEARCH_MESSAGES,
                arguments = mapOf("query" to queryTarget),
                confidenceScore = 0.88f,
                entities = buildList {
                    if (sender != null) add(EntityMatch("sender", sender, 0.88f))
                    if (keyword != null) add(EntityMatch("keyword", keyword, 0.85f))
                }
            )
        }

        // 6. Launch app: "Open the calculator.", "Open calculator", "Launch camera"
        if (lower.startsWith("open ") || lower.startsWith("launch ") || lower.startsWith("start ")) {
            val appName = lower.removePrefix("open ")
                .removePrefix("launch ")
                .removePrefix("start ")
                .removePrefix("the ")
                .trim()
            return AssistantCommand(
                rawQuery = rawQuery,
                intent = AssistantIntent.OPEN_APPLICATION,
                arguments = mapOf("appName" to appName),
                confidenceScore = 0.96f,
                entities = listOf(EntityMatch("app_name", appName, 0.95f))
            )
        }

        // 7. Files: "Find the PDF containing assignment details", "Find my downloaded PDF files"
        if (lower.contains("file") || lower.contains("pdf") || lower.contains("document") || lower.contains("download")) {
            val ext = if (lower.contains("pdf")) "pdf" else null
            val cleanQuery = lower
                .removePrefix("find")
                .removePrefix("search for")
                .removePrefix("my")
                .removePrefix("downloaded")
                .removePrefix("the")
                .removeSuffix("files")
                .trim()
                .trimEnd('.', '!', '?')

            return AssistantCommand(
                rawQuery = rawQuery,
                intent = AssistantIntent.FIND_FILES,
                arguments = buildMap {
                    put("query", cleanQuery.ifBlank { ext ?: "" })
                    ext?.let { put("extension", it) }
                },
                confidenceScore = 0.90f,
                entities = if (ext != null) listOf(EntityMatch("extension", ext, 0.95f)) else emptyList()
            )
        }

        // 8. Contact lookup: "Find Rahul's number", "Do I have a contact named Rhaul?", "Who is Rahul"
        if (lower.contains("phone number") || lower.contains("contact") || lower.contains("who is") ||
            (lower.startsWith("find") && (lower.contains("'s") || lower.contains("number")))) {
            val name = extractContactName(lower)
            val entities = if (name != null) {
                listOf(EntityMatch(name = "person_name", value = name, confidence = 0.9f))
            } else emptyList()

            return AssistantCommand(
                rawQuery = rawQuery,
                intent = AssistantIntent.FIND_CONTACT,
                arguments = mapOf("query" to (name ?: "")),
                confidenceScore = 0.95f,
                entities = entities
            )
        }

        // 9. Calendar / Events / Meetings: "What meetings do I have tomorrow?", "Show my upcoming calendar events"
        if (lower.contains("calendar") || lower.contains("upcoming event") ||
            lower.contains("event") || lower.contains("events") || lower.contains("schedule") ||
            lower.contains("meeting") || lower.contains("meetings") || lower.contains("agenda") || lower.contains("appointment")) {
            val range = when {
                lower.contains("tomorrow") -> "tomorrow"
                lower.contains("today") -> "today"
                lower.contains("week") -> "week"
                else -> "upcoming"
            }
            return AssistantCommand(
                rawQuery = rawQuery,
                intent = AssistantIntent.SHOW_CALENDAR_EVENTS,
                arguments = mapOf("range" to range),
                confidenceScore = 0.92f,
                entities = listOf(EntityMatch("range", range, 0.9f))
            )
        }

        // Fallback: general query
        return AssistantCommand(
            rawQuery = rawQuery,
            intent = AssistantIntent.UNKNOWN,
            arguments = mapOf("query" to rawQuery),
            confidenceScore = 0.40f
        )
    }

    private fun tryParseCompoundQuery(rawQuery: String, lower: String): AssistantCommand? {
        val hasContactIntent = lower.contains("number") || lower.contains("contact") || lower.contains("phone")
        val hasCallIntent = lower.contains("spoke") || lower.contains("call") || lower.contains("talked")
        val hasCalendarIntent = lower.contains("meeting") || lower.contains("schedule") || lower.contains("event")

        if (hasContactIntent && hasCallIntent) {
            val contactName = extractContactName(lower) ?: extractCallTarget(lower)
            val entities = if (contactName != null) {
                listOf(EntityMatch("contact", contactName, 0.9f))
            } else emptyList()

            return AssistantCommand(
                rawQuery = rawQuery,
                intent = AssistantIntent.FIND_CONTACT,
                secondaryIntents = listOf(AssistantIntent.SHOW_CALL_HISTORY),
                arguments = mapOf("query" to (contactName ?: "")),
                confidenceScore = 0.92f,
                entities = entities
            )
        }

        if (hasContactIntent && hasCalendarIntent) {
            val contactName = extractContactName(lower)
            return AssistantCommand(
                rawQuery = rawQuery,
                intent = AssistantIntent.FIND_CONTACT,
                secondaryIntents = listOf(AssistantIntent.SHOW_CALENDAR_EVENTS),
                arguments = mapOf("query" to (contactName ?: ""), "range" to "upcoming"),
                confidenceScore = 0.90f
            )
        }

        return null
    }

    private fun extractContactName(query: String): String? {
        // Pattern 1: "Do I have a contact named Rhaul?"
        val namedRegex = Regex("""(?:contact named|named)\s+([A-Za-z]+(?:\s+[A-Za-z]+)?)""")
        val namedMatch = namedRegex.find(query)
        val candidate = namedMatch?.groupValues?.getOrNull(1)?.trim()?.trimEnd('.', '!', '?')
        if (candidate != null && isValidName(candidate)) return capitalizeWords(candidate)

        // Pattern 2: "Find Rahul's phone number", "Find Rahul's number"
        val regex = Regex("""(?:find|who is|call|phone number of|contact for|for|show)\s+([A-Za-z]+(?:\s+[A-Za-z]+)?)(?:'s|\s+phone|\s+number)?""")
        val match = regex.find(query)
        val extracted = match?.groupValues?.getOrNull(1)?.trim()?.trimEnd('.', '!', '?')
        return if (extracted == null || !isValidName(extracted)) {
            null
        } else {
            capitalizeWords(extracted)
        }
    }

    private fun extractCallTarget(query: String): String? {
        val regex = Regex("""(?:spoke to|call with|call|spoke)\s+([A-Za-z]+)""")
        val match = regex.find(query)
        val name = match?.groupValues?.getOrNull(1)?.trim()?.trimEnd('.', '!', '?')
        return if (name != null && isValidName(name)) capitalizeWords(name) else null
    }

    private fun extractMessageSender(query: String): String? {
        val regex = Regex("""(?:what did|did)\s+([A-Za-z]+)\s+message""")
        val match = regex.find(query)
        val name = match?.groupValues?.getOrNull(1)?.trim()
        if (name != null && isValidName(name)) return capitalizeWords(name)

        val fromRegex = Regex("""(?:text from|message from)\s+([A-Za-z]+)""")
        val fromMatch = fromRegex.find(query)
        val fromName = fromMatch?.groupValues?.getOrNull(1)?.trim()
        return if (fromName != null && isValidName(fromName)) capitalizeWords(fromName) else null
    }

    private fun isValidName(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT)
        val stopWords = setOf(
            "my", "the", "a", "an", "pdf", "file", "files", "document",
            "calculator", "camera", "all", "today", "tomorrow", "yesterday", "me", "him", "her"
        )
        return text.isNotBlank() && !stopWords.contains(lower) && text.length >= 2
    }

    private fun capitalizeWords(text: String): String {
        return text.split(Regex("""\s+""")).joinToString(" ") { word ->
            word.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
        }
    }

    private fun extractMessageKeyword(query: String): String? {
        val regex = Regex("""mentioned\s+([A-Za-z0-9_\s]+)""")
        val match = regex.find(query)
        return match?.groupValues?.getOrNull(1)?.trim()?.trimEnd('.', '!', '?')
    }

    private fun extractPromiseTarget(query: String): String? {
        val regex = Regex("""promise\s+([A-Za-z]+)""")
        val match = regex.find(query)
        return match?.groupValues?.getOrNull(1)?.trim()?.trimEnd('.', '!', '?')
    }
}
