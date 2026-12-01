package com.mnemo.intelligence.semantic

import com.mnemo.core.model.MemoryEmbedding
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.repository.EmbeddingRepository
import com.mnemo.core.model.repository.MemoryRepository

data class SemanticSearchHit(
    val memoryId: String,
    val similarity: Float,
    val matchedChunk: String
)

/**
 * Builds, persists, queries, and re-indexes semantic vector chunks inside [EmbeddingRepository].
 */
class EmbeddingIndexManager(
    private val memoryRepository: MemoryRepository,
    private val embeddingRepository: EmbeddingRepository,
    private val engine: LocalEmbeddingEngine = LocalEmbeddingEngine()
) {

    suspend fun indexMemory(item: MemoryItem, forceReindex: Boolean = false) {
        if (!forceReindex) {
            val existing = embeddingRepository.getByMemoryId(item.id)
            if (existing.isNotEmpty() && existing.all { it.modelVersion == engine.modelVersion }) {
                return
            }
        }
        val combined = buildString {
            append(item.title)
            if (!item.personName.isNullOrBlank()) {
                append(" ").append(item.personName)
            }
            if (item.content.isNotBlank()) {
                append("\n").append(item.content)
            }
        }
        val chunks = TextChunker.chunk(combined)
        if (chunks.isEmpty()) return

        embeddingRepository.deleteByMemoryId(item.id)
        val entities = chunks.mapIndexed { idx, chunk ->
            MemoryEmbedding(
                id = "${item.id}#chunk_$idx",
                memoryId = item.id,
                chunkIndex = idx,
                chunkText = chunk,
                vector = engine.embed(chunk),
                modelVersion = engine.modelVersion,
                updatedAt = System.currentTimeMillis()
            )
        }
        embeddingRepository.upsertAll(entities)
    }

    suspend fun indexBatch(items: List<MemoryItem>, forceReindex: Boolean = false) {
        for (item in items) {
            indexMemory(item, forceReindex)
        }
    }

    suspend fun reindexAll(limit: Int = 2000): Int {
        val all = memoryRepository.getAll(limit)
        indexBatch(all, forceReindex = true)
        return all.size
    }

    suspend fun semanticSearch(
        query: String,
        limit: Int = 15,
        minSimilarity: Float = 0.16f
    ): List<SemanticSearchHit> {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return emptyList()
        val queryVec = engine.embed(trimmed)
        val allEmbeddings = embeddingRepository.getAll()
        if (allEmbeddings.isEmpty()) return emptyList()

        return allEmbeddings
            .asSequence()
            .filter { it.vector.size == queryVec.size }
            .map { emb ->
                SemanticSearchHit(
                    memoryId = emb.memoryId,
                    similarity = engine.cosineSimilarity(queryVec, emb.vector),
                    matchedChunk = emb.chunkText
                )
            }
            .filter { it.similarity >= minSimilarity }
            .groupBy { it.memoryId }
            .mapValues { (_, hits) -> hits.maxBy { it.similarity } }
            .values
            .sortedByDescending { it.similarity }
            .take(limit)
    }
}
