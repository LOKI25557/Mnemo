package com.mnemo.intelligence.semantic

/**
 * Splits long memory text into overlapping word-aligned chunks for semantic indexing.
 */
object TextChunker {

    fun chunk(
        text: String,
        maxChunkChars: Int = 360,
        overlapChars: Int = 60
    ): List<String> {
        val cleaned = text.trim().replace(Regex("\\s+"), " ")
        if (cleaned.isEmpty()) return emptyList()
        if (cleaned.length <= maxChunkChars) return listOf(cleaned)

        val chunks = mutableListOf<String>()
        var start = 0
        while (start < cleaned.length) {
            val rawEnd = (start + maxChunkChars).coerceAtMost(cleaned.length)
            val end = if (rawEnd < cleaned.length) {
                val lastSpace = cleaned.lastIndexOf(' ', rawEnd)
                if (lastSpace > start + maxChunkChars / 2) lastSpace else rawEnd
            } else {
                rawEnd
            }
            val piece = cleaned.substring(start, end).trim()
            if (piece.isNotEmpty()) {
                chunks.add(piece)
            }
            if (end >= cleaned.length) break
            start = (end - overlapChars).coerceAtLeast(start + 1)
        }
        return chunks
    }
}
