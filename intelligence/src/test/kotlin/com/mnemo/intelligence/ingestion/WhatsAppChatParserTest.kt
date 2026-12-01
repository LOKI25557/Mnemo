package com.mnemo.intelligence.ingestion

import com.mnemo.core.model.DataSourceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsAppChatParserTest {

    @Test
    fun parsesAndroidDashExportWithMultilineAndSystemFiltering() {
        val raw = """
            14/11/2025, 09:15 am - Messages and calls are end-to-end encrypted. No one outside of this chat, not even WhatsApp, can read or listen to them.
            14/11/2025, 09:16 am - Rahul: Hey, I'll send the Q4 budget PDF tonight.
            Please review slide 4 before tomorrow's sync.
            14/11/2025, 09:18 am - Nikhi: Sounds good, let's review at 11 AM!
            14/11/2025, 09:19 am - Rahul: <Media omitted>
        """.trimIndent()

        val preview = WhatsAppChatParser.parsePreview(raw, chatName = "Rahul Work")
        assertEquals(2, preview.parsedMessages)
        assertEquals(1, preview.skippedSystemMessages)
        assertEquals(1, preview.skippedMediaPlaceholders)
        assertEquals(listOf("Rahul", "Nikhi"), preview.participants)
        assertTrue(preview.messages[0].body.contains("Please review slide 4"))

        val items = WhatsAppChatParser.toMemoryItems(preview, archiveId = "arch_01")
        assertEquals(1, items.size)
        assertEquals(DataSourceType.MESSAGE, items.first().sourceType)
        assertEquals("whatsapp_export", items.first().metadata["origin"])
        assertEquals("arch_01", items.first().metadata["archiveId"])
        assertNotNull(items.first().metadata["sha256"])
    }

    @Test
    fun parsesIosBracketFormatAndSplitsByTimeGap() {
        val raw = """
            [2025-11-14, 10:00:00] Priya: Don't forget the flight ticket reimbursement.
            [2025-11-14, 15:30:00] Priya: Reaching Mumbai airport around 7 PM.
        """.trimIndent()

        val preview = WhatsAppChatParser.parsePreview(raw, chatName = "Priya")
        assertEquals(2, preview.parsedMessages)

        val items = WhatsAppChatParser.toMemoryItems(preview, archiveId = "arch_ios")
        assertEquals(2, items.size)
        assertEquals("Priya", items[0].personName)
        assertTrue(items[1].content.contains("Mumbai airport"))
    }
}
