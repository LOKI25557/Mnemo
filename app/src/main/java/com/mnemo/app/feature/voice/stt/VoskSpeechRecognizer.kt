package com.mnemo.app.feature.voice.stt

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.mnemo.core.model.speech.SpeechRecognizer
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.IOException

/**
 * On-device offline speech-to-text implementation powered by Vosk.
 * Conforms to [SpeechRecognizer] contract in :core:model.
 * Zero network requests, 100% local audio capture and acoustic decoding.
 */
class VoskSpeechRecognizer(
    private val context: Context,
    private val modelLoader: VoskModelLoader = VoskModelLoader(context)
) : SpeechRecognizer {

    private val sessionMutex = Mutex()
    private var activeSpeechService: SpeechService? = null
    private var activeRecognizer: Recognizer? = null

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
    override fun startListening(): Flow<String> = callbackFlow {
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
                            trySend(partialText)
                        }
                    }

                    override fun onResult(hypothesis: String?) {
                        val finalText = extractHypothesisText(hypothesis, isPartial = false)
                        if (finalText.isNotBlank()) {
                            trySend(finalText)
                        }
                    }

                    override fun onFinalResult(hypothesis: String?) {
                        val finalText = extractHypothesisText(hypothesis, isPartial = false)
                        if (finalText.isNotBlank()) {
                            trySend(finalText)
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

            } catch (e: Exception) {
                isCurrentlyListening = false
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
     * Internal cleanup to release SpeechService and Recognizer resources safely.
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
}
