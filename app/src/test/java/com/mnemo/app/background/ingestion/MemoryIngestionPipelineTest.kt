package com.mnemo.app.background.ingestion

import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.repository.MemoryRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryIngestionPipelineTest {

    private class FakeMemoryRepo : MemoryRepository {
        val items = linkedMapOf<String, MemoryItem>()
        private val countFlow = MutableStateFlow(0)

        override suspend fun insert(item: MemoryItem) {
            items[item.id] = item
            countFlow.value = items.size
        }

        override suspend fun insertAll(items: List<MemoryItem>) {
            items.forEach { this.items[it.id] = it }
            countFlow.value = this.items.size
        }

        override suspend fun search(query: String, limit: Int): List<MemoryItem> {
            return items.values.filter {
                query.isBlank() || it.content.contains(query, ignoreCase = true) || it.title.contains(query, ignoreCase = true)
            }.take(limit)
        }

        override suspend fun getById(id: String): MemoryItem? = items[id]

        override suspend fun getBySource(sourceType: DataSourceType, limit: Int): List<MemoryItem> {
            return items.values.filter { it.sourceType == sourceType }.take(limit)
        }

        override suspend fun deleteById(id: String): Boolean {
            val removed = items.remove(id) != null
            countFlow.value = items.size
            return removed
        }

        override suspend fun deleteBySource(sourceType: DataSourceType): Int {
            val toRemove = items.values.filter { it.sourceType == sourceType }.map { it.id }
            toRemove.forEach { items.remove(it) }
            countFlow.value = items.size
            return toRemove.size
        }

        override suspend fun deleteAll() {
            items.clear()
            countFlow.value = 0
        }

        override suspend fun count(): Int = items.size

        override fun observeCount(): Flow<Int> = countFlow
    }

    @Test
    fun whatsappImportDeduplicatesAndSupportsArchiveDeletion() = runTest {
        val repo = FakeMemoryRepo()
        val manager = WhatsAppArchiveManager(memoryRepository = repo)

        val rawChat = """
            14/11/2025, 09:15 am - Rahul: Send the API spec tonight.
            14/11/2025, 09:16 am - Nikhi: Will upload to Drive.
        """.trimIndent()

        val preview = manager.parsePreviewFromText(rawChat, chatName = "Team Sync")
        val firstImport = manager.importPreview(preview, "whatsapp://team")
        assertEquals(1, firstImport.insertedChunks)
        assertEquals(0, firstImport.skippedDuplicates)

        // Second import of identical chat should skip duplicates cleanly
        val duplicateImport = manager.importPreview(preview, "whatsapp://team")
        assertEquals(0, duplicateImport.insertedChunks)
        assertEquals(1, duplicateImport.skippedDuplicates)

        val archives = manager.listImportedArchives()
        assertEquals(1, archives.size)
        assertEquals("Team Sync", archives.first().chatName)

        val deleted = manager.deleteArchive(firstImport.archiveId)
        assertEquals(1, deleted)
        assertTrue(manager.listImportedArchives().isEmpty())
    }
}
