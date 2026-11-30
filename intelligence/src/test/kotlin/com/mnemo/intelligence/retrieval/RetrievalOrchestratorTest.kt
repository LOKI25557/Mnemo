package com.mnemo.intelligence.retrieval

import com.mnemo.core.model.AssistantIntent
import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.repository.MemoryRepository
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
}
