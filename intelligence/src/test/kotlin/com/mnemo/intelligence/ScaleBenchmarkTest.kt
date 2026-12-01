package com.mnemo.intelligence

import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryEmbedding
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.repository.EmbeddingRepository
import com.mnemo.core.model.repository.MemoryRepository
import com.mnemo.intelligence.matching.FuzzyMatchEngine
import com.mnemo.intelligence.semantic.EmbeddingIndexManager
import com.mnemo.intelligence.semantic.LocalEmbeddingEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import kotlin.system.measureNanoTime

/**
 * Automated JVM scale benchmark measuring synthetic dataset ingestion, SHA-256 deduplication,
 * fuzzy matching latency, semantic embedding indexing & cosine retrieval latency, and heap delta
 * for 1,000 and 10,000 records.
 */
class ScaleBenchmarkTest {

    private class DedupInMemoryRepo : MemoryRepository {
        private val items = LinkedHashMap<String, MemoryItem>()
        private val hashIndex = HashSet<String>()

        override suspend fun insert(item: MemoryItem) {
            val hash = sha256("${item.sourceType.name}|${item.title}|${item.content}")
            if (hashIndex.add(hash)) {
                items[item.id] = item
            }
        }

        override suspend fun insertAll(items: List<MemoryItem>) {
            for (item in items) insert(item)
        }

        override suspend fun search(query: String, limit: Int): List<MemoryItem> {
            val q = query.lowercase()
            return items.values.asSequence()
                .filter { q.isBlank() || it.title.lowercase().contains(q) || it.content.lowercase().contains(q) }
                .take(limit)
                .toList()
        }

        override suspend fun getById(id: String): MemoryItem? = items[id]
        override suspend fun getBySource(sourceType: DataSourceType, limit: Int): List<MemoryItem> =
            items.values.filter { it.sourceType == sourceType }.take(limit)

        override suspend fun deleteById(id: String): Boolean = items.remove(id) != null
        override suspend fun deleteBySource(sourceType: DataSourceType): Int {
            val ids = items.values.filter { it.sourceType == sourceType }.map { it.id }
            ids.forEach { items.remove(it) }
            return ids.size
        }

        override suspend fun deleteAll() {
            items.clear()
            hashIndex.clear()
        }

        override suspend fun count(): Int = items.size
        override fun observeCount(): Flow<Int> = emptyFlow()

        private fun sha256(raw: String): String =
            MessageDigest.getInstance("SHA-256")
                .digest(raw.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
    }

    private class InMemoryEmbeddingRepo : EmbeddingRepository {
        private val store = ArrayList<MemoryEmbedding>()
        private val byMemory = HashMap<String, MutableList<MemoryEmbedding>>()

        override suspend fun upsertAll(embeddings: List<MemoryEmbedding>) {
            for (emb in embeddings) {
                store.add(emb)
                byMemory.getOrPut(emb.memoryId) { mutableListOf() }.add(emb)
            }
        }

        override suspend fun getAll(): List<MemoryEmbedding> = store
        override suspend fun getByMemoryId(memoryId: String): List<MemoryEmbedding> =
            byMemory[memoryId].orEmpty()

        override suspend fun deleteByMemoryId(memoryId: String): Int {
            val removed = byMemory.remove(memoryId)?.size ?: 0
            if (removed > 0) {
                store.removeAll { it.memoryId == memoryId }
            }
            return removed
        }

        override suspend fun deleteAll() {
            store.clear()
            byMemory.clear()
        }

        override suspend fun count(): Int = store.size
        override suspend fun getDistinctModelVersions(): List<String> =
            store.map { it.modelVersion }.distinct()
    }

    @Test
    fun benchmark1kAnd10kSyntheticScale() = runTest {
        runScaleSuite(size = 1_000)
        runScaleSuite(size = 10_000)
    }

    private suspend fun runScaleSuite(size: Int) {
        val runtime = Runtime.getRuntime()
        System.gc()
        val baselineBytes = runtime.totalMemory() - runtime.freeMemory()

        val synthetic = (0 until size).map { i ->
            val src = DataSourceType.entries[i % DataSourceType.entries.size]
            MemoryItem(
                id = "bench_${size}_$i",
                sourceType = src,
                title = when (i) {
                    size / 2 -> "Quarterly Finance Review Goa Trip Summary"
                    else -> "Synthetic Record #$i — Project Milestone Update"
                },
                content = if (i == size / 2) {
                    "Discussed invoice settlement, quarterly travel itinerary, and Goa alumni meetup schedule."
                } else {
                    "Routine engineering log entry #$i covering architecture notes, local sprint tasks, and build validation."
                },
                personName = if (i % 4 == 0) "Dadu" else "Teammate ${i % 50}",
                timestamp = 1_760_000_000_000L + i * 60_000L
            )
        }

        val repo = DedupInMemoryRepo()
        val embRepo = InMemoryEmbeddingRepo()
        val embeddingEngine = LocalEmbeddingEngine()
        val indexManager = EmbeddingIndexManager(repo, embRepo, embeddingEngine)
        val fuzzy = FuzzyMatchEngine()

        val ingestNs = measureNanoTime {
            repo.insertAll(synthetic)
        }
        assertEquals(size, repo.count())

        // Verify dedup rejects duplicate batch cleanly
        val dedupNs = measureNanoTime {
            repo.insertAll(synthetic.take(200))
        }
        assertEquals(size, repo.count())

        val indexNs = measureNanoTime {
            indexManager.indexBatch(synthetic)
        }
        assertTrue(embRepo.count() >= size)

        val keywordSearchNs = measureNanoTime {
            val found = repo.search("Goa alumni meetup", limit = 20)
            assertTrue(found.isNotEmpty())
        }

        var fuzzyMatchesCount = 0
        val fuzzySearchNs = measureNanoTime {
            val ranked = fuzzy.matchAndRank(
                query = "Goa meetup",
                items = synthetic,
                minScoreThreshold = 0.35f
            ) { it.title }
            fuzzyMatchesCount = ranked.size
        }
        assertTrue(fuzzyMatchesCount >= 1)

        var semanticHitsCount = 0
        val semanticSearchNs = measureNanoTime {
            val hits = indexManager.semanticSearch("travel itinerary and invoice", limit = 10)
            semanticHitsCount = hits.size
        }
        assertTrue(semanticHitsCount >= 1)

        val peakDeltaMb = ((runtime.totalMemory() - runtime.freeMemory()) - baselineBytes)
            .coerceAtLeast(0L) / (1024.0 * 1024.0)

        println(
            "BENCHMARK[$size]: ingestMs=%.2f dedup200Ms=%.2f embedIndexMs=%.2f keywordSearchMs=%.2f fuzzyMs=%.2f semanticMs=%.2f heapDeltaMb=%.2f"
                .format(
                    ingestNs / 1_000_000.0,
                    dedupNs / 1_000_000.0,
                    indexNs / 1_000_000.0,
                    keywordSearchNs / 1_000_000.0,
                    fuzzySearchNs / 1_000_000.0,
                    semanticSearchNs / 1_000_000.0,
                    peakDeltaMb
                )
        )
    }
}
