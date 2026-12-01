package com.mnemo.connectors.contacts

import java.util.Locale
import kotlin.math.max

/**
 * Pure Kotlin phonetic, emoji-tolerant, and spoken-noise-aware contact name scorer.
 * Handles Vosk STT phonetic transcriptions ("dad do" -> "Dadu", "dadoo" -> "Dadu",
 * "mums" -> "Mum ❤️", "his mama" -> "Mama", "daduuu" -> "Dadu").
 */
object ContactNameMatcher {

    private val noiseWords = setOf(
        "the", "a", "an", "my", "his", "her", "their", "our",
        "of", "to", "for", "please", "pls", "now", "hey", "ok", "okay", "mnemo", "memo"
    )

    private val relationshipAliasGroups: List<Set<String>> = listOf(
        setOf("dad", "daddy", "father", "papa", "appa", "pappa", "baba", "abbu"),
        setOf("mom", "mommy", "mum", "mummy", "mother", "amma", "maa", "ammi"),
        setOf("bro", "brother", "bhai", "bhaiya", "anna"),
        setOf("sis", "sister", "didi", "akka"),
        setOf("grandpa", "grandfather", "dada", "dadu", "thatha", "nana"),
        setOf("grandma", "grandmother", "dadi", "nani", "paati"),
        setOf("wife", "spouse", "hubby", "husband")
    )

    /**
     * Expands a relationship query word into synonymous local terms (e.g., "dad" -> ["dad", "daddy", "father", "appa", ...]).
     * Distinct family terms such as "dadu" (grandfather) vs "dad" (father) remain in separate synonym sets
     * unless mapped explicitly by user confirmation.
     */
    fun expandRelationshipTerms(rawQuery: String): List<String> {
        val tokens = extractMeaningfulTokens(rawQuery)
        if (tokens.isEmpty()) return emptyList()
        val expanded = linkedSetOf<String>()
        expanded.addAll(tokens)
        for (tok in tokens) {
            val collapsed = collapseElongation(tok)
            for (group in relationshipAliasGroups) {
                if (tok in group || collapsed in group) {
                    expanded.addAll(group)
                }
            }
        }
        return expanded.toList()
    }

    fun normalizeLetters(raw: String): String {
        return raw
            .lowercase(Locale.ROOT)
            .replace(Regex("['’]s\\b"), "")
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun extractMeaningfulTokens(raw: String): List<String> {
        val cleaned = normalizeLetters(raw)
        if (cleaned.isEmpty()) return emptyList()
        val tokens = cleaned.split(" ").filter { it.isNotBlank() }
        val filtered = tokens.filter { it !in noiseWords }
        return if (filtered.isNotEmpty()) filtered else tokens
    }

    fun collapseElongation(word: String): String {
        val sb = StringBuilder(word.length)
        for (ch in word) {
            if (sb.isEmpty() || sb.last() != ch) {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * Computes a rough phonetic consonant-vowel skeleton tolerant of Vosk STT spellings
     * (e.g., "dadu", "dadoo", "dad do", "dathu" -> similar skeleton "DD").
     */
    fun phoneticSkeleton(raw: String): String {
        var s = normalizeLetters(raw).replace(" ", "")
        if (s.isEmpty()) return ""
        s = s
            .replace("ph", "f")
            .replace("dh", "d")
            .replace("th", "t")
            .replace("bh", "b")
            .replace("kh", "k")
            .replace("gh", "g")
            .replace("sh", "s")
            .replace("ch", "c")
            .replace("ck", "k")
            .replace("q", "k")
            .replace("w", "v")
            .replace("z", "s")
            .replace(Regex("oo|ou|u+"), "u")
            .replace(Regex("ee|ea|ie|y+|i+"), "i")
            .replace(Regex("aa|a+"), "a")
            .replace(Regex("o+"), "o")
        s = collapseElongation(s)
        val first = s.first()
        val consonants = s.drop(1).filter { it !in charArrayOf('a', 'e', 'i', 'o', 'u', 'h') }
        val result = collapseElongation(first + consonants)
        return result.ifBlank { s }
    }

    fun score(rawQuery: String, rawContactName: String, phoneNumbers: List<String> = emptyList()): Float {
        val queryTokens = extractMeaningfulTokens(rawQuery)
        val nameTokens = normalizeLetters(rawContactName).split(" ").filter { it.isNotBlank() }
        if (queryTokens.isEmpty() && nameTokens.isEmpty()) return 0f

        val qJoined = queryTokens.joinToString(" ")
        val nJoined = nameTokens.joinToString(" ")
        val qCompact = queryTokens.joinToString("")
        val nCompact = nameTokens.joinToString("")
        val qTrimS = if (qCompact.endsWith("s") && qCompact.length >= 4) qCompact.dropLast(1) else qCompact
        val qCollapsed = collapseElongation(qTrimS)
        val nCollapsed = collapseElongation(nCompact)

        // 1. Exact / Compact / Elongation-collapsed full match
        if (nJoined == qJoined || nCompact == qCompact || nCompact == qTrimS) return 1.0f
        if (nCollapsed == qCollapsed && qCollapsed.length >= 2) return 0.96f

        // 1b. Relationship synonym equivalence boost (e.g. query "dad" vs contact named "Appa" / "Father")
        val expandedQueryTerms = expandRelationshipTerms(rawQuery)
        var relationshipBoost = 0f
        for (alias in expandedQueryTerms) {
            if (alias == nJoined || alias == nCompact) {
                relationshipBoost = max(relationshipBoost, 0.90f)
            } else if (alias in nameTokens) {
                relationshipBoost = max(relationshipBoost, 0.88f)
            }
        }

        // 2. Prefix / Suffix / Substring match
        if (nJoined.startsWith(qJoined) || nJoined.endsWith(qJoined)) return 0.93f
        if (nCompact.contains(qTrimS) && qTrimS.length >= 4) return 0.88f

        // 3. Token-level exact, possessive, prefix, elongation & phonetic comparisons
        var bestScore = 0f
        for (qTok in queryTokens) {
            val qBase = if (qTok.endsWith("s") && qTok.length >= 4) qTok.dropLast(1) else qTok
            val qTokCollapsed = collapseElongation(qBase)
            val qPhon = phoneticSkeleton(qBase)

            for (nTok in nameTokens) {
                val nTokCollapsed = collapseElongation(nTok)
                val nPhon = phoneticSkeleton(nTok)

                if (nTok == qTok || nTok == qBase) return 0.96f
                if (nTokCollapsed == qTokCollapsed && qTokCollapsed.length >= 2) {
                    bestScore = max(bestScore, 0.93f)
                }
                if ((nTok.startsWith(qBase) && qBase.length >= 3) || (qBase.startsWith(nTok) && nTok.length >= 3)) {
                    bestScore = max(bestScore, 0.88f)
                }
                if (nTok.contains(qBase) && qBase.length >= 4) {
                    bestScore = max(bestScore, 0.84f)
                }
                if (qPhon.isNotEmpty() && nPhon.isNotEmpty() && qPhon == nPhon && qBase.length >= 4) {
                    bestScore = max(bestScore, 0.85f)
                }

                // Typo tolerance via Levenshtein (guard short <=3-char names like "mom" vs "tom")
                val dist = levenshtein(qTokCollapsed, nTokCollapsed)
                val maxL = max(qTokCollapsed.length, nTokCollapsed.length)
                if (maxL > 0) {
                    val sim = 1.0f - (dist.toFloat() / maxL)
                    if (qTokCollapsed.length <= 3 && nTokCollapsed.length <= 3) {
                        if (qPhon == nPhon && qTokCollapsed.firstOrNull() == nTokCollapsed.firstOrNull()) {
                            bestScore = max(bestScore, 0.72f)
                        }
                    } else if (dist <= 1 && maxL >= 4) {
                        bestScore = max(bestScore, 0.82f)
                    } else if (dist <= 2 && maxL >= 5) {
                        bestScore = max(bestScore, 0.72f)
                    } else if (maxL >= 4) {
                        bestScore = max(bestScore, sim * 0.85f)
                    }
                }
            }
        }

        // 4. Collapsed multi-word Vosk split match ("dad do" -> "daddo" vs "dadu" / "dadoo" -> DD)
        if (queryTokens.size >= 2) {
            val qCompPhon = phoneticSkeleton(qCollapsed)
            for (nTok in nameTokens) {
                val nTokCollapsed = collapseElongation(nTok)
                val dist = levenshtein(qCollapsed, nTokCollapsed)
                val maxL = max(qCollapsed.length, nTokCollapsed.length)
                if (maxL > 0) {
                    val sim = 1.0f - dist.toFloat() / maxL
                    bestScore = max(bestScore, sim * 0.90f)
                }
                if (qCompPhon.isNotEmpty() && qCompPhon == phoneticSkeleton(nTok)) {
                    bestScore = max(bestScore, 0.84f)
                }
            }
        }

        // 5. Phone digit search
        val cleanQueryDigits = rawQuery.filter { it.isDigit() }
        if (cleanQueryDigits.length >= 3) {
            for (phone in phoneNumbers) {
                val digits = phone.filter { it.isDigit() }
                if (digits.contains(cleanQueryDigits)) {
                    bestScore = max(bestScore, 0.92f)
                }
            }
        }

        return max(bestScore, relationshipBoost)
    }

    private fun levenshtein(s1: String, s2: String): Int {
        val dp = Array(s1.length + 1) { IntArray(s2.length + 1) }
        for (i in 0..s1.length) dp[i][0] = i
        for (j in 0..s2.length) dp[0][j] = j
        for (i in 1..s1.length) {
            for (j in 1..s2.length) {
                val cost = if (s1[i - 1] == s2[j - 1]) 0 else 1
                dp[i][j] = minOf(dp[i - 1][j] + 1, dp[i][j - 1] + 1, dp[i - 1][j - 1] + cost)
            }
        }
        return dp[s1.length][s2.length]
    }
}
