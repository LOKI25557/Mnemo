package com.mnemo.app.feature.voice.tts

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.mnemo.core.model.speech.SpeechSpeaker
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

/**
 * On-device Text-to-Speech manager utilizing Android's native TextToSpeech engine.
 * Strictly verifies offline voice status — network connection fallback is strictly prohibited.
 * Conforms to [SpeechSpeaker] contract in :core:model.
 */
class OfflineTtsManager(
    private val context: Context,
    private val preferredLocale: Locale = Locale.getDefault()
) : SpeechSpeaker, TextToSpeech.OnInitListener {

    private val initDeferred = CompletableDeferred<Boolean>()
    private val speechMutex = Mutex()

    @Volatile
    private var textToSpeech: TextToSpeech? = null

    @Volatile
    private var selectedOfflineVoice: Voice? = null

    @Volatile
    private var isEngineReady: Boolean = false

    @Volatile
    private var isCurrentlySpeaking: Boolean = false

    @Volatile
    private var activeUtteranceDeferred: CompletableDeferred<Unit>? = null

    init {
        textToSpeech = TextToSpeech(context.applicationContext, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val tts = textToSpeech
            if (tts != null) {
                val voiceConfigured = configureOfflineVoice(tts)
                isEngineReady = voiceConfigured
                initDeferred.complete(voiceConfigured)
            } else {
                isEngineReady = false
                initDeferred.complete(false)
            }
        } else {
            isEngineReady = false
            initDeferred.complete(false)
        }
    }

    /**
     * Checks if local TTS engine is ready and has an authenticated offline voice.
     */
    override fun isAvailable(): Boolean {
        return isEngineReady && selectedOfflineVoice != null
    }

    /**
     * Speaks the provided text to the user completely offline.
     * Suspends until the utterance finishes speaking, is stopped, or fails.
     */
    override suspend fun speak(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return

        // Await initialization completion
        val ready = if (initDeferred.isCompleted) {
            initDeferred.await()
        } else {
            withContext(Dispatchers.IO) {
                initDeferred.await()
            }
        }

        if (!ready || selectedOfflineVoice == null) {
            throw IllegalStateException(
                "Offline TTS voice is not available. Mnemo prohibits online voice fallback for privacy.\n" +
                "Please install an offline voice for ${preferredLocale.displayName} in Android Settings > Accessibility > Text-to-speech output."
            )
        }

        speechMutex.withLock {
            val tts = textToSpeech ?: throw IllegalStateException("TTS engine has been shut down.")

            // Verify current voice is still offline
            val currentVoice = tts.voice
            if (currentVoice == null || currentVoice.isNetworkConnectionRequired) {
                throw IllegalStateException("Current voice requires network connectivity, which is blocked by Mnemo offline policy.")
            }

            val utteranceId = UUID.randomUUID().toString()
            val utteranceCompletion = CompletableDeferred<Unit>()
            activeUtteranceDeferred = utteranceCompletion
            isCurrentlySpeaking = true

            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {
                    isCurrentlySpeaking = true
                }

                override fun onDone(id: String?) {
                    if (id == utteranceId) {
                        isCurrentlySpeaking = false
                        utteranceCompletion.complete(Unit)
                    }
                }

                override fun onError(id: String?) {
                    if (id == utteranceId || id?.startsWith("${utteranceId}_part_") == true) {
                        isCurrentlySpeaking = false
                        utteranceCompletion.completeExceptionally(
                            RuntimeException("TTS playback failed for utterance $id")
                        )
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(id: String?, errorCode: Int) {
                    if (id == utteranceId || id?.startsWith("${utteranceId}_part_") == true) {
                        isCurrentlySpeaking = false
                        utteranceCompletion.completeExceptionally(
                            RuntimeException("TTS playback error code $errorCode for utterance $id")
                        )
                    }
                }
            })

            // Chunk long text safely (Android TTS max speech input length is ~4000 chars)
            val chunks = splitTextIntoSafeChunks(trimmed, TextToSpeech.getMaxSpeechInputLength())

            for ((index, chunk) in chunks.withIndex()) {
                val queueMode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                val chunkId = if (index == chunks.lastIndex) utteranceId else "${utteranceId}_part_$index"
                val params = Bundle().apply {
                    putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, chunkId)
                }
                tts.speak(chunk, queueMode, params, chunkId)
            }

            try {
                utteranceCompletion.await()
            } finally {
                isCurrentlySpeaking = false
                activeUtteranceDeferred = null
            }
        }
    }

    /**
     * Immediately stops active speech output.
     */
    override fun stop() {
        try {
            textToSpeech?.stop()
        } catch (_: Exception) {}
        isCurrentlySpeaking = false
        activeUtteranceDeferred?.complete(Unit)
        activeUtteranceDeferred = null
    }

    /**
     * Releases native TTS resources.
     */
    fun shutdown() {
        stop()
        try {
            textToSpeech?.shutdown()
        } catch (_: Exception) {}
        textToSpeech = null
        isEngineReady = false
        selectedOfflineVoice = null
    }

    /**
     * Returns the name of the active offline voice, or null if none selected.
     */
    fun getSelectedVoiceName(): String? = selectedOfflineVoice?.name

    /**
     * Returns true if TTS is currently synthesizing speech.
     */
    fun isSpeaking(): Boolean = isCurrentlySpeaking

    /**
     * Discovers and configures a strictly offline voice on the TTS engine.
     */
    private fun configureOfflineVoice(tts: TextToSpeech): Boolean {
        try {
            val availableVoices = tts.voices
            if (availableVoices.isNullOrEmpty()) {
                // If voices set is empty, verify language support via setLanguage
                val result = tts.setLanguage(preferredLocale)
                return result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
            }

            // Find an installed voice for the preferred locale that DOES NOT require network,
            // then fall back to English offline voice, then any installed offline voice.
            val offlineCandidate = availableVoices.firstOrNull { voice ->
                !voice.isNetworkConnectionRequired &&
                voice.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true &&
                voice.locale.language == preferredLocale.language
            } ?: availableVoices.firstOrNull { voice ->
                !voice.isNetworkConnectionRequired &&
                voice.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true &&
                voice.locale.language == Locale.ENGLISH.language
            } ?: availableVoices.firstOrNull { voice ->
                !voice.isNetworkConnectionRequired &&
                voice.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true
            }

            if (offlineCandidate != null) {
                tts.voice = offlineCandidate
                selectedOfflineVoice = offlineCandidate
                return true
            } else {
                selectedOfflineVoice = null
                return false
            }
        } catch (_: Exception) {
            return false
        }
    }

    private fun splitTextIntoSafeChunks(text: String, maxLength: Int): List<String> {
        val safeLimit = (maxLength - 100).coerceAtLeast(500)
        if (text.length <= safeLimit) return listOf(text)

        val chunks = mutableListOf<String>()
        var remaining = text

        while (remaining.isNotEmpty()) {
            if (remaining.length <= safeLimit) {
                chunks.add(remaining)
                break
            }

            // Attempt to break at sentence boundaries (.!?)
            var splitIndex = remaining.lastIndexOfAny(charArrayOf('.', '!', '?', '\n'), safeLimit)
            if (splitIndex == -1 || splitIndex < safeLimit / 2) {
                // Fallback to word boundary
                splitIndex = remaining.lastIndexOf(' ', safeLimit)
            }
            if (splitIndex == -1) {
                splitIndex = safeLimit
            }

            chunks.add(remaining.substring(0, splitIndex + 1).trim())
            remaining = remaining.substring(splitIndex + 1).trim()
        }

        return chunks
    }
}
