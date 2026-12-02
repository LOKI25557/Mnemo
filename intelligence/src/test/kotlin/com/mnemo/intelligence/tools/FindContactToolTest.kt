package com.mnemo.intelligence.tools

import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.connector.ContactsConnector
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FindContactToolTest {

    class FakeContactsConnector(
        var hasPermission: Boolean = true,
        val contacts: MutableList<MemoryItem> = mutableListOf()
    ) : ContactsConnector {
        override suspend fun hasPermission(): Boolean = hasPermission
        override suspend fun searchContacts(query: String): List<MemoryItem> {
            val q = query.lowercase()
            return contacts.filter {
                it.title.lowercase().contains(q) || it.content.lowercase().contains(q)
            }
        }
        override suspend fun getContactById(id: String): MemoryItem? = contacts.find { it.id == id }
    }

    @Test
    fun testExactContactMatch() = runTest {
        val connector = FakeContactsConnector(
            contacts = mutableListOf(
                MemoryItem(
                    id = "c1",
                    sourceType = DataSourceType.CONTACT,
                    title = "Rahul Sharma",
                    content = "Phone: +91 9876543210",
                    timestamp = 1000L,
                    sourceUri = "content://contacts/1"
                )
            )
        )
        val tool = FindContactTool(connector)
        val result = tool.execute(mapOf("query" to "Rahul Sharma"))

        assertTrue(result.isSuccess)
        assertTrue(result.message.contains("Found Rahul Sharma"))
        assertEquals(1, result.sources.size)
        assertEquals("content://contacts/1", result.sources.first().sourceUri)
    }

    @Test
    fun testAmbiguousCandidatesTriggerClarification() = runTest {
        val connector = FakeContactsConnector(
            contacts = mutableListOf(
                MemoryItem(
                    id = "c1",
                    sourceType = DataSourceType.CONTACT,
                    title = "Rahul Sharma",
                    content = "Phone: +91 9876543210",
                    timestamp = 1000L,
                    sourceUri = "content://contacts/1"
                ),
                MemoryItem(
                    id = "c2",
                    sourceType = DataSourceType.CONTACT,
                    title = "Rahul Kumar",
                    content = "Phone: +91 9123456789",
                    timestamp = 2000L,
                    sourceUri = "content://contacts/2"
                )
            )
        )
        val tool = FindContactTool(connector)
        val result = tool.execute(mapOf("query" to "Rahul"))

        assertTrue("Multiple similar contacts must request clarification", result.requiresConfirmation)
        assertTrue(result.message.contains("Which one did you mean?"))
        assertEquals(2, result.sources.size)
    }

    @Test
    fun testPermissionDeniedHandledGracefully() = runTest {
        val connector = FakeContactsConnector(hasPermission = false)
        val tool = FindContactTool(connector)
        val result = tool.execute(mapOf("query" to "Rahul"))

        assertFalse(result.isSuccess)
        assertEquals("PERMISSION_DENIED", result.error?.code)
        assertEquals("android.permission.READ_CONTACTS", result.error?.requiredPermission)
    }

    @Test
    fun testBlankQueryReturnsFailure() = runTest {
        val connector = FakeContactsConnector()
        val tool = FindContactTool(connector)
        val result = tool.execute(mapOf("query" to "  "))

        assertFalse(result.isSuccess)
        assertEquals("NOT_FOUND", result.error?.code)
    }

    @Test
    fun testNoContactsFound() = runTest {
        val connector = FakeContactsConnector()
        val tool = FindContactTool(connector)
        val result = tool.execute(mapOf("query" to "NonExistentPerson"))

        assertTrue(result.isSuccess)
        assertTrue(result.message.contains("No contact found"))
        assertTrue(result.sources.isEmpty())
    }

    @Test
    fun testReturnsPrimaryAndSimilarContactsTogether() = runTest {
        val connector = FakeContactsConnector(
            contacts = mutableListOf(
                MemoryItem(
                    id = "c_dad",
                    sourceType = DataSourceType.CONTACT,
                    title = "Dad",
                    content = "Phone: +91 9000000001",
                    timestamp = 1000L,
                    sourceUri = "content://contacts/1"
                ),
                MemoryItem(
                    id = "c_dadu",
                    sourceType = DataSourceType.CONTACT,
                    title = "Dadu",
                    content = "Phone: +91 9000000002",
                    timestamp = 1000L,
                    sourceUri = "content://contacts/2"
                ),
                MemoryItem(
                    id = "c_dadaji",
                    sourceType = DataSourceType.CONTACT,
                    title = "Dadaji",
                    content = "Phone: +91 9000000003",
                    timestamp = 1000L,
                    sourceUri = "content://contacts/3"
                )
            )
        )
        val tool = FindContactTool(connector)
        val result = tool.execute(mapOf("query" to "Dad"))

        assertTrue(result.isSuccess)
        assertTrue(result.message.contains("Found Dad:\nPhone: +91 9000000001"))
        assertTrue(result.message.contains("Similar contacts (2):"))
        assertTrue(result.message.contains("Dadu"))
        assertTrue(result.message.contains("Dadaji"))
        assertEquals(3, result.sources.size)
    }
}
