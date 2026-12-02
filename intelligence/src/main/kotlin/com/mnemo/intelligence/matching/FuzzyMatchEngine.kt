package com.mnemo.intelligence.matching

import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Reusable, high-performance, deterministic fuzzy matching and ranking engine.
 *
 * Operates strictly on-device with zero network calls and zero probabilistic hallucinations.
 * Provides Damerau-Levenshtein distance calculation (with character transposition tolerance),
 * tokenization, word-boundary scoring, prefix boosts, and explainable match diagnostics.
 */
class FuzzyMatchEngine {

    /**
     * Matches and ranks a collection of candidate items against a query string.
     *
     * @param query The user's input or search term.
     * @param items Candidates to evaluate.
     * @param minScoreThreshold Minimum similarity score (0.0f - 1.0f) required for inclusion.
     * @param selector Function extracting the text representation to score against.
     * @return Ranked list of matches sorted in descending order of relevance.
     */
    fun <T> matchAndRank(
        query: String,
        items: Iterable<T>,
        minScoreThreshold: Float = 0.45f,
        selector: (T) -> String
    ): List<FuzzyMatchResult<T>> {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return emptyList()

        return items.mapNotNull { item ->
            val targetText = selector(item).trim()
            val evaluation = evaluateMatch(cleanQuery, targetText)
            if (evaluation.score >= minScoreThreshold) {
                FuzzyMatchResult(
                    item = item,
                    score = evaluation.score,
                    matchKind = evaluation.kind,
                    explanation = evaluation.explanation,
                    matchedValue = targetText
                )
            } else {
                null
            }
        }.sorted()
    }

    /**
     * Matches and ranks candidates across multiple candidate text fields (e.g. name, email, phone).
     */
    fun <T> matchAndRankMultiField(
        query: String,
        items: Iterable<T>,
        minScoreThreshold: Float = 0.45f,
        fieldSelectors: Map<String, (T) -> String>
    ): List<FuzzyMatchResult<T>> {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return emptyList()

        return items.mapNotNull { item ->
            var bestEvaluation: MatchEvaluation? = null
            var bestFieldName = ""
            var bestValue = ""

            for ((fieldName, selector) in fieldSelectors) {
                val text = selector(item).trim()
                if (text.isBlank()) continue
                val evaluation = evaluateMatch(cleanQuery, text)
                if (bestEvaluation == null || evaluation.score > bestEvaluation.score) {
                    bestEvaluation = evaluation
                    bestFieldName = fieldName
                    bestValue = text
                }
            }

            if (bestEvaluation != null && bestEvaluation.score >= minScoreThreshold) {
                FuzzyMatchResult(
                    item = item,
                    score = bestEvaluation.score,
                    matchKind = bestEvaluation.kind,
                    explanation = "${bestEvaluation.explanation} in $bestFieldName",
                    matchedField = bestFieldName,
                    matchedValue = bestValue
                )
            } else {
                null
            }
        }.sorted()
    }

    /**
     * Determines whether the top results are ambiguous (i.e. top candidates have very close scores),
     * signaling that the assistant should ask for clarification rather than making an arbitrary choice.
     */
    fun <T> isAmbiguous(
        results: List<FuzzyMatchResult<T>>,
        ambiguityMargin: Float = 0.08f,
        minCandidates: Int = 2
    ): Boolean {
        if (results.size < minCandidates) return false
        val topScore = results[0].score
        // If top result is an exact match (score >= 0.98), it is not ambiguous
        if (topScore >= 0.98f) return false

        val secondScore = results[1].score
        return (topScore - secondScore) <= ambiguityMargin
    }

    /**
     * Evaluates the match quality between a query and a single target string.
     */
    fun evaluateMatch(query: String, target: String): MatchEvaluation {
        if (query.isEmpty() || target.isEmpty()) {
            return MatchEvaluation(0.0f, MatchKind.NONE, "Empty query or target")
        }

        // 1. Verbatim exact match
        if (query == target) {
            return MatchEvaluation(1.0f, MatchKind.EXACT, "Exact verbatim match")
        }

        val qLower = query.lowercase(Locale.ROOT)
        val tLower = target.lowercase(Locale.ROOT)

        // 2. Case-insensitive exact match
        if (qLower == tLower) {
            return MatchEvaluation(0.96f, MatchKind.EXACT_CASE_INSENSITIVE, "Exact case-insensitive match")
        }

        val targetTokens = tLower.split(Regex("""[\s,._\-/@+]+""")).filter { it.isNotBlank() }

        // 3. Token-level exact match (e.g. "Rahul" matching "Rahul Sharma")
        for (token in targetTokens) {
            if (token == qLower) {
                return MatchEvaluation(0.94f, MatchKind.TOKEN_EXACT, "Matched word token '$token' exactly")
            }
        }

        // 4. Direct prefix match on full target
        if (tLower.startsWith(qLower)) {
            val lengthRatio = qLower.length.toFloat() / tLower.length.toFloat()
            val score = 0.88f + (lengthRatio * 0.08f)
            return MatchEvaluation(score, MatchKind.PREFIX, "Target starts with query '$query'")
        }

        // 5. Token-level prefix match (e.g. "Rah" matching token "Rahul")
        for (token in targetTokens) {
            if (token.startsWith(qLower)) {
                val ratio = qLower.length.toFloat() / token.length.toFloat()
                val score = 0.82f + (ratio * 0.08f)
                return MatchEvaluation(score, MatchKind.TOKEN_PREFIX, "Prefix match on word token '$token'")
            }
        }

        // 6. Substring match
        if (tLower.contains(qLower)) {
            val score = 0.78f
            return MatchEvaluation(score, MatchKind.SUBSTRING, "Query is substring of target")
        }

        // 7. Multi-word phrase token overlap (e.g. query "Rahul S" against "Rahul Sharma")
        val queryTokens = qLower.split(Regex("""[\s,._\-/@+]+""")).filter { it.isNotBlank() }
        if (queryTokens.size > 1 && targetTokens.isNotEmpty()) {
            var matchedTokens = 0
            for (qt in queryTokens) {
                if (targetTokens.any { tt -> tt.startsWith(qt) || computeDamerauLevenshtein(qt, tt) <= 1 }) {
                    matchedTokens++
                }
            }
            if (matchedTokens == queryTokens.size) {
                return MatchEvaluation(0.89f, MatchKind.PARTIAL, "All query words matched target tokens")
            } else if (matchedTokens > 0) {
                val fraction = matchedTokens.toFloat() / queryTokens.size.toFloat()
                if (fraction >= 0.5f) {
                    return MatchEvaluation(0.65f * fraction + 0.15f, MatchKind.PARTIAL, "$matchedTokens of ${queryTokens.size} words matched")
                }
            }
        }

        // 8. Damerau-Levenshtein edit distance on whole string
        val fullDist = computeDamerauLevenshtein(qLower, tLower)
        val maxLen = max(qLower.length, tLower.length)
        val wholeStringSimilarity = if (maxLen > 0) 1.0f - (fullDist.toFloat() / maxLen.toFloat()) else 0.0f

        // 9. Damerau-Levenshtein edit distance against individual tokens
        var bestTokenScore = 0.0f
        var bestTokenExplanation = ""

        for (token in targetTokens) {
            val dist = computeDamerauLevenshtein(qLower, token)
            val tokenMax = max(qLower.length, token.length)
            val sim = 1.0f - (dist.toFloat() / tokenMax.toFloat())

            // Boost for single-character transposition or substitution on words >= 4 chars
            // e.g. "Rhaul" vs "Rahul" (dist = 1 transposition -> high score)
            if (dist == 1 && qLower.length >= 4) {
                val boostedScore = max(0.85f, sim)
                if (boostedScore > bestTokenScore) {
                    bestTokenScore = boostedScore
                    bestTokenExplanation = "Typo match on '$token' (edit distance 1)"
                }
            } else if (dist <= 2 && qLower.length >= 4) {
                val boostedScore = max(0.74f, sim)
                if (boostedScore > bestTokenScore) {
                    bestTokenScore = boostedScore
                    bestTokenExplanation = "Near typo match on '$token' (edit distance $dist)"
                }
            } else if (sim > bestTokenScore) {
                bestTokenScore = sim
                bestTokenExplanation = "Fuzzy edit similarity to '$token'"
            }
        }

        val finalFuzzyScore = max(wholeStringSimilarity * 0.85f, bestTokenScore)
        if (finalFuzzyScore >= 0.45f) {
            val explanation = if (bestTokenScore >= wholeStringSimilarity * 0.85f) {
                bestTokenExplanation
            } else {
                "Fuzzy match on full text (edit distance $fullDist)"
            }
            return MatchEvaluation(finalFuzzyScore, MatchKind.FUZZY_EDIT_DISTANCE, explanation)
        }

        // 10. Phonetic offline STT fallback (handles split spoken mishearings like "do the ded" -> "Dadu")
        if (qLower.length >= 3) {
            val speechFillers = setOf("the", "a", "an", "to", "of")
            val qCompact = queryTokens.filter { it !in speechFillers }.ifEmpty { queryTokens }.joinToString("")
            val qPhon = phoneticKey(qCompact)
            if (qPhon.length >= 2) {
                for (token in targetTokens) {
                    val tPhon = phoneticKey(token)
                    if (tPhon.length >= 2 && qPhon.first() == tPhon.first()) {
                        val pDist = computeDamerauLevenshtein(qPhon, tPhon)
                        val pMax = max(qPhon.length, tPhon.length)
                        val pSim = 1.0f - pDist.toFloat() / pMax.toFloat()
                        if (pSim >= 0.72f || (qPhon.toSet() == tPhon.toSet() && token.length >= 4 && qCompact.length >= 4)) {
                            val phonScore = max(0.58f, pSim * 0.78f)
                            return MatchEvaluation(
                                phonScore,
                                MatchKind.FUZZY_EDIT_DISTANCE,
                                "Phonetic offline speech match on '$token'"
                            )
                        }
                    }
                }
            }
        }

        return MatchEvaluation(0.0f, MatchKind.NONE, "No match")
    }

    private fun phoneticKey(raw: String): String {
        val letters = raw.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
        if (letters.isEmpty()) return ""
        val collapsed = buildString {
            for (ch in letters) {
                if (isEmpty() || last() != ch) append(ch)
            }
        }
        val first = collapsed.first()
        val consonants = collapsed.drop(1).filter { it !in charArrayOf('a', 'e', 'i', 'o', 'u', 'h') }
        return (first + consonants)
    }

    /**
     * Damerau-Levenshtein distance algorithm:
     * Computes the minimum number of insertions, deletions, substitutions, and adjacent transpositions.
     */
    fun computeDamerauLevenshtein(s1: String, s2: String): Int {
        val len1 = s1.length
        val len2 = s2.length
        if (len1 == 0) return len2
        if (len2 == 0) return len1

        val d = Array(len1 + 1) { IntArray(len2 + 1) }

        for (i in 0..len1) d[i][0] = i
        for (j in 0..len2) d[0][j] = j

        for (i in 1..len1) {
            for (j in 1..len2) {
                val cost = if (s1[i - 1] == s2[j - 1]) 0 else 1
                d[i][j] = min(
                    min(d[i - 1][j] + 1, d[i][j - 1] + 1), // deletion, insertion
                    d[i - 1][j - 1] + cost                 // substitution
                )
                // Transposition of adjacent characters (e.g. 'ah' <-> 'ha')
                if (i > 1 && j > 1 && s1[i - 1] == s2[j - 2] && s1[i - 2] == s2[j - 1]) {
                    d[i][j] = min(d[i][j], d[i - 2][j - 2] + 1)
                }
            }
        }
        return d[len1][len2]
    }

    data class MatchEvaluation(
        val score: Float,
        val kind: MatchKind,
        val explanation: String
    )
}
