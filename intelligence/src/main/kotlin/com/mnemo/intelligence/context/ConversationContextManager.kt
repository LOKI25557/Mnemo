package com.mnemo.intelligence.context

import com.mnemo.core.model.AssistantIntent
import java.util.Locale

data class ConversationTurn(
    val userQuery: String,
    val resolvedQuery: String,
    val intent: AssistantIntent,
    val referencedPerson: String? = null,
    val referencedTopic: String? = null,
    val responseSummary: String = "",
    val timestampMs: Long = System.currentTimeMillis()
)

/**
 * Maintains multi-turn conversation state across Assistant turns so follow-up questions
 * like "When did I last call him?" or "What about tomorrow?" resolve deterministically.
 */
class ConversationContextManager(
    private val maxTurns: Int = 12
) {
    private val turns = ArrayDeque<ConversationTurn>()

    @Volatile
    var lastPerson: String? = null
        private set

    @Volatile
    var lastTopic: String? = null
        private set

    @Volatile
    var lastIntent: AssistantIntent? = null
        private set

    private val personPronouns = Regex("\\b(him|her|his|their|them|he|she|they)\\b", RegexOption.IGNORE_CASE)
    private val itemPronouns = Regex("\\b(it|that|this|those)\\b", RegexOption.IGNORE_CASE)

    fun resolveFollowUp(rawQuery: String): String {
        val trimmed = rawQuery.trim()
        if (trimmed.isBlank()) return trimmed

        var resolved = trimmed
        val person = lastPerson
        if (!person.isNullOrBlank() && personPronouns.containsMatchIn(resolved)) {
            resolved = personPronouns.replace(resolved) { match ->
                val token = match.value.lowercase(Locale.ROOT)
                if (token == "his" || token == "her" || token == "their") "${person}'s" else person
            }
        }

        val topic = lastTopic
        if (!topic.isNullOrBlank() && itemPronouns.containsMatchIn(resolved) &&
            resolved.split(Regex("\\s+")).size <= 8
        ) {
            resolved = itemPronouns.replace(resolved, topic)
        }

        // Elliptical time follow-ups like "What about tomorrow?" or "And yesterday?"
        val lower = resolved.lowercase(Locale.ROOT)
        if ((lower.startsWith("what about ") || lower.startsWith("how about ") || lower.startsWith("and ")) &&
            lastIntent == AssistantIntent.SHOW_CALENDAR_EVENTS
        ) {
            resolved = "$resolved events calendar"
        }

        return resolved
    }

    fun recordTurn(
        userQuery: String,
        resolvedQuery: String,
        intent: AssistantIntent,
        referencedPerson: String?,
        referencedTopic: String?,
        responseSummary: String
    ) {
        if (!referencedPerson.isNullOrBlank()) {
            lastPerson = referencedPerson
        }
        if (!referencedTopic.isNullOrBlank()) {
            lastTopic = referencedTopic
        }
        lastIntent = intent

        turns.addLast(
            ConversationTurn(
                userQuery = userQuery,
                resolvedQuery = resolvedQuery,
                intent = intent,
                referencedPerson = referencedPerson,
                referencedTopic = referencedTopic,
                responseSummary = responseSummary.take(300)
            )
        )
        while (turns.size > maxTurns) {
            turns.removeFirst()
        }
    }

    fun getHistory(): List<ConversationTurn> = turns.toList()

    fun clear() {
        turns.clear()
        lastPerson = null
        lastTopic = null
        lastIntent = null
    }
}
