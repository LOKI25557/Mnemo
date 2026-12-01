package com.mnemo.app.feature.voice.agent

import com.mnemo.app.feature.voice.provider.VoiceConsentManager
import com.mnemo.app.feature.voice.provider.VoicePrivacyGateway
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.repository.MemoryRepository
import com.mnemo.intelligence.AssistantEngine
import com.mnemo.intelligence.intent.RuleBasedCommandParser
import com.mnemo.intelligence.retrieval.RetrievalOrchestrator
import com.mnemo.intelligence.router.DefaultToolRouter
import com.mnemo.intelligence.router.ToolRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MnemoClientToolTest {

    private class InMemoryRepo : MemoryRepository {
        private val items = mutableListOf<MemoryItem>()
        private val flow = MutableStateFlow(0)
        override suspend fun insert(item: MemoryItem) { items.add(item); flow.value = items.size }
        override suspend fun insertAll(items: List<MemoryItem>) { this.items.addAll(items); flow.value = this.items.size }
        override suspend fun search(query: String, limit: Int): List<MemoryItem> =
            items.filter { it.title.contains(query, true) || it.content.contains(query, true) }.take(limit)
        override suspend fun getById(id: String): MemoryItem? = items.find { it.id == id }
        override suspend fun getBySource(sourceType: DataSourceType, limit: Int): List<MemoryItem> =
            items.filter { it.sourceType == sourceType }.take(limit)
        override suspend fun deleteById(id: String): Boolean = items.removeIf { it.id == id }
        override suspend fun deleteBySource(sourceType: DataSourceType): Int = 0
        override suspend fun deleteAll() { items.clear(); flow.value = 0 }
        override suspend fun count(): Int = items.size
        override fun observeCount(): Flow<Int> = flow
    }

    private fun createEngine(repo: MemoryRepository): AssistantEngine {
        val parser = RuleBasedCommandParser()
        val router = DefaultToolRouter(ToolRegistry())
        val orchestrator = RetrievalOrchestrator(repo, parser, router)
        return AssistantEngine(parser, router, orchestrator)
    }

    @Test
    fun askMnemo_rejectsBlankQuery() = runTest {
        val tool = MnemoClientTool(
            assistantEngine = createEngine(InMemoryRepo()),
            consentManager = VoiceConsentManager(null, null),
            privacyGateway = VoicePrivacyGateway()
        )
        val result = tool.execute(mapOf("query" to "   "))
        assertFalse(result.success)
        assertTrue(result.error?.contains("required") == true)
    }

    @Test
    fun askMnemo_returnsGroundedLocalMemoryAnswer() = runTest {
        val repo = InMemoryRepo()
        repo.insert(
            MemoryItem(
                id = "m1",
                sourceType = DataSourceType.FILE,
                title = "Project Deadline",
                content = "The final Mnemo demo presentation is scheduled for Friday at 10 AM.",
                timestamp = 1000L,
                sourceUri = "file:///docs/schedule.txt",
                metadata = mapOf("sensitivity_level" to "CLOUD_ELIGIBLE", "user_approved_for_cloud" to "true")
            )
        )
        var capturedQuery = ""
        val tool = MnemoClientTool(
            assistantEngine = createEngine(repo),
            consentManager = VoiceConsentManager(null, null),
            privacyGateway = VoicePrivacyGateway(),
            onToolExecuted = { q, _, _ -> capturedQuery = q }
        )

        val result = tool.execute(mapOf("query" to "Project Deadline"))
        assertTrue(result.success)
        assertTrue(result.result.contains("Friday at 10 AM"))
        assertTrue(result.result.contains("[Sources:"))
        assertTrue(capturedQuery == "Project Deadline")
    }

    @Test
    fun askMnemo_redactsSensitiveOtpBeforeReturningToCloudAgent() = runTest {
        val repo = InMemoryRepo()
        repo.insert(
            MemoryItem(
                id = "m2",
                sourceType = DataSourceType.MESSAGE,
                title = "Bank Alert",
                content = "Your OTP verification code is 771234",
                timestamp = 1000L
            )
        )
        val tool = MnemoClientTool(
            assistantEngine = createEngine(repo),
            consentManager = VoiceConsentManager(null, null),
            privacyGateway = VoicePrivacyGateway()
        )

        val result = tool.execute(mapOf("query" to "Bank Alert"))
        assertTrue(result.success)
        assertFalse(result.result.contains("771234"))
        assertTrue(result.result.contains("on-device"))
    }
}
