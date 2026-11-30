package com.mnemo.app.feature.bubble

import com.mnemo.core.model.AssistantError
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.SourceReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingAssistantUiStateTest {

    @Test
    fun testDefaultStateValues() {
        val state = FloatingAssistantUiState()
        assertFalse(state.isExpanded)
        assertEquals("", state.queryInput)
        assertFalse(state.isLoading)
        assertFalse(state.hasResult)
        assertFalse(state.requiresConfirmation)
        assertTrue(state.sources.isEmpty())
        assertTrue(state.dataItems.isEmpty())
    }

    @Test
    fun testHasResultWhenMessagePresent() {
        val state = FloatingAssistantUiState(
            responseMessage = "Your last call with Rahul was yesterday at 4:15 PM."
        )
        assertTrue(state.hasResult)
    }

    @Test
    fun testHasResultWhenErrorPresent() {
        val state = FloatingAssistantUiState(
            error = AssistantError.notFound("contact", "Rahul")
        )
        assertTrue(state.hasResult)
    }

    @Test
    fun testStateWithSourcesAndConfirmation() {
        val source = SourceReference(
            sourceType = DataSourceType.CALL_LOG,
            title = "Outgoing call: Rahul",
            sourceUri = "content://call_log/1",
            snippet = "Spoke for 2m 14s"
        )
        val dataItem = MemoryItem(
            id = "c1",
            sourceType = DataSourceType.CALL_LOG,
            title = "Outgoing call: Rahul",
            content = "Duration 134s",
            timestamp = 1000L,
            sourceUri = "content://call_log/1"
        )

        val state = FloatingAssistantUiState(
            isExpanded = true,
            lastSubmittedQuery = "When did I call Rahul?",
            responseMessage = "I found multiple matching call records. Which one did you mean?",
            sources = listOf(source),
            dataItems = listOf(dataItem),
            requiresConfirmation = true
        )

        assertTrue(state.isExpanded)
        assertEquals("When did I call Rahul?", state.lastSubmittedQuery)
        assertTrue(state.requiresConfirmation)
        assertEquals(1, state.sources.size)
        assertEquals(DataSourceType.CALL_LOG, state.sources.first().sourceType)
        assertEquals(1, state.dataItems.size)
    }
}
