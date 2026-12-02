package com.mnemo.intelligence.voice

import com.mnemo.core.model.AssistantIntent
import com.mnemo.core.model.vault.RelationshipMapping
import com.mnemo.intelligence.intent.RuleBasedCommandParser
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

enum class CorrectionDecisionKind {
    UNCHANGED,
    AUTO_APPLIED,
    NEEDS_CONFIRMATION
}

data class CorrectionCandidate(
    val targetLabel: String,
    val targetId: String,
    val contextType: String,
    val phoneNumber: String? = null,
    val confidence: Float,
    val reason: String
)

data class SpeechCorrectionResult(
    val rawTranscript: String,
    val correctedTranscript: String,
    val detectedIntent: AssistantIntent,
    val extractedEntity: String?,
    val selectedCandidate: CorrectionCandidate?,
    val alternativesConsidered: List<String> = emptyList(),
    val confidence: Float,
    val decision: CorrectionDecisionKind,
    val confirmationPrompt: String? = null
)

/**
 * Offline contextual speech correction engine bridging raw speech transcripts and [AssistantEngine].
 *
 * Combines text normalization, Indian-English phonetic transforms, Jaro-Winkler & Damerau-Levenshtein
 * string similarities, multi-word phonetic folding, confirmed encrypted dictionary aliases, and
 * N-best recognition alternative reranking against actual on-device contacts & installed applications.
 *
 * Strict safety rules:
 * - Never globally hardcodes phrases like "the do" -> "Dadu" outside matching contact/app contexts.
 * - Never invents contacts/apps that do not exist in the provided contextual vocabulary.
 * - Never leaves unrelated sentences modified.
 * - Never writes confidential speech transcripts to persistent storage.
 */
class ContextualSpeechCorrector(
    private val commandParser: RuleBasedCommandParser = RuleBasedCommandParser()
) {

    fun correct(
        rawTranscript: String,
        vocabulary: ContextualVocabularySnapshot,
        alternatives: List<String> = emptyList()
    ): SpeechCorrectionResult {
        val rawClean = normalizeWhitespace(rawTranscript)
        if (rawClean.isBlank()) {
            return SpeechCorrectionResult(
                rawTranscript = rawTranscript,
                correctedTranscript = "",
                detectedIntent = AssistantIntent.UNKNOWN,
                extractedEntity = null,
                selectedCandidate = null,
                alternativesConsidered = alternatives,
                confidence = 0f,
                decision = CorrectionDecisionKind.UNCHANGED
            )
        }

        val allHypotheses = (listOf(rawClean) + alternatives.map { normalizeWhitespace(it) })
            .filter { it.isNotBlank() }
            .distinct()

        // 1. Evaluate all ASR hypotheses (N-best alternative reranking)
        var bestEval: HypothesisEvaluation? = null
        for ((hypIndex, hyp) in allHypotheses.withIndex()) {
            val eval = evaluateSingleHypothesis(hyp, hypIndex, vocabulary)
            if (bestEval == null || eval.rerankScore > bestEval.rerankScore) {
                bestEval = eval
            }
        }

        val chosen = bestEval ?: return SpeechCorrectionResult(
            rawTranscript = rawClean,
            correctedTranscript = rawClean,
            detectedIntent = commandParser.parse(rawClean).intent,
            extractedEntity = null,
            selectedCandidate = null,
            alternativesConsidered = allHypotheses,
            confidence = 1f,
            decision = CorrectionDecisionKind.UNCHANGED
        )

        val candidate = chosen.topCandidate
        if (candidate == null || chosen.intent == AssistantIntent.UNKNOWN) {
            return SpeechCorrectionResult(
                rawTranscript = rawClean,
                correctedTranscript = chosen.normalizedHypothesis,
                detectedIntent = chosen.intent,
                extractedEntity = chosen.extractedEntity,
                selectedCandidate = null,
                alternativesConsidered = allHypotheses,
                confidence = 1f,
                decision = CorrectionDecisionKind.UNCHANGED
            )
        }

        // Exact match requires no rewrite prompt
        if (candidate.targetLabel.equals(chosen.extractedEntity, ignoreCase = true)) {
            return SpeechCorrectionResult(
                rawTranscript = rawClean,
                correctedTranscript = chosen.normalizedHypothesis,
                detectedIntent = chosen.intent,
                extractedEntity = chosen.extractedEntity,
                selectedCandidate = candidate,
                alternativesConsidered = allHypotheses,
                confidence = candidate.confidence,
                decision = CorrectionDecisionKind.UNCHANGED
            )
        }

        val secondScore = chosen.secondCandidateScore
        val margin = candidate.confidence - secondScore
        val learnedAliasExact = vocabulary.confirmedAliases.any {
            it.confirmedByUser &&
                chosen.extractedEntity != null &&
                it.alias.equals(chosen.extractedEntity, ignoreCase = true) &&
                it.contactName.equals(candidate.targetLabel, ignoreCase = true)
        }

        val isHighConfidenceAuto = learnedAliasExact ||
            (candidate.confidence >= AUTO_APPLY_CONFIDENCE && margin >= AMBIGUITY_MARGIN)
        val isMediumConfidenceConfirm = !isHighConfidenceAuto &&
            candidate.confidence >= CONFIRM_MIN_CONFIDENCE

        return when {
            isHighConfidenceAuto -> {
                val rewritten = rewriteEntityInTranscript(
                    hypothesis = chosen.normalizedHypothesis,
                    extractedEntity = chosen.extractedEntity,
                    replacement = candidate.targetLabel
                )
                SpeechCorrectionResult(
                    rawTranscript = rawClean,
                    correctedTranscript = rewritten,
                    detectedIntent = chosen.intent,
                    extractedEntity = chosen.extractedEntity,
                    selectedCandidate = candidate,
                    alternativesConsidered = allHypotheses,
                    confidence = candidate.confidence,
                    decision = CorrectionDecisionKind.AUTO_APPLIED
                )
            }
            isMediumConfidenceConfirm -> {
                SpeechCorrectionResult(
                    rawTranscript = rawClean,
                    correctedTranscript = chosen.normalizedHypothesis,
                    detectedIntent = chosen.intent,
                    extractedEntity = chosen.extractedEntity,
                    selectedCandidate = candidate,
                    alternativesConsidered = allHypotheses,
                    confidence = candidate.confidence,
                    decision = CorrectionDecisionKind.NEEDS_CONFIRMATION,
                    confirmationPrompt = "Did you mean ${candidate.targetLabel}?"
                )
            }
            else -> {
                SpeechCorrectionResult(
                    rawTranscript = rawClean,
                    correctedTranscript = chosen.normalizedHypothesis,
                    detectedIntent = chosen.intent,
                    extractedEntity = chosen.extractedEntity,
                    selectedCandidate = null,
                    alternativesConsidered = allHypotheses,
                    confidence = candidate.confidence,
                    decision = CorrectionDecisionKind.UNCHANGED
                )
            }
        }
    }

    private fun evaluateSingleHypothesis(
        hypothesis: String,
        hypothesisIndex: Int,
        vocabulary: ContextualVocabularySnapshot
    ): HypothesisEvaluation {
        val cleaned = normalizeCommandPrefixes(hypothesis)
        val parsed = commandParser.parse(cleaned)
        val intent = parsed.intent

        val isStandaloneShort = intent == AssistantIntent.UNKNOWN &&
            cleaned.split(Regex("\\s+")).size in 1..4 &&
            !isNonEntityContextPhrase(cleaned, cleaned, intent)

        // Only perform entity speech-correction for contact/call/app/message intents or short standalone spoken names/apps
        val contextType = when (intent) {
            AssistantIntent.CALL_CONTACT,
            AssistantIntent.FIND_CONTACT,
            AssistantIntent.SHOW_CALL_HISTORY,
            AssistantIntent.SEARCH_MESSAGES -> RelationshipMapping.CONTEXT_CONTACT
            AssistantIntent.OPEN_APPLICATION -> RelationshipMapping.CONTEXT_APP
            else -> if (isStandaloneShort) {
                RelationshipMapping.CONTEXT_CONTACT
            } else {
                return HypothesisEvaluation(
                    normalizedHypothesis = cleaned,
                    intent = intent,
                    extractedEntity = null,
                    topCandidate = null,
                    secondCandidateScore = 0f,
                    rerankScore = if (hypothesisIndex == 0) 0.5f else 0.3f
                )
            }
        }

        val entityRaw = when (intent) {
            AssistantIntent.OPEN_APPLICATION -> parsed.arguments["appName"]
            AssistantIntent.CALL_CONTACT -> {
                val stripped = extractRawEntityAfterCallVerb(cleaned)
                stripped ?: parsed.arguments["query"]
            }
            AssistantIntent.FIND_CONTACT,
            AssistantIntent.SHOW_CALL_HISTORY,
            AssistantIntent.SEARCH_MESSAGES -> {
                val stripped = extractRawEntityAfterLookupPhrase(cleaned)
                stripped ?: if (cleaned.startsWith("the ", ignoreCase = true) && cleaned.split(Regex("\\s+")).size == 2) {
                    cleaned
                } else {
                    parsed.arguments["query"]
                }
            }
            else -> if (isStandaloneShort) {
                extractTrailingEntityFromQuestion(cleaned) ?: cleaned
            } else null
        }?.trim()?.trimEnd('.', '!', '?')
        val entity = entityRaw

        if (entity.isNullOrBlank()) {
            return HypothesisEvaluation(
                normalizedHypothesis = cleaned,
                intent = intent,
                extractedEntity = null,
                topCandidate = null,
                secondCandidateScore = 0f,
                rerankScore = if (hypothesisIndex == 0) 0.45f else 0.25f
            )
        }

        // Guard: do not rewrite if trailing words indicate non-contact conceptual phrasing
        if (isNonEntityContextPhrase(cleaned, entity, intent)) {
            return HypothesisEvaluation(
                normalizedHypothesis = cleaned,
                intent = intent,
                extractedEntity = entity,
                topCandidate = null,
                secondCandidateScore = 0f,
                rerankScore = 0.2f
            )
        }

        val ranked = when (contextType) {
            RelationshipMapping.CONTEXT_APP -> scoreAppCandidates(entity, vocabulary.apps)
            else -> {
                val contactMatches = scoreContactCandidates(entity, vocabulary.contacts, vocabulary.confirmedAliases)
                if (isStandaloneShort && (contactMatches.firstOrNull()?.confidence ?: 0f) < 0.72f) {
                    (contactMatches + scoreAppCandidates(entity, vocabulary.apps)).sortedByDescending { it.confidence }
                } else {
                    contactMatches
                }
            }
        }

        val top = ranked.firstOrNull()
        val secondScore = ranked.getOrNull(1)?.confidence ?: 0f
        val rankBonus = if (hypothesisIndex == 0) 0.03f else 0f
        val rerankScore = (top?.confidence ?: 0.3f) + rankBonus

        return HypothesisEvaluation(
            normalizedHypothesis = cleaned,
            intent = intent,
            extractedEntity = entity,
            topCandidate = top,
            secondCandidateScore = secondScore,
            rerankScore = rerankScore
        )
    }

    private fun isNonEntityContextPhrase(
        cleanedQuery: String,
        entity: String,
        intent: AssistantIntent
    ): Boolean {
        val lower = cleanedQuery.lowercase(Locale.ROOT)
        val eLower = entity.lowercase(Locale.ROOT)
        if (intent == AssistantIntent.SEARCH_MESSAGES && (eLower == "today" || eLower == "yesterday" || eLower == "recent")) {
            return true
        }
        return lower.contains("do and don't") ||
            lower.contains("do list") ||
            lower.contains("to do list") ||
            lower.contains("what is the do") ||
            lower.contains("what's up with ") ||
            lower.contains("whats up with ")
    }

    private fun scoreContactCandidates(
        entity: String,
        contacts: List<ContactVocabularyEntry>,
        confirmedAliases: List<RelationshipMapping>
    ): List<CorrectionCandidate> {
        val candidates = mutableListOf<CorrectionCandidate>()
        val entityLower = entity.lowercase(Locale.ROOT).trim()

        // 1. Exact user-confirmed learned alias match takes top precedence
        for (alias in confirmedAliases) {
            if (alias.confirmedByUser && alias.alias.trim().lowercase(Locale.ROOT) == entityLower) {
                val matchingContact = contacts.firstOrNull {
                    it.contactId == alias.contactId || it.displayName.equals(alias.contactName, ignoreCase = true)
                }
                if (matchingContact != null || contacts.isEmpty()) {
                    candidates.add(
                        CorrectionCandidate(
                            targetLabel = matchingContact?.displayName ?: alias.contactName,
                            targetId = matchingContact?.contactId ?: alias.contactId,
                            contextType = RelationshipMapping.CONTEXT_CONTACT,
                            phoneNumber = matchingContact?.primaryPhone ?: alias.phoneNumber,
                            confidence = 0.99f,
                            reason = "Matched user-confirmed alias '${alias.alias}'"
                        )
                    )
                }
            }
        }

        // 2. Compare against each actual on-device contact name and nickname
        for (contact in contacts) {
            val termsToCheck = listOf(contact.displayName) + contact.nicknames
            var bestScore = 0f
            var bestReason = ""

            for (term in termsToCheck) {
                val (s, reason) = computeIndianEnglishSimilarity(entityLower, term.lowercase(Locale.ROOT).trim())
                if (s > bestScore) {
                    bestScore = s
                    bestReason = reason
                }
            }

            // Also check similarity with confirmed aliases pointing to this contact
            for (alias in confirmedAliases) {
                if (alias.confirmedByUser &&
                    (alias.contactId == contact.contactId || alias.contactName.equals(contact.displayName, ignoreCase = true))
                ) {
                    val (s, _) = computeIndianEnglishSimilarity(entityLower, alias.alias.lowercase(Locale.ROOT))
                    if (s * 0.96f > bestScore) {
                        bestScore = s * 0.96f
                        bestReason = "Fuzzy match on confirmed alias '${alias.alias}'"
                    }
                }
            }

            if (bestScore >= 0.45f) {
                candidates.add(
                    CorrectionCandidate(
                        targetLabel = contact.displayName,
                        targetId = contact.contactId,
                        contextType = RelationshipMapping.CONTEXT_CONTACT,
                        phoneNumber = contact.primaryPhone,
                        confidence = bestScore,
                        reason = bestReason
                    )
                )
            }
        }

        return candidates
            .sortedByDescending { it.confidence }
            .distinctBy { it.targetId.ifBlank { it.targetLabel.lowercase(Locale.ROOT) } }
    }

    private fun scoreAppCandidates(
        entity: String,
        apps: List<AppVocabularyEntry>
    ): List<CorrectionCandidate> {
        val entityLower = entity.lowercase(Locale.ROOT).trim()
        val results = mutableListOf<CorrectionCandidate>()
        for (app in apps) {
            val labels = (listOf(app.label) + app.aliases).distinct()
            var best = 0f
            var bestReason = ""
            for (lbl in labels) {
                val (s, reason) = computeIndianEnglishSimilarity(entityLower, lbl.lowercase(Locale.ROOT).trim())
                if (s > best) {
                    best = s
                    bestReason = reason
                }
            }
            if (best >= 0.55f) {
                results.add(
                    CorrectionCandidate(
                        targetLabel = app.label,
                        targetId = app.packageName,
                        contextType = RelationshipMapping.CONTEXT_APP,
                        confidence = best,
                        reason = bestReason
                    )
                )
            }
        }
        return results.sortedByDescending { it.confidence }
    }

    /**
     * Multi-signal Indian-English speech similarity combining exact match, token prefix,
     * Jaro-Winkler distance, Damerau-Levenshtein edit distance, and Indian-English phonetic equivalence.
     */
    fun computeIndianEnglishSimilarity(spokenRaw: String, targetRaw: String): Pair<Float, String> {
        val spoken = normalizeLettersAndSpaces(spokenRaw)
        val target = normalizeLettersAndSpaces(targetRaw)
        if (spoken.isBlank() || target.isBlank()) return 0f to "blank"

        if (spoken == target) return 1.0f to "Exact match"

        val spokenCompact = spoken.replace(" ", "")
        val targetCompact = target.replace(" ", "")
        if (spokenCompact == targetCompact) return 0.97f to "Compact exact match"

        // Multi-word filler-aware core tokens
        val spokenTokens = spoken.split(" ").filter { it.isNotBlank() }
        val targetTokens = target.split(" ").filter { it.isNotBlank() }

        // Token exact match for multi-word contact names ("Rahul Sharma" vs "Rahul")
        if (spokenTokens.size == 1 && spokenTokens[0].length >= 3 && targetTokens.any { it == spokenTokens[0] }) {
            return 0.94f to "Matched contact token"
        }

        // Jaro-Winkler & Damerau-Levenshtein on compact form
        val jw = jaroWinklerSimilarity(spokenCompact, targetCompact)
        val dlDist = damerauLevenshtein(spokenCompact, targetCompact)
        val maxLen = max(spokenCompact.length, targetCompact.length)
        val dlSim = if (maxLen > 0) 1.0f - dlDist.toFloat() / maxLen.toFloat() else 0f

        // Indian-English acoustic phonetic transform (general rule-based, not single-word hardcoding)
        val spokenPhon = indianEnglishPhonetic(spokenCompact)
        val targetPhon = indianEnglishPhonetic(targetCompact)
        val phonJw = jaroWinklerSimilarity(spokenPhon, targetPhon)
        val phonDist = damerauLevenshtein(spokenPhon, targetPhon)
        val phonMax = max(spokenPhon.length, targetPhon.length)
        val phonSim = if (phonMax > 0) 1.0f - phonDist.toFloat() / phonMax.toFloat() else 0f

        // Consonant skeleton match (e.g. "whats up" -> "wtsp" == "whatsapp" -> "wtsp")
        val spokenCons = consonantSkeleton(spokenPhon)
        val targetCons = consonantSkeleton(targetPhon)
        val sameConsSkeleton = spokenCons.length >= 2 && spokenCons == targetCons
        val consJw = jaroWinklerSimilarity(spokenCons, targetCons)

        val exactPhonMatch = spokenPhon == targetPhon && spokenPhon.length >= 2
        val coreTokensNoFiller = spokenTokens.filter { it !in SPEECH_FILLER_TOKENS }.ifEmpty { spokenTokens }
        val corePhon = indianEnglishPhonetic(coreTokensNoFiller.joinToString(""))
        val exactCorePhon = corePhon == targetPhon && corePhon.length >= 2

        val phoneticPrefixBoost = if (spokenPhon.length >= 4 &&
            targetPhon.length >= 4 &&
            (spokenPhon.startsWith(targetPhon) || targetPhon.startsWith(spokenPhon))
        ) {
            0.86f
        } else 0f

        val multiSignal = maxOf(
            if (exactPhonMatch) 0.90f else 0f,
            if (exactCorePhon) 0.87f else 0f,
            phoneticPrefixBoost,
            if (sameConsSkeleton && phonJw >= 0.72f) 0.86f else if (sameConsSkeleton) 0.80f else 0f,
            (jw * 0.40f + dlSim * 0.25f + phonJw * 0.20f + phonSim * 0.15f),
            if (targetTokens.size >= 2) {
                targetTokens.maxOf { tok ->
                    val tPhon = indianEnglishPhonetic(tok)
                    val sPhon = indianEnglishPhonetic(spokenCompact)
                    val base = (jaroWinklerSimilarity(spokenCompact, tok) * 0.55f +
                        jaroWinklerSimilarity(sPhon, tPhon) * 0.45f)
                    if (tok.startsWith(spokenCompact) && spokenCompact.length >= 3) max(base, 0.85f) else base
                }
            } else 0f
        )

        // Short word length guard so 2-3 char accidental substrings don't over-trigger
        val score = if (spokenCompact.length <= 3 && targetCompact.length <= 3 && !exactPhonMatch && !sameConsSkeleton) {
            if (spokenCompact.firstOrNull() != targetCompact.firstOrNull()) multiSignal * 0.65f else multiSignal * 0.85f
        } else if (spokenCompact.firstOrNull() != targetCompact.firstOrNull() &&
            spokenPhon.firstOrNull() != targetPhon.firstOrNull() &&
            consJw < 0.7f
        ) {
            multiSignal * 0.78f
        } else {
            multiSignal
        }

        val reason = when {
            exactPhonMatch || exactCorePhon -> "Indian-English phonetic match"
            sameConsSkeleton -> "Consonant-skeleton phonetic match"
            jw >= 0.85f -> "High Jaro-Winkler similarity"
            else -> "Combined phonetic & edit-distance match"
        }

        return score.coerceIn(0f, 1f) to reason
    }

    /**
     * Algorithmic Indian-English phonetic encoder bridging en-US Vosk acoustic substitutions:
     * - voiced dental fricative /ð/ ("th" in "the") <-> /d/ ("d" in "Dadu")
     * - bilabial /v/ <-> /w/ ("what's" <-> "whats")
     * - aspirated stops & geminates ("dh/bh/kh/ph", "pp/tt/mm") collapsed cleanly
     * - final unstressed "-er"/"-ar" <-> "-a" ("upper" -> "apa", "amma" -> "ama")
     * - leading/unstressed central vowels merged gently (`e`/`a`/`u` -> `a`, `o`/`u` -> `u`)
     */
    internal fun indianEnglishPhonetic(input: String): String {
        var s = input.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
        if (s.isEmpty()) return ""
        s = s
            .replace(Regex("tio?n|sio?n"), "san")
            .replace(Regex("c(?=[aou])"), "k")
            .replace("ph", "f")
            .replace("wh", "v")
            .replace("dh", "d")
            .replace("th", "d")
            .replace("bh", "b")
            .replace("kh", "k")
            .replace("gh", "g")
            .replace("sh", "s")
            .replace("ch", "c")
            .replace("ck", "k")
            .replace("qu", "k")
            .replace("q", "k")
            .replace("w", "v")
            .replace("z", "s")
            .replace(Regex("er$|ar$|or$"), "a")
            .replace(Regex("oo+|ou"), "U")
            .replace(Regex("[ou]$"), "U")
            .replace(Regex("ee+|ea|ie|y+|i+"), "i")
            .replace("o", "U")
            .replace("u", "a")
            .replace(Regex("[ae]+"), "a")
            .replace("U", "u")
        val sb = StringBuilder(s.length)
        for (ch in s) {
            if (sb.isEmpty() || sb.last() != ch) sb.append(ch)
        }
        return sb.toString()
    }

    internal fun consonantSkeleton(phonetic: String): String {
        if (phonetic.isEmpty()) return ""
        val filtered = phonetic.filter { it !in charArrayOf('a', 'e', 'i', 'o', 'u', 'h') }
        val base = filtered.ifBlank { phonetic }
        val sb = StringBuilder(base.length)
        for (ch in base) {
            if (sb.isEmpty() || sb.last() != ch) sb.append(ch)
        }
        return sb.toString()
    }

    fun jaroWinklerSimilarity(s1: String, s2: String): Float {
        if (s1 == s2) return 1.0f
        if (s1.isEmpty() || s2.isEmpty()) return 0.0f

        val matchDistance = max(0, max(s1.length, s2.length) / 2 - 1)
        val s1Matches = BooleanArray(s1.length)
        val s2Matches = BooleanArray(s2.length)

        var matches = 0
        for (i in s1.indices) {
            val start = max(0, i - matchDistance)
            val end = min(i + matchDistance + 1, s2.length)
            for (j in start until end) {
                if (s2Matches[j] || s1[i] != s2[j]) continue
                s1Matches[i] = true
                s2Matches[j] = true
                matches++
                break
            }
        }
        if (matches == 0) return 0.0f

        var transpositions = 0
        var k = 0
        for (i in s1.indices) {
            if (!s1Matches[i]) continue
            while (!s2Matches[k]) k++
            if (s1[i] != s2[k]) transpositions++
            k++
        }

        val m = matches.toFloat()
        val jaro = ((m / s1.length) + (m / s2.length) + ((m - transpositions / 2.0f) / m)) / 3.0f
        var prefix = 0
        for (i in 0 until min(4, min(s1.length, s2.length))) {
            if (s1[i] == s2[i]) prefix++ else break
        }
        return (jaro + prefix * 0.1f * (1.0f - jaro)).coerceIn(0f, 1f)
    }

    private fun damerauLevenshtein(s1: String, s2: String): Int {
        if (s1.isEmpty()) return s2.length
        if (s2.isEmpty()) return s1.length
        val d = Array(s1.length + 1) { IntArray(s2.length + 1) }
        for (i in 0..s1.length) d[i][0] = i
        for (j in 0..s2.length) d[0][j] = j
        for (i in 1..s1.length) {
            for (j in 1..s2.length) {
                val cost = if (s1[i - 1] == s2[j - 1]) 0 else 1
                d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
                if (i > 1 && j > 1 && s1[i - 1] == s2[j - 2] && s1[i - 2] == s2[j - 1]) {
                    d[i][j] = min(d[i][j], d[i - 2][j - 2] + 1)
                }
            }
        }
        return d[s1.length][s2.length]
    }

    private fun normalizeCommandPrefixes(raw: String): String {
        var q = normalizeWhitespace(raw)
        q = q.replace(Regex("^(?:hey|ok|okay)\\s+mnemo\\b[:,]?\\s*", RegexOption.IGNORE_CASE), "")
        q = q.replace(Regex("^(?:called|cold|col|carl|all)\\s+([A-Za-z])", RegexOption.IGNORE_CASE)) { m ->
            "call ${m.groupValues[1]}"
        }
        return q.trim()
    }

    private fun normalizeWhitespace(raw: String): String =
        raw.trim().replace(Regex("\\s+"), " ")

    private fun normalizeLettersAndSpaces(raw: String): String =
        raw.lowercase(Locale.ROOT)
            .replace("'", "")
            .replace("’", "")
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun extractTrailingEntityFromQuestion(cleaned: String): String? {
        val m = Regex(
            """^(?:who\s+is|tell\s+me\s+about|details\s+(?:of|about|for)|search(?:\s+for)?|about|find|where\s+is)\s+(.+)$""",
            RegexOption.IGNORE_CASE
        ).find(cleaned.trim())
        return m?.groupValues?.getOrNull(1)?.trim()?.trimEnd('.', '!', '?')?.takeIf { it.isNotBlank() }
    }

    private fun extractRawEntityAfterCallVerb(cleaned: String): String? {
        val m = Regex("""^(?:please\s+|can you\s+|could you\s+)?(?:call to|call|dial|ring|phone)\s+(.+)$""", RegexOption.IGNORE_CASE)
            .find(cleaned.trim())
        return m?.groupValues?.getOrNull(1)?.trim()?.trimEnd('.', '!', '?')
    }

    private fun extractRawEntityAfterLookupPhrase(cleaned: String): String? {
        val lower = cleaned.trim().trimEnd('.', '!', '?')
        val m1 = Regex("""^(?:get|find|show|fetch|give me|tell me|what is|what's)\s+(?:the\s+number\s+of\s+|number\s+of\s+|contact\s+of\s+)?(.+?)(?:\s+number|\s+contact|\s+phone|['’]s\s+number|['’]s\s+contact|['’]s\s+phone|['’]s)?$""", RegexOption.IGNORE_CASE)
            .find(lower)
        val cand = m1?.groupValues?.getOrNull(1)?.trim() ?: return null
        // Preserve leading "the " when paired with short syllable like "the do", else let parser's entity stand
        return if (cand.startsWith("the ", ignoreCase = true) && cand.split(Regex("\\s+")).size == 2) cand else null
    }

    private fun rewriteEntityInTranscript(
        hypothesis: String,
        extractedEntity: String?,
        replacement: String
    ): String {
        if (extractedEntity.isNullOrBlank()) return hypothesis
        val escaped = Regex.escape(extractedEntity)
        val replaced = hypothesis.replaceFirst(Regex("(?i)\\b$escaped\\b"), replacement)
        return if (replaced != hypothesis) replaced else hypothesis
    }

    private data class HypothesisEvaluation(
        val normalizedHypothesis: String,
        val intent: AssistantIntent,
        val extractedEntity: String?,
        val topCandidate: CorrectionCandidate?,
        val secondCandidateScore: Float,
        val rerankScore: Float
    )

    companion object {
        const val AUTO_APPLY_CONFIDENCE = 0.78f
        const val CONFIRM_MIN_CONFIDENCE = 0.56f
        const val AMBIGUITY_MARGIN = 0.06f
        private val SPEECH_FILLER_TOKENS = setOf("a", "an", "the", "to", "of", "for")
    }
}
