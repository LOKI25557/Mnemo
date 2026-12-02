package com.mnemo.app.feature.voice

import android.content.ContextWrapper
import com.mnemo.app.feature.voice.core.VoiceManager
import com.mnemo.app.feature.voice.core.VoiceState
import com.mnemo.app.feature.voice.stt.VoskModelLoader
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.repository.MemoryRepository
import com.mnemo.core.model.speech.SpeechRecognizer
import com.mnemo.core.model.speech.SpeechSpeaker
import com.mnemo.intelligence.AssistantEngine
import com.mnemo.intelligence.intent.RuleBasedCommandParser
import com.mnemo.intelligence.retrieval.RetrievalOrchestrator
import com.mnemo.intelligence.router.DefaultToolRouter
import com.mnemo.intelligence.router.ToolRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import kotlin.io.path.createTempDirectory

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceManagerTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var fakeRecognizer: FakeSpeechRecognizer
    private lateinit var fakeSpeaker: FakeSpeechSpeaker
    private lateinit var fakeRepository: FakeMemoryRepository
    private lateinit var assistantEngine: AssistantEngine
    private lateinit var voiceManager: VoiceManager

    class FakeSpeechRecognizer : SpeechRecognizer {
        var isAvailableFlag = true
        var isListening = false
        var emitError = false
        var transcriptFlow: Flow<String> = flowOf("hello", "hello world")

        override fun isAvailable(): Boolean = isAvailableFlag

        override fun startListening(): Flow<String> {
            isListening = true
            return if (emitError) {
                flow {
                    throw IOException("Simulated microphone read failure")
                }
            } else {
                transcriptFlow
            }
        }

        override suspend fun stopListening() {
            isListening = false
        }
    }

    class FakeSpeechSpeaker : SpeechSpeaker {
        var isAvailableFlag = true
        var isSpeaking = false
        var lastSpokenText: String? = null
        var failOnSpeak = false

        override fun isAvailable(): Boolean = isAvailableFlag

        override suspend fun speak(text: String) {
            if (failOnSpeak) {
                throw IllegalStateException("Simulated offline voice missing")
            }
            isSpeaking = true
            lastSpokenText = text
        }

        override fun stop() {
            isSpeaking = false
        }
    }

    class FakeMemoryRepository : MemoryRepository {
        private val items = mutableListOf<MemoryItem>()
        private val countFlow = MutableStateFlow(0)

        override suspend fun insert(item: MemoryItem) {
            items.removeAll { it.id == item.id }
            items.add(item)
            countFlow.value = items.size
        }

        override suspend fun insertAll(items: List<MemoryItem>) {
            items.forEach { insert(it) }
        }

        override suspend fun search(query: String, limit: Int): List<MemoryItem> {
            return items.filter {
                it.title.contains(query, ignoreCase = true) ||
                    it.content.contains(query, ignoreCase = true)
            }.take(limit)
        }

        override suspend fun getById(id: String): MemoryItem? = items.find { it.id == id }

        override suspend fun getBySource(sourceType: DataSourceType, limit: Int): List<MemoryItem> =
            items.filter { it.sourceType == sourceType }.take(limit)

        override suspend fun deleteById(id: String): Boolean {
            val removed = items.removeAll { it.id == id }
            countFlow.value = items.size
            return removed
        }

        override suspend fun deleteBySource(sourceType: DataSourceType): Int {
            val before = items.size
            items.removeAll { it.sourceType == sourceType }
            countFlow.value = items.size
            return before - items.size
        }

        override suspend fun deleteAll() {
            items.clear()
            countFlow.value = 0
        }

        override suspend fun count(): Int = items.size

        override fun observeCount(): Flow<Int> = countFlow
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        fakeRecognizer = FakeSpeechRecognizer()
        fakeSpeaker = FakeSpeechSpeaker()
        fakeRepository = FakeMemoryRepository()
        val parser = RuleBasedCommandParser()
        val router = DefaultToolRouter(ToolRegistry())
        val retrieval = RetrievalOrchestrator(fakeRepository, parser, router)
        assistantEngine = AssistantEngine(parser, router, retrieval)
        val mockContext = ContextWrapper(null)
        voiceManager = VoiceManager(
            context = mockContext,
            modelLoader = VoskModelLoader(mockContext),
            recognizer = fakeRecognizer,
            speaker = fakeSpeaker,
            assistantEngine = assistantEngine
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun initialState_isIdle() {
        assertEquals(VoiceState.IDLE, voiceManager.voiceState.value)
    }

    @Test
    fun voiceState_enumContainsAllRequiredStates() {
        val states = VoiceState.values().map { it.name }
        assertTrue(states.contains("IDLE"))
        assertTrue(states.contains("LISTENING"))
        assertTrue(states.contains("PROCESSING"))
        assertTrue(states.contains("THINKING"))
        assertTrue(states.contains("SPEAKING"))
        assertTrue(states.contains("ERROR"))
    }

    @Test
    fun voskModelLoader_validatesCompleteVsIncompleteModelDirectory() {
        val loader = VoskModelLoader(ContextWrapper(null))
        val tempRoot = createTempDirectory("vosk_test_").toFile()
        try {
            // Incomplete directory (missing am/final.mdl)
            File(tempRoot, "conf").mkdirs()
            File(tempRoot, "conf/mfcc.conf").writeText("--use-energy=false")
            assertFalse(loader.isValidModelDirectory(tempRoot))

            // Complete directory structure
            File(tempRoot, "am").mkdirs()
            File(tempRoot, "am/final.mdl").writeBytes(byteArrayOf(1, 2, 3))
            File(tempRoot, "graph").mkdirs()
            File(tempRoot, "graph/HCLG.fst").writeBytes(byteArrayOf(4, 5, 6))
            File(tempRoot, "ivector").mkdirs()
            File(tempRoot, "ivector/final.ie").writeBytes(byteArrayOf(7, 8, 9))
            assertTrue(loader.isValidModelDirectory(tempRoot))
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun speechSpeaker_stop_haltsSpeaking() = runTest {
        voiceManager.speak("Testing offline speech")
        assertEquals("Testing offline speech", fakeSpeaker.lastSpokenText)
        assertEquals(VoiceState.IDLE, voiceManager.voiceState.value)

        voiceManager.stopSpeaking()
        assertFalse(fakeSpeaker.isSpeaking)
    }

    @Test
    fun speechRecognizer_emitsTranscriptAndResetsToIdle() = runTest {
        val emitted = voiceManager.startListening().toList()
        assertEquals(listOf("hello", "hello world"), emitted)
        assertEquals(VoiceState.IDLE, voiceManager.voiceState.value)
    }

    @Test
    fun processVoiceQuery_sendsTranscriptToMnemoAndSpeaksResponse() = runTest {
        fakeRepository.insert(
            MemoryItem(
                id = "mem_1",
                sourceType = DataSourceType.MESSAGE,
                title = "Wi-Fi Password",
                content = "The office Wi-Fi password is MnemoOffline2026",
                timestamp = 1000L
            )
        )

        val result = voiceManager.processVoiceQuery("Wi-Fi Password", speakResponse = true)
        assertTrue(result.isSuccess)
        assertEquals(result.message, fakeSpeaker.lastSpokenText)
        assertEquals(VoiceState.IDLE, voiceManager.voiceState.value)
    }

    @Test
    fun processVoiceQuery_emptyInput_returnsPromptWithoutCallingSpeaker() = runTest {
        val result = voiceManager.processVoiceQuery("   ", speakResponse = true)
        assertTrue(result.isSuccess)
        assertEquals(null, fakeSpeaker.lastSpokenText)
        assertEquals(VoiceState.IDLE, voiceManager.voiceState.value)
    }

    @Test
    fun speak_failure_setsErrorStateAndClearErrorResetsToIdle() = runTest {
        fakeSpeaker.failOnSpeak = true
        var caught = false
        try {
            voiceManager.speak("Trigger failure")
        } catch (e: IllegalStateException) {
            caught = true
        }
        assertTrue(caught)
        assertEquals(VoiceState.ERROR, voiceManager.voiceState.value)

        voiceManager.clearError()
        assertEquals(VoiceState.IDLE, voiceManager.voiceState.value)
    }

    @Test
    fun startListening_stopsActiveSpeakerBeforeRecording() = runTest {
        fakeSpeaker.isSpeaking = true
        val emitted = voiceManager.startListening().toList()
        assertFalse(fakeSpeaker.isSpeaking)
        assertEquals(listOf("hello", "hello world"), emitted)
        assertEquals("hello hello world", voiceManager.finalTranscript.value)
    }

    @Test
    fun stopListening_returnsAccumulatedTranscriptAndResetsToIdle() = runTest {
        voiceManager.startListening().toList()
        val transcript = voiceManager.stopListening()
        assertEquals("hello hello world", transcript)
        assertEquals(VoiceState.IDLE, voiceManager.voiceState.value)
    }

    @Test
    fun processVoiceQuery_ttsFailurePreservesAssistantResultAndSurfacesError() = runTest {
        fakeRepository.insert(
            MemoryItem(
                id = "mem_2",
                sourceType = DataSourceType.MESSAGE,
                title = "Door Code",
                content = "Front gate code is 4321",
                timestamp = 2000L
            )
        )
        fakeSpeaker.failOnSpeak = true

        val result = voiceManager.processVoiceQuery("Door Code", speakResponse = true)
        assertTrue(result.isSuccess)
        assertTrue(result.message.contains("4321"))
        assertEquals("Simulated offline voice missing", voiceManager.errorMessage.value)
        assertEquals(VoiceState.IDLE, voiceManager.voiceState.value)
    }

    @Test
    fun normalizeSpokenTranscript_fixesCommonVoskAcousticMishearings() {
        assertEquals("call mom", VoiceManager.normalizeSpokenTranscript("called mom"))
        assertEquals("call mom", VoiceManager.normalizeSpokenTranscript("hey mnemo call ma'am"))
        assertEquals("call dadu", VoiceManager.normalizeSpokenTranscript("cold dad do"))
        assertEquals("recent calls", VoiceManager.normalizeSpokenTranscript("recent call"))
    }
}
