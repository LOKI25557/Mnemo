package com.mnemo.app.feature.voice.stt

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import androidx.core.content.ContextCompat
import com.mnemo.core.model.speech.SpeechRecognizer
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Structured speech event distinguishing live partial hypotheses from finalized segments.
 */
data class SpeechTranscriptEvent(
    val text: String,
    val isFinal: Boolean
)

/**
 * On-device offline speech-to-text implementation powered by Vosk.
 * Conforms to [SpeechRecognizer] contract in :core:model.
 * Zero network requests, 100% local audio capture and acoustic decoding.
 *
 * Includes:
 * - Single active recording session enforcement via [sessionMutex].
 * - Audio focus coordination to prevent concurrent mic/TTS contention.
 * - Configurable silence timeout and maximum session duration watchdog.
 */
class VoskSpeechRecognizer(
    private val context: Context,
    private val modelLoader: VoskModelLoader = VoskModelLoader(context),
    private val silenceTimeoutMs: Long = DEFAULT_SILENCE_TIMEOUT_MS,
    private val noSpeechTimeoutMs: Long = DEFAULT_NO_SPEECH_TIMEOUT_MS,
    private val maxListenDurationMs: Long = DEFAULT_MAX_LISTEN_DURATION_MS
) : SpeechRecognizer {

    private val sessionMutex = Mutex()
    private var activeSpeechService: SpeechService? = null
    private var activeRecognizer: Recognizer? = null
    private var activeFocusRequest: AudioFocusRequest? = null

    @Volatile
    private var isCurrentlyListening: Boolean = false

    /**
     * Checks if local on-device speech recognition is available:
     * 1. RECORD_AUDIO permission granted.
     * 2. Vosk model available locally on disk or in assets.
     */
    override fun isAvailable(): Boolean {
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        return hasPermission && modelLoader.isModelAvailable()
    }

    /**
     * Starts listening to user voice input and emits recognized text segments.
     * Guarantees a single active recording session by canceling any prior session.
     */
    override fun startListening(): Flow<String> = startListeningEvents().map { it.text }

    /**
     * Starts listening and emits [SpeechTranscriptEvent] distinguishing partial vs final transcripts.
     * Automatically completes after [silenceTimeoutMs] of silence following speech, or [noSpeechTimeoutMs]
     * if no speech is detected, or [maxListenDurationMs] total capture time.
     */
    fun startListeningEvents(): Flow<SpeechTranscriptEvent> = callbackFlow {
        val startTimestampMs = System.currentTimeMillis()
        val lastSpeechActivityMs = AtomicLong(startTimestampMs)
        val hasReceivedSpeech = AtomicBoolean(false)

        sessionMutex.withLock {
            stopActiveSessionInternal()

            if (ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                close(SecurityException("RECORD_AUDIO permission is not granted."))
                return@callbackFlow
            }

            try {
                requestAudioFocus()
                val model = modelLoader.loadModel()
                val recognizer = Recognizer(model, VoskModelLoader.SAMPLE_RATE)
                val speechService = SpeechService(recognizer, VoskModelLoader.SAMPLE_RATE)

                activeRecognizer = recognizer
                activeSpeechService = speechService
                isCurrentlyListening = true

                val listener = object : RecognitionListener {
                    override fun onPartialResult(hypothesis: String?) {
                        val partialText = extractHypothesisText(hypothesis, isPartial = true)
                        if (partialText.isNotBlank()) {
                            hasReceivedSpeech.set(true)
                            lastSpeechActivityMs.set(System.currentTimeMillis())
                            trySend(SpeechTranscriptEvent(partialText, isFinal = false))
                        }
                    }

                    override fun onResult(hypothesis: String?) {
                        val finalText = extractHypothesisText(hypothesis, isPartial = false)
                        if (finalText.isNotBlank()) {
                            hasReceivedSpeech.set(true)
                            lastSpeechActivityMs.set(System.currentTimeMillis())
                            trySend(SpeechTranscriptEvent(finalText, isFinal = true))
                        }
                    }

                    override fun onFinalResult(hypothesis: String?) {
                        val finalText = extractHypothesisText(hypothesis, isPartial = false)
                        if (finalText.isNotBlank()) {
                            hasReceivedSpeech.set(true)
                            lastSpeechActivityMs.set(System.currentTimeMillis())
                            trySend(SpeechTranscriptEvent(finalText, isFinal = true))
                        }
                    }

                    override fun onError(exception: Exception?) {
                        isCurrentlyListening = false
                        close(exception ?: IOException("Vosk speech recognition error occurred."))
                    }

                    override fun onTimeout() {
                        isCurrentlyListening = false
                        channel.close()
                    }
                }

                speechService.startListening(listener)

                // Silence & max-duration watchdog so the microphone never stays open indefinitely
                launch {
                    while (isActive && isCurrentlyListening) {
                        delay(250L)
                        val now = System.currentTimeMillis()
                        val elapsedTotal = now - startTimestampMs
                        val elapsedSinceSpeech = now - lastSpeechActivityMs.get()
                        val receivedSpeech = hasReceivedSpeech.get()

                        if (elapsedTotal >= maxListenDurationMs) {
                            val tail = extractHypothesisText(runCatching { activeRecognizer?.finalResult }.getOrNull(), isPartial = false)
                            if (tail.isNotBlank()) {
                                trySend(SpeechTranscriptEvent(tail, isFinal = true))
                            }
                            stopActiveSessionInternal()
                            channel.close()
                            break
                        }
                        if (receivedSpeech && elapsedSinceSpeech >= silenceTimeoutMs) {
                            val tail = extractHypothesisText(runCatching { activeRecognizer?.finalResult }.getOrNull(), isPartial = false)
                            if (tail.isNotBlank()) {
                                trySend(SpeechTranscriptEvent(tail, isFinal = true))
                            }
                            stopActiveSessionInternal()
                            channel.close()
                            break
                        }
                        if (!receivedSpeech && elapsedTotal >= noSpeechTimeoutMs) {
                            stopActiveSessionInternal()
                            channel.close()
                            break
                        }
                    }
                }
            } catch (e: Exception) {
                stopActiveSessionInternal()
                close(e)
                return@callbackFlow
            }
        }

        awaitClose {
            stopActiveSessionInternal()
        }
    }

    /**
     * Stops active voice capture immediately.
     */
    override suspend fun stopListening() {
        sessionMutex.withLock {
            stopActiveSessionInternal()
        }
    }

    /**
     * Internal cleanup to release SpeechService, Recognizer, and AudioFocus resources safely.
     */
    private fun stopActiveSessionInternal() {
        isCurrentlyListening = false
        try {
            activeSpeechService?.stop()
            activeSpeechService?.shutdown()
        } catch (_: Exception) {}
        activeSpeechService = null

        try {
            activeRecognizer?.close()
        } catch (_: Exception) {}
        activeRecognizer = null

        abandonAudioFocus()
    }

    private fun requestAudioFocus() {
        try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .build()
            activeFocusRequest = request
            audioManager.requestAudioFocus(request)
        } catch (_: Exception) {
            // Safe no-op in headless/unit test contexts
        }
    }

    private fun abandonAudioFocus() {
        try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            activeFocusRequest?.let { req ->
                audioManager.abandonAudioFocusRequest(req)
            }
        } catch (_: Exception) {
        } finally {
            activeFocusRequest = null
        }
    }

    /**
     * Extracts human-readable text from Vosk JSON response.
     * Vosk returns:
     * - {"text" : "hello world"} for finalized segments
     * - {"partial" : "hello"} for streaming partial segments
     */
    private fun extractHypothesisText(jsonString: String?, isPartial: Boolean): String {
        if (jsonString.isNullOrBlank()) return ""
        return try {
            val json = JSONObject(jsonString)
            val key = if (isPartial) "partial" else "text"
            json.optString(key, "").trim()
        } catch (_: Exception) {
            ""
        }
    }

    /**
     * Returns true if a voice session is actively recording.
     */
    fun isListening(): Boolean = isCurrentlyListening

    companion object {
        const val DEFAULT_SILENCE_TIMEOUT_MS = 2200L
        const val DEFAULT_NO_SPEECH_TIMEOUT_MS = 7500L
        const val DEFAULT_MAX_LISTEN_DURATION_MS = 30_000L
    }
}
