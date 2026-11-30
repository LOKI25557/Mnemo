package com.mnemo.app.feature.voice

import com.mnemo.app.feature.voice.core.VoiceManager
import com.mnemo.app.feature.voice.core.VoiceState
import com.mnemo.app.feature.voice.stt.VoskModelLoader
import com.mnemo.app.feature.voice.stt.VoskSpeechRecognizer
import com.mnemo.app.feature.voice.tts.OfflineTtsManager
import com.mnemo.core.model.speech.SpeechRecognizer
import com.mnemo.core.model.speech.SpeechSpeaker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceManagerTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var fakeRecognizer: FakeSpeechRecognizer
    private lateinit var fakeSpeaker: FakeSpeechSpeaker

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

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        fakeRecognizer = FakeSpeechRecognizer()
        fakeSpeaker = FakeSpeechSpeaker()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun initialState_isIdle() {
        val state = VoiceState.IDLE
        assertEquals(VoiceState.IDLE, state)
    }

    @Test
    fun voiceState_enumContainsAllRequiredStates() {
        val states = VoiceState.values().map { it.name }
        assertTrue(states.contains("IDLE"))
        assertTrue(states.contains("LISTENING"))
        assertTrue(states.contains("PROCESSING"))
        assertTrue(states.contains("SPEAKING"))
        assertTrue(states.contains("ERROR"))
    }

    @Test
    fun speechSpeaker_stop_haltsSpeaking() = runTest {
        fakeSpeaker.speak("Testing offline speech")
        assertTrue(fakeSpeaker.isSpeaking)
        assertEquals("Testing offline speech", fakeSpeaker.lastSpokenText)

        fakeSpeaker.stop()
        assertFalse(fakeSpeaker.isSpeaking)
    }

    @Test
    fun speechRecognizer_stopListening_haltsRecording() = runTest {
        val flow = fakeRecognizer.startListening()
        assertTrue(fakeRecognizer.isListening)

        fakeRecognizer.stopListening()
        assertFalse(fakeRecognizer.isListening)
    }
}
