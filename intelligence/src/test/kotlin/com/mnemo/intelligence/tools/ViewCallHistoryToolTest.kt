package com.mnemo.intelligence.tools

import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.connector.CallLogConnector
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewCallHistoryToolTest {

    class FakeCallLogConnector(
        var hasPermission: Boolean = true,
        val calls: MutableList<MemoryItem> = mutableListOf()
    ) : CallLogConnector {
        override suspend fun hasPermission(): Boolean = hasPermission
        override suspend fun getRecentCalls(limit: Int): List<MemoryItem> = calls.take(limit)
        override suspend fun getCallsForContact(contactNameOrNumber: String, limit: Int): List<MemoryItem> {
            val q = contactNameOrNumber.lowercase()
            return calls.filter {
                it.title.lowercase().contains(q) || it.content.lowercase().contains(q)
            }.take(limit)
        }
        override suspend fun getMissedCalls(limit: Int): List<MemoryItem> {
            return calls.filter { it.title.lowercase().contains("missed") }.take(limit)
        }
    }

    @Test
    fun testGetRecentCalls() = runTest {
        val connector = FakeCallLogConnector(
            calls = mutableListOf(
                MemoryItem(
                    id = "cl1",
                    sourceType = DataSourceType.CALL_LOG,
                    title = "Outgoing call: Rahul",
                    content = "Outgoing call with Rahul on Nov 29 (2m 14s)",
                    timestamp = 1000L,
                    sourceUri = "content://call_log/1"
                )
            )
        )
        val tool = ViewCallHistoryTool(connector)
        val result = tool.execute(emptyMap())

        assertTrue(result.isSuccess)
        assertTrue(result.message.contains("Outgoing call: Rahul"))
        assertEquals(1, result.sources.size)
        assertEquals(DataSourceType.CALL_LOG, result.sources.first().sourceType)
    }

    @Test
    fun testGetCallsForSpecificContact() = runTest {
        val connector = FakeCallLogConnector(
            calls = mutableListOf(
                MemoryItem(
                    id = "cl1",
                    sourceType = DataSourceType.CALL_LOG,
                    title = "Outgoing call: Rahul",
                    content = "Outgoing with Rahul",
                    timestamp = 1000L,
                    sourceUri = "content://call_log/1"
                ),
                MemoryItem(
                    id = "cl2",
                    sourceType = DataSourceType.CALL_LOG,
                    title = "Incoming call: Priya",
                    content = "Incoming with Priya",
                    timestamp = 2000L,
                    sourceUri = "content://call_log/2"
                )
            )
        )
        val tool = ViewCallHistoryTool(connector)
        val result = tool.execute(mapOf("query" to "Rahul"))

        assertTrue(result.isSuccess)
        assertTrue(result.message.contains("Rahul"))
        assertFalse(result.message.contains("Priya"))
    }

    @Test
    fun testGetMissedCalls() = runTest {
        val connector = FakeCallLogConnector(
            calls = mutableListOf(
                MemoryItem(
                    id = "cl1",
                    sourceType = DataSourceType.CALL_LOG,
                    title = "Missed call: Rahul",
                    content = "Missed call from Rahul",
                    timestamp = 1000L,
                    sourceUri = "content://call_log/1"
                ),
                MemoryItem(
                    id = "cl2",
                    sourceType = DataSourceType.CALL_LOG,
                    title = "Incoming call: Rahul",
                    content = "Incoming call from Rahul",
                    timestamp = 2000L,
                    sourceUri = "content://call_log/2"
                )
            )
        )
        val tool = ViewCallHistoryTool(connector)
        val result = tool.execute(mapOf("type" to "missed"))

        assertTrue(result.isSuccess)
        assertTrue(result.message.contains("Missed call: Rahul"))
        assertFalse(result.message.contains("Incoming call: Rahul"))
    }

    @Test
    fun testUnregisteredConnectorReturnsNotFound() = runTest {
        val tool = ViewCallHistoryTool(null)
        val result = tool.execute(emptyMap())

        assertFalse(result.isSuccess)
        assertEquals("NOT_FOUND", result.error?.code)
    }

    @Test
    fun testMissingPermissionReturnsPermissionDenied() = runTest {
        val connector = FakeCallLogConnector(hasPermission = false)
        val tool = ViewCallHistoryTool(connector)
        val result = tool.execute(emptyMap())

        assertFalse(result.isSuccess)
        assertEquals("PERMISSION_DENIED", result.error?.code)
        assertEquals("android.permission.READ_CALL_LOG", result.error?.requiredPermission)
    }
}
