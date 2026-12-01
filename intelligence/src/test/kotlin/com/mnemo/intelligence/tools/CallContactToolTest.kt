package com.mnemo.intelligence.tools

import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.connector.ContactsConnector
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallContactToolTest {

    private class FakeContactsConnector(
        private val results: List<MemoryItem>,
        private val directPerm: Boolean = true
    ) : ContactsConnector {
        var lastDialedNumber: String? = null
        override suspend fun hasPermission() = true
        override suspend fun searchContacts(query: String) = results
        override suspend fun getContactById(id: String) = results.firstOrNull { it.id == id }
        override fun hasCallPermission() = directPerm
        override suspend fun placeCall(phoneNumber: String): Boolean {
            lastDialedNumber = phoneNumber
            return true
        }
    }

    @Test
    fun callsSingleResolvedContactUsingPrimaryPhoneMetadata() = runTest {
        val fake = FakeContactsConnector(
            listOf(
                MemoryItem(
                    id = "contact_1",
                    sourceType = DataSourceType.CONTACT,
                    title = "Dadu 🫵",
                    content = "Phone: Mobile: +919876543210",
                    personName = "Dadu 🫵",
                    sourceUri = "content://contacts/1",
                    metadata = mapOf("primaryPhone" to "+919876543210")
                )
            ),
            directPerm = true
        )
        val tool = CallContactTool(fake)
        val res = tool.execute(mapOf("query" to "Dadu"))
        assertTrue(res.isSuccess)
        assertFalse(res.requiresConfirmation)
        assertEquals("+919876543210", fake.lastDialedNumber)
        assertTrue(res.message.contains("Opening dialer for Dadu"))
    }

    @Test
    fun asksSelectionWhenSingleContactHasMultiplePhoneNumbers() = runTest {
        val fake = FakeContactsConnector(
            listOf(
                MemoryItem(
                    id = "contact_multi",
                    sourceType = DataSourceType.CONTACT,
                    title = "Dad",
                    content = "Phone: Mobile: +919800000001, Work: +919800000002",
                    personName = "Dad",
                    sourceUri = "content://contacts/multi",
                    metadata = mapOf(
                        "primaryPhone" to "+919800000001",
                        "allPhones" to "+919800000001|+919800000002",
                        "allLabeledPhones" to "Mobile: +919800000001 | Work: +919800000002"
                    )
                )
            )
        )
        val tool = CallContactTool(fake)
        val res = tool.execute(mapOf("query" to "Dad"))
        assertTrue(res.requiresConfirmation)
        assertEquals(null, fake.lastDialedNumber)
    }

    @Test
    fun asksConfirmationWhenMultipleSimilarContactsMatch() = runTest {
        val fake = FakeContactsConnector(
            listOf(
                MemoryItem(
                    id = "c1",
                    sourceType = DataSourceType.CONTACT,
                    title = "Mum Home",
                    content = "Phone: 1111111111",
                    sourceUri = "content://contacts/1",
                    metadata = mapOf("primaryPhone" to "1111111111")
                ),
                MemoryItem(
                    id = "c2",
                    sourceType = DataSourceType.CONTACT,
                    title = "Mum Work",
                    content = "Phone: 2222222222",
                    sourceUri = "content://contacts/2",
                    metadata = mapOf("primaryPhone" to "2222222222")
                )
            )
        )
        val tool = CallContactTool(fake)
        val res = tool.execute(mapOf("query" to "Mum"))
        assertTrue(res.requiresConfirmation)
        assertEquals(null, fake.lastDialedNumber)
    }
}
