package com.mnemo.intelligence.semantic

import java.util.Locale
import kotlin.math.sqrt

/**
 * Lightweight, strictly offline on-device semantic embedding generator using signed feature hashing
 * across normalized word unigrams, bigrams, character n-grams, and domain synonym expansion.
 *
 * Designed to fit safely within constrained mobile RAM (no multi-GB neural runtime overhead)
 * while enabling semantic similarity ranking, synonym recall, and morphological matching.
 */
class LocalEmbeddingEngine(
    val dimension: Int = DEFAULT_DIMENSION,
    val modelVersion: String = MODEL_VERSION
) {

    private val synonymGroups: Map<String, List<String>> = buildMap {
        val groups = listOf(
            listOf("meeting", "event", "calendar", "schedule", "appointment", "sync", "call"),
            listOf("call", "phone", "spoke", "dial", "missed", "voicemail"),
            listOf("message", "chat", "text", "whatsapp", "notification", "sms", "sent"),
            listOf("file", "document", "pdf", "note", "report", "slides", "sheet", "doc"),
            listOf("invoice", "bill", "payment", "pay", "receipt", "reimburse", "expense", "rent"),
            listOf("flight", "trip", "travel", "ticket", "airport", "hotel", "booking"),
            listOf("promise", "commitment", "deadline", "due", "todo", "remind", "reminder", "task"),
            listOf("deadline", "submit", "deliver", "send", "review", "finish")
        )
        for (group in groups) {
            for (word in group) {
                val existing = get(word).orEmpty()
                put(word, (existing + group).distinct())
            }
        }
    }

    fun embed(text: String): FloatArray {
        val vector = FloatArray(dimension)
        val tokens = tokenize(text)
        if (tokens.isEmpty()) return vector

        for (i in tokens.indices) {
            val token = tokens[i]
            val stem = lightStem(token)

            // Word unigram + stem (strongest weight)
            addSignedFeature(vector, "w:$token", 1.8f)
            if (stem != token) {
                addSignedFeature(vector, "s:$stem", 1.3f)
            }

            // Semantic synonym expansion (softer weight)
            synonymGroups[stem]?.forEach { syn ->
                if (syn != stem) {
                    addSignedFeature(vector, "syn:$syn", 0.55f)
                }
            }

            // Bigram phrase capture
            if (i + 1 < tokens.size) {
                addSignedFeature(vector, "b:${stem}_${lightStem(tokens[i + 1])}", 1.1f)
            }

            // Character 3-grams & 4-grams for typo & morphology tolerance
            if (token.length >= 4) {
                val padded = "#$token#"
                for (c in 0..padded.length - 4) {
                    addSignedFeature(vector, "c4:${padded.substring(c, c + 4)}", 0.35f)
                }
            }
        }

        return l2Normalize(vector)
    }

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0f
        var normA = 0f
        var normB = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            normA += a[i] * a[i]
            normB += b[i] * b[i]
        }
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom > 1e-6f) (dot / denom).coerceIn(-1f, 1f) else 0f
    }

    private fun tokenize(text: String): List<String> {
        return text
            .lowercase(Locale.ROOT)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 2 && !STOP_WORDS.contains(it) }
    }

    private fun lightStem(token: String): String {
        return when {
            token.length > 5 && token.endsWith("ing") -> token.dropLast(3)
            token.length > 4 && token.endsWith("ed") -> token.dropLast(2)
            token.length > 4 && token.endsWith("es") -> token.dropLast(2)
            token.length > 3 && token.endsWith("s") && !token.endsWith("ss") -> token.dropLast(1)
            else -> token
        }
    }

    private fun addSignedFeature(vector: FloatArray, feature: String, weight: Float) {
        val h1 = fnv1a32(feature)
        val bucket = ((h1 and 0x7FFF_FFFF) % dimension)
        val sign = if ((fnv1a32("sign:$feature") and 1) == 0) 1f else -1f
        vector[bucket] += sign * weight
    }

    private fun fnv1a32(input: String): Int {
        var hash = -0x7ee3623b // 0x811c9dc5
        for (i in input.indices) {
            hash = hash xor input[i].code
            hash *= 0x01000193
        }
        return hash
    }

    private fun l2Normalize(vector: FloatArray): FloatArray {
        var sumSq = 0f
        for (v in vector) sumSq += v * v
        if (sumSq <= 1e-8f) return vector
        val invNorm = 1f / sqrt(sumSq)
        for (i in vector.indices) vector[i] *= invNorm
        return vector
    }

    companion object {
        const val DEFAULT_DIMENSION = 192
        const val MODEL_VERSION = "mnemo-ngram-hash-v1"

        private val STOP_WORDS = setOf(
            "the", "and", "for", "with", "that", "this", "from", "have", "what",
            "when", "where", "which", "who", "did", "was", "were", "are", "you",
            "your", "about", "into", "over", "show", "find", "tell", "me", "my"
        )
    }
}
