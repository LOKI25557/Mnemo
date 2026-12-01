package com.mnemo.core.database

import com.mnemo.core.database.entity.MemoryEmbeddingEntity
import com.mnemo.core.database.entity.MemoryEntity
import com.mnemo.core.database.entity.MetadataJsonSerializer
import com.mnemo.core.database.entity.ReminderEntity
import com.mnemo.core.database.repository.RoomMemoryRepository
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.ReminderStatus
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MetadataJsonSerializerAndFtsTest {

    @Test
    fun metadataRoundtripPreservesSpecialCharacters() {
        val original = mapOf(
            "package" to "com.whatsapp",
            "quote_value" to "Hello \"Mnemo\" \\ test",
            "multiline" to "Line1\nLine2\tTabbed",
            "archiveId" to "chat-01"
        )
        val encoded = MetadataJsonSerializer.encode(original)
        val decoded = MetadataJsonSerializer.decode(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun metadataEmptyAndMalformedDecodeSafely() {
        assertTrue(MetadataJsonSerializer.decode("").isEmpty())
        assertTrue(MetadataJsonSerializer.decode("{}").isEmpty())
        assertTrue(MetadataJsonSerializer.decode("not-json").isEmpty())
    }

    @Test
    fun memoryEntityRoundtripPreservesMetadata() {
        val item = MemoryItem(
            id = "mem-1",
            sourceType = DataSourceType.FILE,
            title = "Quarterly Report.pdf",
            content = "Revenue summary and commitments",
            personName = "Rahul",
            timestamp = 1700000000000L,
            sourceUri = "content://docs/1",
            metadata = mapOf("sha256" to "abc123", "mime" to "application/pdf")
        )
        val roundtrip = MemoryEntity.fromDomainModel(item).toDomainModel()
        assertEquals(item.metadata, roundtrip.metadata)
        assertEquals(item.personName, roundtrip.personName)
        assertEquals(item.sourceType, roundtrip.sourceType)
    }

    @Test
    fun buildFtsQuerySanitizesPunctuationAndAddsPrefixWildcard() {
        assertEquals("", RoomMemoryRepository.buildFtsQuery("   "))
        assertEquals("", RoomMemoryRepository.buildFtsQuery("!!! ---"))
        assertEquals("rahul* project* deadline*", RoomMemoryRepository.buildFtsQuery("Rahul's project: deadline?"))
        assertEquals("a* b* c*", RoomMemoryRepository.buildFtsQuery("a b a c"))
    }

    @Test
    fun embeddingFloatBlobRoundtripPreservesPrecision() {
        val original = floatArrayOf(0.125f, -0.75f, 0.0f, 0.9999f, -0.3333f)
        val bytes = MemoryEmbeddingEntity.floatsToBytes(original)
        val decoded = MemoryEmbeddingEntity.bytesToFloats(bytes)
        assertArrayEquals(original, decoded, 1e-6f)
    }

    @Test
    fun reminderEntityHandlesUnknownStatusGracefully() {
        val entity = ReminderEntity(
            id = "rem-1",
            title = "Send invoice",
            status = "UNKNOWN_FUTURE_STATUS"
        )
        assertEquals(ReminderStatus.PENDING, entity.toDomainModel().status)
    }
}
