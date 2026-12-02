package com.mnemo.intelligence.retrieval

import com.mnemo.core.model.AssistantIntent
import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.repository.MemoryRepository
import com.mnemo.intelligence.AssistantEngine
import com.mnemo.intelligence.intent.RuleBasedCommandParser
import com.mnemo.intelligence.matching.FuzzyMatchEngine
import com.mnemo.intelligence.router.ToolRouter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RetrievalOrchestratorTest {

    private lateinit var fakeRepository: FakeMemoryRepository
    private lateinit var orchestrator: RetrievalOrchestrator

    class FakeMemoryRepository : MemoryRepository {
        val items = mutableListOf<MemoryItem>()

        override suspend fun insert(item: MemoryItem) { items.add(item) }
        override suspend fun insertAll(items: List<MemoryItem>) { this.items.addAll(items) }
        override suspend fun search(query: String, limit: Int): List<MemoryItem> {
            val q = query.lowercase()
            return items.filter {
                it.title.lowercase().contains(q) ||
                it.content.lowercase().contains(q) ||
                (it.personName?.lowercase()?.contains(q) == true)
            }.take(limit)
        }
        override suspend fun getById(id: String): MemoryItem? = items.find { it.id == id }
        override suspend fun getBySource(sourceType: DataSourceType, limit: Int): List<MemoryItem> =
            items.filter { it.sourceType == sourceType }.take(limit)
        override suspend fun deleteById(id: String): Boolean = items.removeIf { it.id == id }
        override suspend fun deleteBySource(sourceType: DataSourceType): Int {
            val count = items.count { it.sourceType == sourceType }
            items.removeIf { it.sourceType == sourceType }
            return count
        }
        override suspend fun deleteAll() { items.clear() }
        override suspend fun count(): Int = items.size
        override fun observeCount(): Flow<Int> = emptyFlow()
    }

    @Before
    fun setUp() {
        fakeRepository = FakeMemoryRepository()
        orchestrator = RetrievalOrchestrator(
            memoryRepository = fakeRepository,
            parser = RuleBasedCommandParser(),
            fuzzyEngine = FuzzyMatchEngine()
        )
    }

    @Test
    fun testBlankQueryReturnsHelpfulPrompt() = runTest {
        val result = orchestrator.processQuery("   ")
        assertTrue(result.isSuccess)
        assertTrue(result.message.contains("Please specify"))
    }

    @Test
    fun testRetrieveAndRankPreservesSourceReferences() = runTest {
        fakeRepository.insert(
            MemoryItem(
                id = "item_1",
                sourceType = DataSourceType.FILE,
                title = "Android Architecture Guide",
                content = "Offline assistant architecture documentation for Android.",
                timestamp = System.currentTimeMillis(),
                sourceUri = "file:///sdcard/Download/Android_Architecture.pdf"
            )
        )

        val result = orchestrator.processQuery("Android Architecture")
        assertTrue(result.isSuccess)
        assertTrue(result.message.contains("Android Architecture Guide"))
        assertEquals(1, result.sources.size)
        assertEquals(DataSourceType.FILE, result.sources.first().sourceType)
        assertEquals("file:///sdcard/Download/Android_Architecture.pdf", result.sources.first().sourceUri)
    }

    @Test
    fun testAmbiguousCandidatesTriggerClarification() = runTest {
        // Two memories with identical relevance to query "Project Notes"
        fakeRepository.insert(
            MemoryItem(
                id = "m1",
                sourceType = DataSourceType.FILE,
                title = "Project Alpha Notes",
                content = "Details about Project Alpha kickoff.",
                timestamp = 1000L,
                sourceUri = "file:///sdcard/alpha.txt"
            )
        )
        fakeRepository.insert(
            MemoryItem(
                id = "m2",
                sourceType = DataSourceType.FILE,
                title = "Project Beta Notes",
                content = "Details about Project Beta deliverables.",
                timestamp = 2000L,
                sourceUri = "file:///sdcard/beta.txt"
            )
        )

        val result = orchestrator.buildSourceLinkedAnswer("Project Notes", fakeRepository.items)
        assertTrue("Ambiguous results must set requiresConfirmation = true", result.requiresConfirmation)
        assertTrue(result.message.contains("Which one did you mean?"))
        assertEquals(2, result.sources.size)
    }

    @Test
    fun testEmptyResultsReturnsFriendlyMessage() = runTest {
        val result = orchestrator.processQuery("SomethingCompletelyNonExistent12345")
        assertTrue(result.isSuccess)
        assertTrue(result.message.contains("I couldn't find any local information"))
        assertTrue(result.sources.isEmpty())
    }

    @Test
    fun testMultiSourceProviderReturnsSimilarExamplesAcrossSources() = runTest {
        fakeRepository.insert(
            MemoryItem(
                id = "mem_1",
                sourceType = DataSourceType.FILE,
                title = "Semester Project Notes",
                content = "Offline speech architecture review notes.",
                timestamp = 5000L
            )
        )
        val multiSourceOrchestrator = RetrievalOrchestrator(
            memoryRepository = fakeRepository,
            parser = RuleBasedCommandParser(),
            fuzzyEngine = FuzzyMatchEngine(),
            multiSourceSearchProvider = { _, _ ->
                listOf(
                    MemoryItem(
                        id = "file_1",
                        sourceType = DataSourceType.FILE,
                        title = "Mnemo_Project_Plan.pdf",
                        content = "Project schedule and offline testing milestones",
                        timestamp = 6000L,
                        sourceUri = "file:///sdcard/Download/Mnemo_Project_Plan.pdf"
                    ),
                    MemoryItem(
                        id = "msg_1",
                        sourceType = DataSourceType.MESSAGE,
                        title = "Dadu",
                        content = "Check the project document before evening",
                        timestamp = 7000L
                    )
                )
            }
        )

        val result = multiSourceOrchestrator.processQuery("Find all project document")
        assertTrue(result.isSuccess)
        assertTrue(result.sources.size >= 2)
        assertTrue(result.message.contains("Mnemo_Project_Plan.pdf"))
        assertTrue(result.message.contains("Dadu"))
    }

    @Test
    fun testArchiveSearchProviderRetrievesDecryptedRecordAndShowsOfflineNotice() = runTest {
        val cloudOrchestrator = RetrievalOrchestrator(
            memoryRepository = fakeRepository,
            parser = RuleBasedCommandParser(),
            fuzzyEngine = FuzzyMatchEngine(),
            archiveSearchProvider = { query, _ ->
                if (query.contains("consensus")) {
                    listOf(
                        MemoryItem(
                            id = "arch_1",
                            sourceType = DataSourceType.FILE,
                            title = "Study Note: Raft Consensus",
                            content = "Leader election and log replication notes decrypted locally.",
                            timestamp = 8000L
                        )
                    ) to emptyList()
                } else {
                    emptyList<MemoryItem>() to listOf("Archived offline notice")
                }
            }
        )

        val onlineHit = cloudOrchestrator.processQuery("raft consensus notes")
        assertTrue(onlineHit.isSuccess)
        assertTrue(onlineHit.message.contains("Raft Consensus"))

        val offlineHit = cloudOrchestrator.processQuery("missing archived topic")
        assertTrue(offlineHit.isSuccess)
        assertTrue(offlineHit.message.contains("Archived in Cloudflare D1"))
    }

    @Test
    fun testHistoricalNaturalLanguageDateParsingAndDeduplicatedRetrieval() = runTest {
        val tz = java.util.TimeZone.getTimeZone("Asia/Kolkata")
        val parser = com.mnemo.intelligence.context.RelativeDateParser(tz)
        val refCal = java.util.Calendar.getInstance(tz).apply {
            clear()
            set(2026, java.util.Calendar.DECEMBER, 2, 12, 0, 0)
        }
        val refMs = refCal.timeInMillis

        val exactRange = parser.extractDateRange("What did I save on November 20, 2025?", refMs)
        assertTrue(exactRange != null)
        val novRange = parser.extractDateRange("What did I save between November 1 and November 10, 2025?", refMs)
        assertTrue(novRange != null && novRange!!.endMs > novRange.startMs)
        val threeMonthsAgo = parser.extractDateRange("Find my memories from three months ago", refMs)
        assertTrue(threeMonthsAgo != null)

        val dateCal = java.util.Calendar.getInstance(tz).apply {
            clear()
            set(2025, java.util.Calendar.NOVEMBER, 20, 14, 30, 0)
        }
        val matchingTs = dateCal.timeInMillis
        fakeRepository.insert(
            MemoryItem(
                id = "hist_local_1",
                sourceType = DataSourceType.FILE,
                title = "Architecture Draft",
                content = "Zero-plaintext archive notes",
                timestamp = matchingTs
            )
        )

        val histOrchestrator = RetrievalOrchestrator(
            memoryRepository = fakeRepository,
            parser = RuleBasedCommandParser(),
            fuzzyEngine = FuzzyMatchEngine(),
            dateParser = parser,
            archiveByDateRangeProvider = { _, _ ->
                // Duplicate ID + unique archived ID should deduplicate cleanly
                listOf(
                    MemoryItem(
                        id = "hist_local_1",
                        sourceType = DataSourceType.FILE,
                        title = "Architecture Draft",
                        content = "Duplicate copy",
                        timestamp = matchingTs
                    ),
                    MemoryItem(
                        id = "hist_cloud_2",
                        sourceType = DataSourceType.FILE,
                        title = "Cloud Archived Study Note",
                        content = "Decrypted locally from D1",
                        timestamp = matchingTs + 5000L
                    )
                ) to emptyList()
            }
        )

        val items = histOrchestrator.retrieveAndRank("What did I save on November 20, 2025?")
        val ids = items.map { it.id }
        assertTrue("hist_local_1" in ids)
        assertTrue("hist_cloud_2" in ids)
        assertEquals(ids.distinct().size, ids.size)
    }

    @Test
    fun unrelatedQueryDoesNotReturnLowRelevanceNoise() = runTest {
        fakeRepository.insert(
            MemoryItem(
                id = "unrelated_1",
                sourceType = DataSourceType.MESSAGE,
                title = "Bank OTP Alert",
                content = "Do not share with anyone.",
                timestamp = 1_700_000_000_000L
            )
        )
        val noMatch = orchestrator.retrieveAndRank("xylophone quantum physics")
        assertTrue("Irrelevant memories must not be returned as fallback noise", noMatch.isEmpty())
    }

    @Test
    fun assistantEngineCallsUserByConfiguredNickname() = runTest {
        val engine = AssistantEngine(
            parser = RuleBasedCommandParser(),
            router = object : ToolRouter {
                override suspend fun routeAndExecute(command: com.mnemo.core.model.AssistantCommand): AssistantResult =
                    AssistantResult.failure("unused", com.mnemo.core.model.AssistantError.executionFailed("unused"))
            },
            retrievalOrchestrator = orchestrator,
            userNicknameProvider = { "Lokesh" }
        )
        val helpRes = engine.processQuery("help")
        assertTrue(helpRes.message.contains("Lokesh"))
        val notFoundRes = engine.processQuery("missing random item")
        assertTrue(notFoundRes.message.startsWith("Lokesh,"))
    }
}
