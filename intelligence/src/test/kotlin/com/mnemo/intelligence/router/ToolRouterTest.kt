package com.mnemo.intelligence.router

import com.mnemo.core.model.AssistantCommand
import com.mnemo.core.model.AssistantError
import com.mnemo.core.model.AssistantIntent
import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.SourceReference
import com.mnemo.core.model.ToolParameter
import com.mnemo.core.model.tool.MnemoTool
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ToolRouterTest {

    private lateinit var registry: ToolRegistry
    private lateinit var router: DefaultToolRouter

    @Before
    fun setUp() {
        registry = ToolRegistry()
        router = DefaultToolRouter(registry)
    }

    @Test
    fun testRouterExecutesRegisteredTool() = runTest {
        val mockTool = object : MnemoTool {
            override val id: String = "tool.contacts.find"
            override val name: String = "Contact Tool"
            override val description: String = "Finds contacts"
            override val parameters: List<ToolParameter> = emptyList()

            override suspend fun execute(arguments: Map<String, String>): AssistantResult {
                return AssistantResult.success("Found Rahul (+91 9876543210)")
            }
        }
        registry.register(mockTool)

        val command = AssistantCommand(
            rawQuery = "Find Rahul",
            intent = AssistantIntent.FIND_CONTACT,
            arguments = mapOf("query" to "Rahul")
        )

        val result = router.routeAndExecute(command)
        assertTrue(result.isSuccess)
        assertEquals("Found Rahul (+91 9876543210)", result.message)
    }

    @Test
    fun testRouterReturnsFailureForUnregisteredTool() = runTest {
        val command = AssistantCommand(
            rawQuery = "Find something",
            intent = AssistantIntent.UNKNOWN
        )

        val result = router.routeAndExecute(command)
        assertFalse(result.isSuccess)
        assertEquals("NOT_FOUND", result.error?.code)
    }

    @Test
    fun testCompoundMultiToolExecution() = runTest {
        // Query: "Find Rahul's number and show me when I last spoke to him"
        // Primary: FIND_CONTACT -> tool.contacts.find
        // Secondary: SHOW_CALL_HISTORY -> tool.calls.history

        var contactToolExecuted = false
        var callToolExecuted = false

        val contactTool = object : MnemoTool {
            override val id: String = "tool.contacts.find"
            override val name: String = "Find Contact"
            override val description: String = "Contacts"
            override val parameters: List<ToolParameter> = emptyList()

            override suspend fun execute(arguments: Map<String, String>): AssistantResult {
                contactToolExecuted = true
                return AssistantResult.success(
                    message = "Found Rahul: +91 9876543210",
                    sources = listOf(
                        SourceReference(DataSourceType.CONTACT, "Rahul Sharma", "content://contacts/1")
                    ),
                    data = listOf(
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
            }
        }

        val callTool = object : MnemoTool {
            override val id: String = "tool.calls.history"
            override val name: String = "Call History"
            override val description: String = "Calls"
            override val parameters: List<ToolParameter> = emptyList()

            override suspend fun execute(arguments: Map<String, String>): AssistantResult {
                callToolExecuted = true
                return AssistantResult.success(
                    message = "Last spoke to Rahul yesterday at 4:15 PM (2m 14s)",
                    sources = listOf(
                        SourceReference(DataSourceType.CALL_LOG, "Outgoing: Rahul", "content://call_log/1")
                    ),
                    data = listOf(
                        MemoryItem(
                            id = "cl1",
                            sourceType = DataSourceType.CALL_LOG,
                            title = "Outgoing: Rahul",
                            content = "Duration 134s",
                            timestamp = 2000L,
                            sourceUri = "content://call_log/1"
                        )
                    )
                )
            }
        }

        registry.register(contactTool)
        registry.register(callTool)

        val compoundCommand = AssistantCommand(
            rawQuery = "Find Rahul's number and show me when I last spoke to him",
            intent = AssistantIntent.FIND_CONTACT,
            secondaryIntents = listOf(AssistantIntent.SHOW_CALL_HISTORY),
            arguments = mapOf("query" to "Rahul", "name" to "Rahul")
        )

        val result = router.routeAndExecute(compoundCommand)

        assertTrue("Contact tool must execute", contactToolExecuted)
        assertTrue("Call tool must execute", callToolExecuted)
        assertTrue(result.isSuccess)
        assertTrue(result.message.contains("Found Rahul"))
        assertTrue(result.message.contains("Last spoke to Rahul"))
        assertEquals(2, result.sources.size)
        assertEquals(2, result.data.size)
    }

    @Test
    fun testDuplicateToolDeduplicationInCompoundQuery() = runTest {
        // If two intents map to the same tool ID, the tool should only execute once
        var executionCount = 0

        val calendarTool = object : MnemoTool {
            override val id: String = "tool.calendar.events"
            override val name: String = "Calendar Events"
            override val description: String = "Calendar"
            override val parameters: List<ToolParameter> = emptyList()

            override suspend fun execute(arguments: Map<String, String>): AssistantResult {
                executionCount++
                return AssistantResult.success("Calendar lookup completed")
            }
        }

        registry.register(calendarTool)

        // SUMMARIZE_TODAY and SHOW_CALENDAR_EVENTS both map to "tool.calendar.events"
        val command = AssistantCommand(
            rawQuery = "Summarize today and show calendar events",
            intent = AssistantIntent.SUMMARIZE_TODAY,
            secondaryIntents = listOf(AssistantIntent.SHOW_CALENDAR_EVENTS)
        )

        val result = router.routeAndExecute(command)
        assertTrue(result.isSuccess)
        assertEquals("Tool should only execute once despite mapped multiple times", 1, executionCount)
    }

    @Test
    fun testCompoundQueryWithPartialPermissionFailure() = runTest {
        // Contact tool succeeds, Call tool fails with permission denied
        val contactTool = object : MnemoTool {
            override val id: String = "tool.contacts.find"
            override val name: String = "Find Contact"
            override val description: String = "Contacts"
            override val parameters: List<ToolParameter> = emptyList()

            override suspend fun execute(arguments: Map<String, String>): AssistantResult {
                return AssistantResult.success("Found Rahul: +91 9876543210")
            }
        }

        val callTool = object : MnemoTool {
            override val id: String = "tool.calls.history"
            override val name: String = "Call History"
            override val description: String = "Calls"
            override val parameters: List<ToolParameter> = emptyList()

            override suspend fun execute(arguments: Map<String, String>): AssistantResult {
                return AssistantResult.failure(
                    message = "READ_CALL_LOG permission required",
                    error = AssistantError.permissionDenied("android.permission.READ_CALL_LOG", "Permission required")
                )
            }
        }

        registry.register(contactTool)
        registry.register(callTool)

        val command = AssistantCommand(
            rawQuery = "Find Rahul and call history",
            intent = AssistantIntent.FIND_CONTACT,
            secondaryIntents = listOf(AssistantIntent.SHOW_CALL_HISTORY)
        )

        val result = router.routeAndExecute(command)
        // Partial success returns isSuccess = true with both the successful result and the note
        assertTrue(result.isSuccess)
        assertTrue(result.message.contains("Found Rahul"))
        assertTrue(result.message.contains("READ_CALL_LOG permission required"))
    }
}
