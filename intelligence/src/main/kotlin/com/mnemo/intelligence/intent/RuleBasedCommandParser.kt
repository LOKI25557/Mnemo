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
        if (lower.contains("missed call") || lower.contains("call history") || lower.contains("call log") ||
            lower.contains("who called") || lower.contains("recent call") || lower.contains("last spoke to") ||
            lower.contains("last call with") || lower.contains("my calls") || lower.contains("show calls") ||
            lower.contains("fetch calls") || (lower.contains("when") && lower.contains("call")) ||
            (lower.contains("when") && lower.contains("spoke"))) {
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

        // 2a. Launch app checked before email/message/photo filters so "Open Gmail", "Open WhatsApp", "Open Messages", "Open Gallery" launch the app
        val isDataOpenQuery = lower.contains("file") || lower.contains("pdf") || lower.contains("document") ||
            lower.contains("folder") || lower.contains("inbox") || lower.contains("emails") ||
            lower.contains("messages") || lower.contains("chats") || lower.contains("notification") ||
            lower.contains("photos from") || lower.contains("pictures of") || lower.contains("recent photos") ||
            lower.contains("my photos") || lower.contains("my email") || lower.contains("my whatsapp")
        val launchNormalized = lower
            .removePrefix("please ")
            .removePrefix("can you ")
            .removePrefix("could you ")
            .trim()
        if (!isDataOpenQuery && (launchNormalized.startsWith("open ") || launchNormalized.startsWith("launch ") || launchNormalized.startsWith("start "))) {
            val appName = launchNormalized
                .removePrefix("open ")
                .removePrefix("launch ")
                .removePrefix("start ")
                .removePrefix("the ")
                .removePrefix("my ")
                .trim()
                .replace(Regex("""\s+(?:app|application|please|now|for\s+me|on\s+my\s+phone)$"""), "")
                .trim()
            if (appName.isNotBlank()) {
                return AssistantCommand(
                    rawQuery = rawQuery,
                    intent = AssistantIntent.OPEN_APPLICATION,
                    arguments = mapOf("appName" to appName),
                    confidenceScore = 0.96f,
                    entities = listOf(EntityMatch("app_name", appName, 0.95f))
                )
            }
        }

        // 2b. Gmail / Email search: "Search my emails from Rahul", "Fetch gmail messages", "Unread gmail messages"
        if (lower.contains("email") || lower.contains("gmail") || lower.contains("mail from") || lower.contains("inbox")) {
            val sender = Regex("""\bfrom\s+([A-Za-z0-9._%+-]+(?:@[A-Za-z0-9.-]+)?)""").find(lower)?.groupValues?.getOrNull(1)
            val cleanQuery = sender ?: lower
                .replace(Regex("""^(?:check|show|find|search|get|fetch|sync|list|read|give|view|summarize)\s+(?:me\s+)?(?:my\s+)?"""), "")
                .replace(Regex("""\b(?:emails?|gmail|inbox|messages?|latest|recent|newest|new|all|please|as\s+well)\b"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .trimEnd('.', '!', '?')
            return AssistantCommand(
                rawQuery = rawQuery,
                intent = AssistantIntent.FIND_EMAILS,
                arguments = mapOf("query" to cleanQuery, "rawQuery" to rawQuery),
                confidenceScore = 0.92f
            )
        }

        // 2c. Photos / Gallery Albums: "Show Goa photos", "Fetch my photos", "Find photos from last month"
        if (lower.contains("photo") || lower.contains("picture") || lower.contains("album") ||
            lower.contains("gallery") || lower.contains("screenshot") || lower.contains("pics")) {
            val cleaned = lower
                .replace(Regex("""^(?:show|find|open|get|fetch|give|search|see|view)\s+(?:me\s+)?(?:my\s+)?"""), "")
                .replace(Regex("""\b(?:photos?|pictures?|pics?|albums?|gallery|images?|videos?|recent|latest|all)\b"""), "")
                .replace(Regex("""\b(?:from|in|of|the)\b"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .trimEnd('.', '!', '?')
            return AssistantCommand(
                rawQuery = rawQuery,
                intent = AssistantIntent.FIND_PHOTOS,
                arguments = mapOf("query" to cleaned, "rawQuery" to rawQuery),
                confidenceScore = 0.91f
            )
        }

        // 2d. Calendar Event / Birthday creation: "Add Mom's birthday on June 14", "Schedule meeting tomorrow at 4pm"
        if ((lower.startsWith("add ") || lower.startsWith("create ") || lower.startsWith("schedule ")) &&
            (lower.contains("birthday") || lower.contains("bday") || lower.contains("event") ||
                lower.contains("meeting") || lower.contains("appointment") || lower.contains("calendar"))
        ) {
            return AssistantCommand(
                rawQuery = rawQuery,
                intent = AssistantIntent.CREATE_CALENDAR_EVENT,
                arguments = mapOf("query" to rawQuery),
                confidenceScore = 0.93f
            )
        }

        // 3. Messages, WhatsApp & Notifications (checked before generic SUMMARIZE_TODAY so "summarize today's messages" routes here)
        if (lower.contains("message") || lower.contains("text from") || lower.contains("chat") ||
            lower.contains("notification") || lower.contains("mentioned") || lower.contains("whatsapp") ||
            lower.contains("sms")) {
            val sender = extractMessageSender(lower)
            val keyword = extractMessageKeyword(lower)
            val queryTarget = sender ?: keyword ?: ""

            return AssistantCommand(
                rawQuery = rawQuery,
                intent = AssistantIntent.SEARCH_MESSAGES,
                arguments = mapOf(
                    "query" to queryTarget,
                    "rawQuery" to rawQuery
                ),
                confidenceScore = 0.89f,
                entities = buildList {
                    if (sender != null) add(EntityMatch("sender", sender, 0.89f))
                    if (keyword != null) add(EntityMatch("keyword", keyword, 0.85f))
                }
            )
        }

        // 4. Summary: "Give me a summary of today's important events", "Summarize today", "Daily briefing"
        if (lower.contains("summary") || lower.contains("summarize") || lower.contains("briefing")) {
            return AssistantCommand(
                rawQuery = rawQuery,
                intent = AssistantIntent.SUMMARIZE_TODAY,
                arguments = emptyMap(),
                confidenceScore = 0.89f
            )
        }

        // 5. Commitments: "What commitments did I make this week?", "What did I promise Sarah yesterday?"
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

        // 6. Direct Phone Call placement checked BEFORE Files so "call mom" / "dial rahul" never hits file search
        if (isDirectCallCommand(lower)) {
            val callTarget = extractDirectCallTarget(lower)
            if (!callTarget.isNullOrBlank()) {
                return AssistantCommand(
                    rawQuery = rawQuery,
                    intent = AssistantIntent.CALL_CONTACT,
                    arguments = mapOf("query" to callTarget),
                    confidenceScore = 0.96f,
                    entities = listOf(EntityMatch(name = "person_name", value = callTarget, confidence = 0.96f))
                )
            }
        }

        // 7. Files & Imported Folders: "Find the PDF containing assignment details", "Show imported documents", "Imported folders"
        if (lower.contains("file") || lower.contains("pdf") || lower.contains("document") ||
            lower.contains("folder") || lower.contains("download")) {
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

        // 7c. Birthday retrieval queries: "When is Mom's birthday?", "Upcoming birthdays"
        if (lower.contains("birthday") || lower.contains("bday")) {
            return AssistantCommand(
                rawQuery = rawQuery,
                intent = AssistantIntent.SHOW_CALENDAR_EVENTS,
                arguments = mapOf("range" to "upcoming", "rawQuery" to rawQuery),
                confidenceScore = 0.93f
            )
        }

        // 8. Contact lookup: "Find Rahul's number", "get dadu number", "Do I have a contact named Rhaul?", "Who is Rahul"
        val contactName = extractContactName(lower)
        val hasExplicitContactWord = lower.contains("phone") || lower.contains("contact") ||
            lower.contains("who is") || lower.startsWith("who's") ||
            (lower.contains("number") && !lower.contains("calculator") && !lower.contains("file")) ||
            (lower.startsWith("find") && (lower.contains("'s") || lower.contains("number") || lower.contains("phone"))) ||
            (lower.startsWith("get") && (lower.contains("number") || lower.contains("phone") || lower.contains("contact")))

        if (contactName != null && (hasExplicitContactWord || contactName.split(" ").size <= 2)) {
            val entities = listOf(EntityMatch(name = "person_name", value = contactName, confidence = 0.95f))
            return AssistantCommand(
                rawQuery = rawQuery,
                intent = AssistantIntent.FIND_CONTACT,
                arguments = mapOf("query" to contactName),
                confidenceScore = 0.95f,
                entities = entities
            )
        }

        // 9. Calendar / Events / Meetings: "What meetings do I have tomorrow?", "Show my upcoming calendar events", "Events last month"
        if (lower.contains("calendar") || lower.contains("upcoming event") ||
            lower.contains("event") || lower.contains("events") || lower.contains("schedule") ||
            lower.contains("meeting") || lower.contains("meetings") || lower.contains("agenda") || lower.contains("appointment")) {
            val range = when {
                lower.contains("tomorrow") -> "tomorrow"
                lower.contains("today") -> "today"
                lower.contains("last month") || lower.contains("previous month") -> "last month"
                lower.contains("this month") -> "this month"
                lower.contains("next month") -> "next month"
                lower.contains("week") -> "week"
                else -> "upcoming"
            }
            return AssistantCommand(
                rawQuery = rawQuery,
                intent = AssistantIntent.SHOW_CALENDAR_EVENTS,
                arguments = mapOf("range" to range, "rawQuery" to rawQuery),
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
        val parts = lower.split(Regex("""\s+(?:and|also)\s+"""))
        val hasContactIntent = lower.contains("number") || lower.contains("contact") || lower.contains("phone")
        val hasCallIntent = lower.contains("spoke") || lower.contains("call") || lower.contains("talked")
        val hasCalendarIntent = lower.contains("meeting") || lower.contains("schedule") || lower.contains("event")

        if (hasContactIntent && hasCallIntent) {
            val contactName = parts.firstNotNullOfOrNull { extractContactName(it) }
                ?: extractContactName(lower)
                ?: extractCallTarget(lower)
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
            val contactName = parts.firstNotNullOfOrNull { extractContactName(it) } ?: extractContactName(lower)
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

    private fun isDirectCallCommand(lower: String): Boolean {
        if (lower.contains("history") || lower.contains("missed call") || lower.contains("last call") ||
            lower.contains("who called") || (lower.contains("when") && lower.contains("call"))) {
            return false
        }
        return lower.startsWith("call ") ||
            lower.startsWith("dial ") ||
            lower.startsWith("ring ") ||
            lower.startsWith("phone ") ||
            lower.contains("make a call to ") ||
            lower.contains("place a call to ") ||
            lower.contains("call to ")
    }

    private fun extractDirectCallTarget(lower: String): String? {
        val stripped = lower
            .trim()
            .trimEnd('.', '!', '?')
            .removePrefix("please ")
            .removePrefix("can you ")
            .removePrefix("could you ")
            .removePrefix("make a call to ")
            .removePrefix("place a call to ")
            .removePrefix("call to ")
            .removePrefix("call ")
            .removePrefix("dial ")
            .removePrefix("ring ")
            .removePrefix("phone ")
            .trim()

        val cleaned = cleanSpokenNameCandidate(stripped)
        val digitsOnly = stripped.filter { it.isDigit() || it == '+' }
        if (digitsOnly.count { it.isDigit() } >= 7) {
            return digitsOnly
        }
        return if (cleaned.isNotBlank() && isValidName(cleaned)) capitalizeWords(cleaned) else null
    }

    private fun extractContactName(query: String): String? {
        val lower = query.lowercase(Locale.ROOT).trim().trimEnd('.', '!', '?')

        // Strategy 1: Explicit patterns like "contact named X", "number of his mama", "phone for X", "who is X"
        val explicitPatterns = listOf(
            Regex("""(?:contact named|named)\s+([A-Za-z0-9_'\s]+)"""),
            Regex("""(?:find|get|show|fetch)\s+([A-Za-z0-9_]+)(?:'s|\s+phone|\s+number)"""),
            Regex("""(?:phone number of|mobile number of|number of|contact of|details of|info of)\s+([A-Za-z0-9_'\s]+)"""),
            Regex("""(?:phone number for|mobile number for|number for|contact for)\s+([A-Za-z0-9_'\s]+)"""),
            Regex("""(?:who is|who's|who is a)\s+([A-Za-z0-9_'\s]+)""")
        )

        for (pattern in explicitPatterns) {
            val match = pattern.find(lower)
            val candidate = match?.groupValues?.getOrNull(1)?.let { cleanSpokenNameCandidate(it) }
            if (!candidate.isNullOrBlank() && isValidName(candidate)) {
                return capitalizeWords(candidate)
            }
        }

        // Strategy 2: Strip conversational prefixes, filler speech words, and contact suffixes
        var cleaned = lower
            .replace(Regex("""^(?:a|an|the|uh|um|hey|ok|okay)\s+"""), "")
            .trim()
        val prefixes = listOf(
            "can you please find", "can you find", "could you find",
            "do i have a contact named", "do i have contact for", "do i have a contact for",
            "do i have", "have i got",
            "what is the phone number of", "what is the number of", "what is the contact of",
            "what is", "what's", "whats", "where is",
            "give me the number of", "give me the contact of", "give me the phone of",
            "give me", "give",
            "show me the number of", "show me", "show",
            "tell me the number of", "tell me", "tell",
            "find me", "find",
            "search for", "search",
            "get me", "get",
            "look up", "lookup", "fetch", "check"
        )

        for (prefix in prefixes) {
            if (cleaned.startsWith("$prefix ")) {
                cleaned = cleaned.removePrefix("$prefix ").trim()
                break
            }
        }

        cleaned = cleanSpokenNameCandidate(cleaned)

        if (cleaned.isNotBlank() && isValidName(cleaned)) {
            return capitalizeWords(cleaned)
        }

        return null
    }

    private fun cleanSpokenNameCandidate(raw: String): String {
        var s = raw.lowercase(Locale.ROOT).trim().trimEnd('.', '!', '?')
        val suffixes = listOf(
            "'s phone number", "'s mobile number", "'s cell number",
            "'s number", "'s contact", "'s phone", "'s mobile", "'s details", "'s info", "'s",
            " phone number", " mobile number", " cell number",
            " number", " contact", " phone", " mobile", " details", " info",
            " please", " now", " on phone"
        )
        var changed = true
        while (changed) {
            changed = false
            for (suffix in suffixes) {
                if (s.endsWith(suffix)) {
                    s = s.removeSuffix(suffix).trim()
                    changed = true
                }
            }
        }

        val leadingStopTokens = setOf("the", "a", "an", "my", "his", "her", "their", "our", "these", "those", "this", "of", "to", "for", "at")
        val tokens = s.split(Regex("""\s+""")).toMutableList()
        while (tokens.size > 1 && tokens.first() in leadingStopTokens) {
            tokens.removeAt(0)
        }
        while (tokens.size > 1 && tokens.last() in setOf("please", "now", "pls")) {
            tokens.removeAt(tokens.lastIndex)
        }
        return tokens.joinToString(" ").trim()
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
        val lower = text.lowercase(Locale.ROOT).trim()
        val stopWords = setOf(
            "my", "the", "a", "an", "pdf", "file", "files", "document", "documents",
            "calculator", "camera", "all", "today", "tomorrow", "yesterday", "me", "him", "her",
            "number", "phone", "contact", "chat", "message", "event", "events", "calendar",
            "meeting", "meetings", "schedule", "upcoming", "notes", "memory",
            "what", "when", "where", "how", "who", "why", "settings", "app", "help",
            "details", "information", "info"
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
