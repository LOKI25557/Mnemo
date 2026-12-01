package com.mnemo.intelligence.ingestion

import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.UUID

data class ParsedWhatsAppMessage(
    val timestampMs: Long,
    val rawTimestamp: String,
    val sender: String,
    val body: String,
    val isSystemMessage: Boolean = false
)

data class WhatsAppParsePreview(
    val chatName: String,
    val totalLines: Int,
    val parsedMessages: Int,
    val skippedSystemMessages: Int,
    val skippedMediaPlaceholders: Int,
    val participants: List<String>,
    val earliestTimestampMs: Long?,
    val latestTimestampMs: Long?,
    val messages: List<ParsedWhatsAppMessage>
)

/**
 * Pure Kotlin parser for exported WhatsApp `.txt` chat transcripts (Android & iOS exports).
 * Handles multiple locale date/time formats, narrow no-break spaces, multiline messages,
 * system notices, and converts threads into deduplicated [MemoryItem] entries.
 */
object WhatsAppChatParser {

    // Android & iOS common WhatsApp export line headers
    private val bracketPattern = Regex(
        "^\\[(\\d{1,4}[/.-]\\d{1,2}[/.-]\\d{2,4},\\s+\\d{1,2}:\\d{2}(?::\\d{2})?(?:\\s?[APap][Mm])?)\\]\\s+([^:]+):\\s?(.*)$"
    )

    private val dashMessagePattern = Regex(
        "^(\\d{1,4}[/.-]\\d{1,2}[/.-]\\d{2,4},\\s+\\d{1,2}:\\d{2}(?::\\d{2})?(?:\\s?[APap][Mm])?)\\s+-\\s+([^:]+):\\s?(.*)$"
    )

    private val dashSystemPattern = Regex(
        "^(\\d{1,4}[/.-]\\d{1,2}[/.-]\\d{2,4},\\s+\\d{1,2}:\\d{2}(?::\\d{2})?(?:\\s?[APap][Mm])?)\\s+-\\s+(.*)$"
    )

    private val bracketSystemPattern = Regex(
        "^\\[(\\d{1,4}[/.-]\\d{1,2}[/.-]\\d{2,4},\\s+\\d{1,2}:\\d{2}(?::\\d{2})?(?:\\s?[APap][Mm])?)\\]\\s+(.*)$"
    )

    private val systemPhrases = listOf(
        "messages and calls are end-to-end encrypted",
        "messages to this chat and calls are now secured with end-to-end encryption",
        "created group",
        "changed the subject from",
        "changed this group's icon",
        "added you",
        "left",
        "removed",
        "security code changed",
        "missed voice call",
        "missed video call",
        "this message was deleted",
        "you deleted this message",
        "waiting for this message"
    )

    private val mediaPlaceholders = setOf(
        "<media omitted>",
        "image omitted",
        "video omitted",
        "audio omitted",
        "sticker omitted",
        "document omitted",
        "gif omitted"
    )

    private val dateFormats = listOf(
        "dd/MM/yyyy, hh:mm:ss a",
        "dd/MM/yyyy, h:mm:ss a",
        "dd/MM/yyyy, hh:mm a",
        "dd/MM/yyyy, h:mm a",
        "dd/MM/yyyy, HH:mm:ss",
        "dd/MM/yyyy, HH:mm",
        "dd/MM/yy, hh:mm a",
        "dd/MM/yy, h:mm a",
        "dd/MM/yy, HH:mm:ss",
        "dd/MM/yy, HH:mm",
        "MM/dd/yyyy, h:mm a",
        "MM/dd/yy, h:mm a",
        "MM/dd/yyyy, HH:mm",
        "MM/dd/yy, HH:mm",
        "yyyy-MM-dd, HH:mm:ss",
        "yyyy-MM-dd, HH:mm",
        "dd.MM.yyyy, HH:mm:ss",
        "dd.MM.yyyy, HH:mm",
        "dd.MM.yy, HH:mm"
    ).map { pattern ->
        SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
    }

    fun parsePreview(
        rawText: String,
        chatName: String = "WhatsApp Chat",
        skipSystemMessages: Boolean = true,
        skipMediaPlaceholders: Boolean = true
    ): WhatsAppParsePreview {
        val cleaned = rawText
            .removePrefix("\uFEFF")
            .replace('\u202F', ' ')
            .replace('\u00A0', ' ')
            .replace("\r\n", "\n")

        val lines = cleaned.lines()
        val parsed = mutableListOf<ParsedWhatsAppMessage>()
        var current: ParsedWhatsAppMessage? = null
        var skippedSystem = 0
        var skippedMedia = 0
        val fallbackBaseTime = System.currentTimeMillis()

        fun flushCurrent() {
            val candidate = current ?: return
            current = null
            if (candidate.isSystemMessage && skipSystemMessages) {
                skippedSystem++
                return
            }
            val normalizedBody = candidate.body.trim()
            if (normalizedBody.isEmpty()) return
            if (skipMediaPlaceholders && mediaPlaceholders.contains(normalizedBody.lowercase(Locale.ROOT))) {
                skippedMedia++
                return
            }
            if (skipSystemMessages && isKnownSystemNotice(normalizedBody)) {
                skippedSystem++
                return
            }
            parsed.add(candidate.copy(body = normalizedBody))
        }

        for (rawLine in lines) {
            val line = rawLine.trimEnd()
            if (line.isBlank()) {
                current?.let { current = it.copy(body = "${it.body}\n") }
                continue
            }

            val bracketMsg = bracketPattern.matchEntire(line)
            val dashMsg = if (bracketMsg == null) dashMessagePattern.matchEntire(line) else null

            if (bracketMsg != null || dashMsg != null) {
                flushCurrent()
                val match = (bracketMsg ?: dashMsg)!!
                val rawDate = match.groupValues[1].trim()
                val sender = match.groupValues[2].trim()
                val body = match.groupValues[3]
                val ts = parseTimestamp(rawDate, parsed.lastOrNull()?.timestampMs ?: fallbackBaseTime)
                current = ParsedWhatsAppMessage(
                    timestampMs = ts,
                    rawTimestamp = rawDate,
                    sender = sender,
                    body = body,
                    isSystemMessage = false
                )
                continue
            }

            val dashSys = dashSystemPattern.matchEntire(line)
            val bracketSys = if (dashSys == null) bracketSystemPattern.matchEntire(line) else null
            if (dashSys != null || bracketSys != null) {
                flushCurrent()
                val match = (dashSys ?: bracketSys)!!
                val rawDate = match.groupValues[1].trim()
                val body = match.groupValues[2]
                val ts = parseTimestamp(rawDate, parsed.lastOrNull()?.timestampMs ?: fallbackBaseTime)
                current = ParsedWhatsAppMessage(
                    timestampMs = ts,
                    rawTimestamp = rawDate,
                    sender = "System",
                    body = body,
                    isSystemMessage = true
                )
                continue
            }

            // Multiline continuation
            if (current != null) {
                val existing = current!!
                current = existing.copy(body = if (existing.body.isEmpty()) line else "${existing.body}\n$line")
            }
        }
        flushCurrent()

        val participants = parsed
            .filter { !it.isSystemMessage && it.sender.isNotBlank() }
            .map { it.sender }
            .distinct()

        return WhatsAppParsePreview(
            chatName = chatName,
            totalLines = lines.size,
            parsedMessages = parsed.size,
            skippedSystemMessages = skippedSystem,
            skippedMediaPlaceholders = skippedMedia,
            participants = participants,
            earliestTimestampMs = parsed.minOfOrNull { it.timestampMs },
            latestTimestampMs = parsed.maxOfOrNull { it.timestampMs },
            messages = parsed
        )
    }

    /**
     * Converts parsed messages into grouped conversational [MemoryItem] records
     * (windowed by sender/time gap so FTS + semantic retrieval keep conversational context intact).
     */
    fun toMemoryItems(
        preview: WhatsAppParsePreview,
        archiveId: String = UUID.randomUUID().toString().take(12),
        sourceUri: String = "whatsapp://export/$archiveId",
        maxMessagesPerChunk: Int = 6,
        maxGapMs: Long = 20 * 60 * 1000L
    ): List<MemoryItem> {
        if (preview.messages.isEmpty()) return emptyList()

        val groups = mutableListOf<List<ParsedWhatsAppMessage>>()
        var buffer = mutableListOf<ParsedWhatsAppMessage>()

        for (msg in preview.messages) {
            val prev = buffer.lastOrNull()
            val exceedsSize = buffer.size >= maxMessagesPerChunk
            val exceedsGap = prev != null && (msg.timestampMs - prev.timestampMs) > maxGapMs
            if (buffer.isNotEmpty() && (exceedsSize || exceedsGap)) {
                groups.add(buffer.toList())
                buffer = mutableListOf()
            }
            buffer.add(msg)
        }
        if (buffer.isNotEmpty()) {
            groups.add(buffer.toList())
        }

        return groups.mapIndexed { idx, chunk ->
            val participants = chunk.map { it.sender }.distinct()
            val primaryPerson = participants.firstOrNull { !it.equals("You", ignoreCase = true) }
                ?: participants.firstOrNull()
            val formattedBody = chunk.joinToString("\n") { "${it.sender}: ${it.body}" }
            val contentHash = sha256("${preview.chatName}|${chunk.first().rawTimestamp}|$formattedBody")

            MemoryItem(
                id = "wa_${archiveId}_${idx}_${contentHash.take(10)}",
                sourceType = DataSourceType.MESSAGE,
                title = "${preview.chatName} (${participants.joinToString(", ")})",
                content = formattedBody,
                personName = primaryPerson,
                timestamp = chunk.last().timestampMs,
                sourceUri = sourceUri,
                metadata = mapOf(
                    "origin" to "whatsapp_export",
                    "archiveId" to archiveId,
                    "chatName" to preview.chatName,
                    "participants" to participants.joinToString(", "),
                    "messageCount" to chunk.size.toString(),
                    "sha256" to contentHash
                )
            )
        }
    }

    private fun isKnownSystemNotice(body: String): Boolean {
        val lower = body.lowercase(Locale.ROOT)
        return systemPhrases.any { lower.contains(it) }
    }

    private fun parseTimestamp(raw: String, fallbackMs: Long): Long {
        val normalized = raw
            .replace('\u202F', ' ')
            .replace('\u00A0', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
        for (formatter in dateFormats) {
            try {
                val parsed = synchronized(formatter) { formatter.parse(normalized) }
                if (parsed != null) return parsed.time
            } catch (_: Exception) {}
        }
        return fallbackMs
    }

    private fun sha256(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
