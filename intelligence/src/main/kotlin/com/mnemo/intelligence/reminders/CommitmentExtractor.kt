package com.mnemo.intelligence.reminders

import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.ReminderItem
import com.mnemo.core.model.ReminderStatus
import com.mnemo.core.model.repository.ReminderRepository
import com.mnemo.intelligence.context.RelativeDateParser
import java.security.MessageDigest
import java.util.Locale

/**
 * Extracts commitments, promises, deadlines, tasks, and payment obligations from local
 * memory items while strictly marking suggestions as [ReminderStatus.PROPOSED] so the user
 * retains approval control before scheduling notifications.
 */
class CommitmentExtractor(
    private val dateParser: RelativeDateParser = RelativeDateParser()
) {

    private val commitmentPatterns = listOf(
        Regex("\\b(?:i['’]?ll|i will|we will|promised to|need to|have to|must|remember to|don't forget to)\\s+([^.!?\n]{6,100})", RegexOption.IGNORE_CASE),
        Regex("\\b(?:deadline|due|submit|deliver|pay|reimburse|send|review|call back)\\b[^.!?\n]{4,90}", RegexOption.IGNORE_CASE)
    )

    fun extractCandidates(
        items: List<MemoryItem>,
        nowMs: Long = System.currentTimeMillis()
    ): List<ReminderItem> {
        val results = mutableListOf<ReminderItem>()
        val seenKeys = HashSet<String>()

        for (item in items) {
            val lines = item.content.lines()
                .map { it.trim() }
                .filter { it.length >= 10 }

            for (line in lines) {
                val matchedText = findCommitmentPhrase(line) ?: continue
                val cleanTitle = matchedText
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
                    .take(120)

                val dedupKey = "${item.id}|${cleanTitle.lowercase(Locale.ROOT)}"
                if (!seenKeys.add(dedupKey)) continue

                val dateRange = dateParser.extractDateRange(line, nowMs = nowMs)
                val dueAt = dateRange?.let { (it.startMs + it.endMs) / 2 }

                val deterministicId = "comm_${sha256Short(dedupKey)}"
                results.add(
                    ReminderItem(
                        id = deterministicId,
                        title = cleanTitle,
                        notes = "From ${item.title}: ${line.take(160)}",
                        dueAt = dueAt,
                        status = ReminderStatus.PROPOSED,
                        sourceMemoryId = item.id,
                        sourceUri = item.sourceUri ?: "memory://${item.id}",
                        personName = item.personName,
                        createdAt = nowMs,
                        updatedAt = nowMs
                    )
                )
            }
        }
        return results
    }

    suspend fun scanAndPropose(
        items: List<MemoryItem>,
        reminderRepository: ReminderRepository,
        nowMs: Long = System.currentTimeMillis()
    ): List<ReminderItem> {
        val candidates = extractCandidates(items, nowMs)
        if (candidates.isEmpty()) return emptyList()

        val existingIds = reminderRepository.getAll().map { it.id }.toSet()
        val fresh = candidates.filter { it.id !in existingIds }
        if (fresh.isNotEmpty()) {
            reminderRepository.insertAll(fresh)
        }
        return fresh
    }

    private fun findCommitmentPhrase(line: String): String? {
        for (pattern in commitmentPatterns) {
            val match = pattern.find(line)
            if (match != null) {
                return match.value.trim()
            }
        }
        return null
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(16)
    }
}
