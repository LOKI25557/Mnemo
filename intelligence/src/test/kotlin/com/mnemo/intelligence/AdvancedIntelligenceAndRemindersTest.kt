package com.mnemo.intelligence

import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryEmbedding
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.ReminderItem
import com.mnemo.core.model.ReminderStatus
import com.mnemo.core.model.repository.EmbeddingRepository
import com.mnemo.core.model.repository.MemoryRepository
import com.mnemo.core.model.repository.ReminderRepository
import com.mnemo.intelligence.context.ConversationContextManager
import com.mnemo.intelligence.context.RelativeDateParser
import com.mnemo.intelligence.reminders.CommitmentExtractor
import com.mnemo.intelligence.reminders.DailyBriefGenerator
import com.mnemo.intelligence.semantic.EmbeddingIndexManager
import com.mnemo.intelligence.semantic.LocalEmbeddingEngine
import com.mnemo.intelligence.semantic.TextChunker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class AdvancedIntelligenceAndRemindersTest {

    private class InMemoryRepo : MemoryRepository {
        private val items = linkedMapOf<String, MemoryItem>()
        private val flow = MutableStateFlow(0)
        override suspend fun insert(item: MemoryItem) { items[item.id] = item; flow.value = items.size }
        override suspend fun insertAll(items: List<MemoryItem>) { items.forEach { this.items[it.id] = it }; flow.value = this.items.size }
        override suspend fun search(query: String, limit: Int) = items.values.filter {
            query.isBlank() || it.title.contains(query, true) || it.content.contains(query, true)
        }.take(limit)
        override suspend fun getById(id: String) = items[id]
        override suspend fun getBySource(sourceType: DataSourceType, limit: Int) = items.values.filter { it.sourceType == sourceType }.take(limit)
        override suspend fun deleteById(id: String) = (items.remove(id) != null).also { flow.value = items.size }
        override suspend fun deleteBySource(sourceType: DataSourceType) = 0
        override suspend fun deleteAll() { items.clear(); flow.value = 0 }
        override suspend fun count() = items.size
        override fun observeCount(): Flow<Int> = flow
    }

    private class InMemoryEmbeddingRepo : EmbeddingRepository {
        private val map = linkedMapOf<String, MemoryEmbedding>()
        override suspend fun upsertAll(embeddings: List<MemoryEmbedding>) { embeddings.forEach { map[it.id] = it } }
        override suspend fun getAll() = map.values.toList()
        override suspend fun getByMemoryId(memoryId: String) = map.values.filter { it.memoryId == memoryId }
        override suspend fun deleteByMemoryId(memoryId: String) = map.entries.removeIf { it.value.memoryId == memoryId }.let { 1 }
        override suspend fun deleteAll() { map.clear() }
        override suspend fun count() = map.size
        override suspend fun getDistinctModelVersions() = map.values.map { it.modelVersion }.distinct()
    }

    private class InMemoryReminderRepo : ReminderRepository {
        private val items = linkedMapOf<String, ReminderItem>()
        private val flow = MutableStateFlow<List<ReminderItem>>(emptyList())
        override suspend fun insert(item: ReminderItem) { items[item.id] = item; flow.value = items.values.toList() }
        override suspend fun insertAll(items: List<ReminderItem>) { items.forEach { this.items[it.id] = it }; flow.value = this.items.values.toList() }
        override suspend fun update(item: ReminderItem): Boolean {
            items[item.id] = item
            flow.value = items.values.toList()
            return true
        }
        override suspend fun updateStatus(id: String, status: ReminderStatus): Boolean {
            val existing = items[id] ?: return false
            items[id] = existing.copy(status = status)
            flow.value = items.values.toList()
            return true
        }
        override suspend fun deleteById(id: String) = (items.remove(id) != null).also { flow.value = items.values.toList() }
        override suspend fun getAll() = items.values.toList()
        override suspend fun getByStatus(status: ReminderStatus) = items.values.filter { it.status == status }
        override fun observeAll(): Flow<List<ReminderItem>> = flow
        override suspend fun deleteAll() { items.clear(); flow.value = emptyList() }
    }

    @Test
    fun relativeDateParserResolvesYesterdayTomorrowAndLastDays() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.APRIL, 15, 14, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val parser = RelativeDateParser()
        val now = cal.timeInMillis

        val yesterday = parser.extractDateRange("calls yesterday", now)!!
        assertEquals("yesterday", yesterday.label)
        assertTrue(yesterday.endMs < now)

        val tomorrow = parser.extractDateRange("meetings tomorrow", now)!!
        assertEquals("tomorrow", tomorrow.label)
        assertTrue(tomorrow.startMs > now)

        val last7 = parser.extractDateRange("last 7 days receipts", now)!!
        assertEquals("last 7 days", last7.label)
        assertTrue((last7.endMs - last7.startMs) >= 7L * 24 * 60 * 60 * 1000)
    }

    @Test
    fun conversationContextResolvesPronounsAcrossTurns() {
        val manager = ConversationContextManager()
        manager.recordTurn(
            userQuery = "Find Rahul",
            resolvedQuery = "Find Rahul",
            intent = com.mnemo.core.model.AssistantIntent.FIND_CONTACT,
            referencedPerson = "Rahul Sharma",
            referencedTopic = "Rahul Sharma",
            responseSummary = "Found Rahul Sharma"
        )

        val resolvedCall = manager.resolveFollowUp("When did I last call him?")
        assertTrue(resolvedCall.contains("Rahul Sharma"))

        val resolvedMsg = manager.resolveFollowUp("Show his messages")
        assertTrue(resolvedMsg.contains("Rahul Sharma"))
    }

    @Test
    fun semanticSearchMatchesSynonymousConcepts() = runTest {
        val memRepo = InMemoryRepo()
        val embRepo = InMemoryEmbeddingRepo()
        val engine = LocalEmbeddingEngine()
        val manager = EmbeddingIndexManager(memRepo, embRepo, engine)

        val invoiceMemory = MemoryItem(
            id = "m_invoice",
            sourceType = DataSourceType.FILE,
            title = "March utility payment receipt",
            content = "Paid INR 1850 electricity bill via UPI to Bescom",
            sourceUri = "note://1"
        )
        val gymMemory = MemoryItem(
            id = "m_gym",
            sourceType = DataSourceType.FILE,
            title = "Workout split",
            content = "Bench press, squats, and deadlifts on Monday",
            sourceUri = "note://2"
        )
        memRepo.insertAll(listOf(invoiceMemory, gymMemory))
        manager.indexBatch(listOf(invoiceMemory, gymMemory))

        val hits = manager.semanticSearch("electricity invoice", minSimilarity = 0.05f)
        assertTrue(hits.isNotEmpty())
        assertEquals("m_invoice", hits.first().memoryId)
        assertTrue(TextChunker.chunk("a ".repeat(300), maxChunkChars = 120, overlapChars = 20).size > 1)
    }

    @Test
    fun commitmentExtractorProposesWithoutAutoActivatingAndDailyBriefAggregates() = runTest {
        val memRepo = InMemoryRepo()
        val remRepo = InMemoryReminderRepo()
        val now = 1_760_000_000_000L

        val chatNote = MemoryItem(
            id = "msg_1",
            sourceType = DataSourceType.MESSAGE,
            title = "Rahul",
            content = "I will send the updated investor pitch deck tomorrow afternoon.",
            personName = "Rahul",
            timestamp = now,
            sourceUri = "whatsapp://msg_1"
        )
        memRepo.insert(chatNote)

        val extractor = CommitmentExtractor()
        val proposed = extractor.scanAndPropose(listOf(chatNote), remRepo, nowMs = now)
        assertEquals(1, proposed.size)
        assertEquals(ReminderStatus.PROPOSED, proposed.first().status)
        assertNotNull(proposed.first().dueAt)

        // Confirm duplicate scan does not duplicate proposals
        val duplicateScan = extractor.scanAndPropose(listOf(chatNote), remRepo, nowMs = now)
        assertTrue(duplicateScan.isEmpty())

        val brief = DailyBriefGenerator(memRepo, remRepo).generateBrief(nowMs = now)
        assertEquals(1, brief.proposedCommitments.size)
        assertTrue(brief.formattedSummary.contains("Smart Daily Brief"))
    }
}
