package com.mnemo.app.feature.voice.stt

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer as PlatformSpeechRecognizer
import androidx.core.content.ContextCompat
import com.mnemo.app.feature.voice.core.AudioLevelMeter
import com.mnemo.core.model.speech.SpeechRecognizer
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.util.Locale

/**
 * Hybrid-mode fallback recognizer backed by Android's built-in SpeechRecognizer service.
 * Runs on Main looper, streams live RMS loudness into [AudioLevelMeter], and emits partial/final text.
 */
class AndroidPlatformSpeechRecognizer(
    private val context: Context,
    private val audioLevelMeter: AudioLevelMeter = AudioLevelMeter()
) : SpeechRecognizer {

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var activeRecognizer: PlatformSpeechRecognizer? = null

    @Volatile
    private var lastPartialText: String = ""

    override fun isAvailable(): Boolean {
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        return hasMic && PlatformSpeechRecognizer.isRecognitionAvailable(context)
    }

    override fun startListening(): Flow<String> = startListeningEvents().map { it.text }

    fun startListeningEvents(): Flow<SpeechTranscriptEvent> = callbackFlow {
        if (!isAvailable()) {
            close(SecurityException("Android SpeechRecognizer or mic permission unavailable."))
            return@callbackFlow
        }

        lastPartialText = ""
        val listener = object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                audioLevelMeter.setNormalizedLevel(normalized)
            }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                audioLevelMeter.reset()
            }
            override fun onError(error: Int) {
                audioLevelMeter.reset()
                if (lastPartialText.isNotBlank()) {
                    trySend(SpeechTranscriptEvent(lastPartialText, isFinal = true))
                    close()
                } else {
                    close(IOException("Speech recognition error ($error)"))
                }
            }
            override fun onResults(results: Bundle?) {
                audioLevelMeter.reset()
                val matches = results?.getStringArrayList(PlatformSpeechRecognizer.RESULTS_RECOGNITION)
                val finalText = matches?.firstOrNull()?.trim().orEmpty().ifBlank { lastPartialText }
                if (finalText.isNotBlank()) {
                    trySend(SpeechTranscriptEvent(finalText, isFinal = true))
                }
                close()
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val matches = partialResults?.getStringArrayList(PlatformSpeechRecognizer.RESULTS_RECOGNITION)
                val partial = matches?.firstOrNull()?.trim().orEmpty()
                if (partial.isNotBlank()) {
                    lastPartialText = partial
                    trySend(SpeechTranscriptEvent(partial, isFinal = false))
                }
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        }

        mainHandler.post {
            runCatching { activeRecognizer?.destroy() }
            val recognizer = PlatformSpeechRecognizer.createSpeechRecognizer(context.applicationContext)
            activeRecognizer = recognizer
            recognizer.setRecognitionListener(listener)
            val localeTag = Locale.getDefault().let { loc ->
                if (loc.language.equals("en", ignoreCase = true)) loc.toLanguageTag() else "en-IN"
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            recognizer.startListening(intent)
        }

        awaitClose {
            audioLevelMeter.reset()
            mainHandler.post {
                runCatching { activeRecognizer?.cancel() }
                runCatching { activeRecognizer?.destroy() }
                activeRecognizer = null
            }
        }
    }

    fun requestFinishAndFlush() {
        mainHandler.post {
            runCatching { activeRecognizer?.stopListening() }
        }
    }

    override suspend fun stopListening() {
        audioLevelMeter.reset()
        mainHandler.post {
            runCatching { activeRecognizer?.cancel() }
            runCatching { activeRecognizer?.destroy() }
            activeRecognizer = null
        }
    }
}
