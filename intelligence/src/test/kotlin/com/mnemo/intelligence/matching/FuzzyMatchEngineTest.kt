package com.mnemo.intelligence.matching

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FuzzyMatchEngineTest {

    private lateinit var engine: FuzzyMatchEngine

    @Before
    fun setUp() {
        engine = FuzzyMatchEngine()
    }

    @Test
    fun testExactMatchScoresHighest() {
        val candidates = listOf("Rahul Sharma", "Rahul Kumar", "Priya")
        val results = engine.matchAndRank("Rahul Sharma", candidates) { it }

        assertFalse(results.isEmpty())
        assertEquals("Rahul Sharma", results.first().item)
        assertEquals(1.0f, results.first().score, 0.001f)
        assertEquals(MatchKind.EXACT, results.first().matchKind)
    }

    @Test
    fun testCaseInsensitiveMatch() {
        val candidates = listOf("RAHUL SHARMA", "Ankit")
        val results = engine.matchAndRank("rahul sharma", candidates) { it }

        assertEquals(1, results.size)
        assertEquals("RAHUL SHARMA", results.first().item)
        assertTrue(results.first().score >= 0.95f)
        assertEquals(MatchKind.EXACT_CASE_INSENSITIVE, results.first().matchKind)
    }

    @Test
    fun testTokenExactMatchOnFirstName() {
        val candidates = listOf("Rahul Sharma", "Amit Patel", "Pooja Verma")
        val results = engine.matchAndRank("Rahul", candidates) { it }

        assertEquals(1, results.size)
        assertEquals("Rahul Sharma", results.first().item)
        assertTrue(results.first().score >= 0.90f)
        assertEquals(MatchKind.TOKEN_EXACT, results.first().matchKind)
    }

    @Test
    fun testMisspellingAndTransposition_Rhaul() {
        // Query "Rhaul" with transposed letters 'h' and 'a' should match "Rahul Sharma"
        val candidates = listOf("Rahul Sharma", "Vikram Singh", "Deepak Chopra")
        val results = engine.matchAndRank("Rhaul", candidates, minScoreThreshold = 0.50f) { it }

        assertFalse("Expected match for typo 'Rhaul'", results.isEmpty())
        assertEquals("Rahul Sharma", results.first().item)
        assertTrue(results.first().score >= 0.70f)
        assertEquals(MatchKind.FUZZY_EDIT_DISTANCE, results.first().matchKind)
    }

    @Test
    fun testMultiWordPrefixMatch() {
        val candidates = listOf("Rahul Sharma", "Rahul Kumar", "Rohan Verma")
        val results = engine.matchAndRank("Rahul S", candidates) { it }

        assertFalse(results.isEmpty())
        assertEquals("Rahul Sharma", results.first().item)
    }

    @Test
    fun testMultipleSimilarCandidatesRankedCorrectly() {
        // Master prompt example: "Find Rhaul" -> Rahul Sharma, Rahul Kumar, Raghul Raj
        val candidates = listOf("Rahul Sharma", "Rahul Kumar", "Raghul Raj", "Suresh Raina")
        val results = engine.matchAndRank("Rhaul", candidates, minScoreThreshold = 0.45f) { it }

        assertTrue(results.size >= 3)
        // All top 3 should be variations of Rahul/Raghul
        val matchedNames = results.take(3).map { it.item }
        assertTrue(matchedNames.contains("Rahul Sharma"))
        assertTrue(matchedNames.contains("Rahul Kumar"))
        assertFalse(matchedNames.contains("Suresh Raina"))
    }

    @Test
    fun testAmbiguityDetection() {
        // Two candidates with very close scores (e.g. Rahul Sharma vs Rahul Kumar when query is "Rahul")
        val candidates = listOf("Rahul Sharma", "Rahul Kumar")
        val results = engine.matchAndRank("Rahul", candidates) { it }

        assertEquals(2, results.size)
        // Both match on token "Rahul" with identical scores -> ambiguous!
        assertTrue(engine.isAmbiguous(results, ambiguityMargin = 0.05f))
    }

    @Test
    fun testExactMatchIsNotAmbiguous() {
        val candidates = listOf("Rahul", "Rahul Sharma")
        val results = engine.matchAndRank("Rahul", candidates) { it }

        // Top candidate is verbatim exact match (score 1.0) -> not ambiguous
        assertFalse(engine.isAmbiguous(results))
    }

    @Test
    fun testMultiFieldMatching() {
        data class Contact(val name: String, val phone: String, val email: String)
        val contacts = listOf(
            Contact("Rahul Sharma", "+91 9876543210", "rahul@example.com"),
            Contact("Amit Patel", "+91 9123456789", "amit@work.com")
        )

        val results = engine.matchAndRankMultiField(
            query = "98765",
            items = contacts,
            minScoreThreshold = 0.50f,
            fieldSelectors = mapOf(
                "name" to { it.name },
                "phone" to { it.phone },
                "email" to { it.email }
            )
        )

        assertEquals(1, results.size)
        assertEquals("Rahul Sharma", results.first().item.name)
        assertEquals("phone", results.first().matchedField)
    }

    @Test
    fun testDamerauLevenshteinTranspositionDistance() {
        // "ab" vs "ba" distance is 1 transposition
        val distTransposition = engine.computeDamerauLevenshtein("ab", "ba")
        assertEquals(1, distTransposition)

        // "Rhaul" vs "Rahul"
        val distRahul = engine.computeDamerauLevenshtein("rhaul", "rahul")
        assertEquals(1, distRahul)
    }

    @Test
    fun testIrrelevantQueryReturnsEmpty() {
        val candidates = listOf("Rahul Sharma", "Vikram Malhotra")
        val results = engine.matchAndRank("Pizza Hut", candidates, minScoreThreshold = 0.50f) { it }

        assertTrue(results.isEmpty())
    }
}
