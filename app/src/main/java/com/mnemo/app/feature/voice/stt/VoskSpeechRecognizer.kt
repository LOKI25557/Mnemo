package com.mnemo.app.feature.voice.stt

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import androidx.core.content.ContextCompat
import com.mnemo.app.feature.voice.core.AudioLevelMeter
import com.mnemo.core.model.speech.SpeechRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Recognizer
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Structured speech event distinguishing live partial hypotheses from finalized segments
 * and preserving Vosk N-best recognition alternatives for contextual reranking.
 */
data class SpeechTranscriptEvent(
    val text: String,
    val isFinal: Boolean,
    val alternatives: List<String> = emptyList()
)

/**
 * On-device offline speech-to-text implementation powered by Vosk.
 * Owns a single [AudioRecord] (16 kHz mono PCM16) and feeds the exact captured PCM buffer to both
 * [Recognizer.acceptWaveForm] and [AudioLevelMeter] with zero network requests and zero disk persistence.
 */
class VoskSpeechRecognizer(
    private val context: Context,
    private val modelLoader: VoskModelLoader = VoskModelLoader(context),
    private val audioLevelMeter: AudioLevelMeter = AudioLevelMeter(),
    private val silenceTimeoutMs: Long = DEFAULT_SILENCE_TIMEOUT_MS,
    private val noSpeechTimeoutMs: Long = DEFAULT_NO_SPEECH_TIMEOUT_MS,
    private val maxListenDurationMs: Long = DEFAULT_MAX_LISTEN_DURATION_MS
) : SpeechRecognizer {

    private val sessionMutex = Mutex()
    private var activeAudioRecord: AudioRecord? = null
    private var activeRecognizer: Recognizer? = null
    private var activeFocusRequest: AudioFocusRequest? = null
    private var activeNoiseSuppressor: NoiseSuppressor? = null
    private var activeEchoCanceler: AcousticEchoCanceler? = null

    @Volatile
    private var isCurrentlyListening: Boolean = false

    private val finishRequested = AtomicBoolean(false)

    override fun isAvailable(): Boolean {
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        return hasPermission && modelLoader.isModelAvailable()
    }

    override fun startListening(): Flow<String> = startListeningEvents().map { it.text }

    @SuppressLint("MissingPermission")
    fun startListeningEvents(): Flow<SpeechTranscriptEvent> = callbackFlow {
        val startTimestampMs = System.currentTimeMillis()
        val lastSpeechActivityMs = AtomicLong(startTimestampMs)
        val hasReceivedSpeech = AtomicBoolean(false)
        finishRequested.set(false)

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
                val recognizer = Recognizer(model, VoskModelLoader.SAMPLE_RATE).apply {
                    runCatching { setWords(true) }
                    runCatching { setMaxAlternatives(MAX_ALTERNATIVES) }
                }

                val sampleRateInt = VoskModelLoader.SAMPLE_RATE.toInt()
                val minBuf = AudioRecord.getMinBufferSize(
                    sampleRateInt,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(4096)

                var audioRecord = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    sampleRateInt,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
                if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                    audioRecord.release()
                    audioRecord = AudioRecord(
                        MediaRecorder.AudioSource.MIC,
                        sampleRateInt,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minBuf * 2
                    )
                }
                if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                    audioRecord.release()
                    recognizer.close()
                    abandonAudioFocus()
                    close(IOException("Failed to initialize microphone AudioRecord."))
                    return@callbackFlow
                }

                runCatching {
                    if (NoiseSuppressor.isAvailable()) {
                        activeNoiseSuppressor = NoiseSuppressor.create(audioRecord.audioSessionId)?.apply {
                            enabled = true
                        }
                    }
                    if (AcousticEchoCanceler.isAvailable()) {
                        activeEchoCanceler = AcousticEchoCanceler.create(audioRecord.audioSessionId)?.apply {
                            enabled = true
                        }
                    }
                }

                activeRecognizer = recognizer
                activeAudioRecord = audioRecord
                isCurrentlyListening = true
                audioRecord.startRecording()

                launch(Dispatchers.IO) {
                    // 40 ms chunks at 16 kHz mono PCM16 (640 samples)
                    val shortBuf = ShortArray(640)
                    val byteBuf = ByteArray(shortBuf.size * 2)
                    var lastPartialSent = ""
                    var sentFinalAlready = false
                    var zeroPcmFrames = 0
                    var switchedToMicSource = false

                    try {
                        while (isActive && isCurrentlyListening && !finishRequested.get()) {
                            val read = audioRecord.read(shortBuf, 0, shortBuf.size)
                            if (read > 0) {
                                var maxSample = 0
                                for (i in 0 until read) {
                                    val a = kotlin.math.abs(shortBuf[i].toInt())
                                    if (a > maxSample) maxSample = a
                                }
                                if (maxSample == 0 && !switchedToMicSource) {
                                    zeroPcmFrames++
                                    if (zeroPcmFrames >= 15) {
                                        switchedToMicSource = true
                                        runCatching { audioRecord.stop() }
                                        runCatching { audioRecord.release() }
                                        val micFallback = AudioRecord(
                                            MediaRecorder.AudioSource.MIC,
                                            sampleRateInt,
                                            AudioFormat.CHANNEL_IN_MONO,
                                            AudioFormat.ENCODING_PCM_16BIT,
                                            minBuf * 2
                                        )
                                        if (micFallback.state == AudioRecord.STATE_INITIALIZED) {
                                            audioRecord = micFallback
                                            activeAudioRecord = micFallback
                                            micFallback.startRecording()
                                            continue
                                        } else {
                                            runCatching { micFallback.release() }
                                        }
                                    }
                                } else if (maxSample > 0) {
                                    zeroPcmFrames = 0
                                }

                                audioLevelMeter.updateFromPcm(shortBuf, read)
                                for (i in 0 until read) {
                                    val s = shortBuf[i].toInt()
                                    byteBuf[i * 2] = (s and 0xFF).toByte()
                                    byteBuf[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
                                }

                                val isSegmentEnd = recognizer.acceptWaveForm(byteBuf, read * 2)
                                if (isSegmentEnd) {
                                    val resultJson = recognizer.result
                                    val alts = extractAlternativeTexts(resultJson)
                                    val finalText = extractHypothesisText(resultJson, isPartial = false)
                                        .ifBlank { alts.firstOrNull().orEmpty() }
                                    if (finalText.isNotBlank()) {
                                        hasReceivedSpeech.set(true)
                                        lastSpeechActivityMs.set(System.currentTimeMillis())
                                        lastPartialSent = ""
                                        sentFinalAlready = true
                                        trySend(
                                            SpeechTranscriptEvent(
                                                text = finalText,
                                                isFinal = true,
                                                alternatives = alts
                                            )
                                        )
                                    }
                                } else {
                                    val partialText = extractHypothesisText(recognizer.partialResult, isPartial = true)
                                    if (partialText.isNotBlank() && partialText != lastPartialSent) {
                                        lastPartialSent = partialText
                                        hasReceivedSpeech.set(true)
                                        lastSpeechActivityMs.set(System.currentTimeMillis())
                                        trySend(SpeechTranscriptEvent(partialText, isFinal = false))
                                    }
                                }
                            } else if (read < 0) {
                                break
                            }

                            val now = System.currentTimeMillis()
                            val elapsedTotal = now - startTimestampMs
                            val elapsedSinceSpeech = now - lastSpeechActivityMs.get()
                            val receivedSpeech = hasReceivedSpeech.get()

                            val shouldStop = finishRequested.get() ||
                                elapsedTotal >= maxListenDurationMs ||
                                (receivedSpeech && elapsedSinceSpeech >= silenceTimeoutMs) ||
                                (!receivedSpeech && elapsedTotal >= noSpeechTimeoutMs)

                            if (shouldStop) {
                                break
                            }
                        }

                        // Always flush any remaining spoken phrase from Vosk before closing
                        if (hasReceivedSpeech.get() || finishRequested.get() || !sentFinalAlready) {
                            val tailJson = runCatching { recognizer.finalResult }.getOrNull()
                            val tailAlts = extractAlternativeTexts(tailJson)
                            val tail = extractHypothesisText(tailJson, isPartial = false)
                                .ifBlank { tailAlts.firstOrNull().orEmpty() }
                            val resolvedTail = tail.ifBlank {
                                if (!sentFinalAlready) lastPartialSent else ""
                            }
                            if (resolvedTail.isNotBlank()) {
                                trySend(
                                    SpeechTranscriptEvent(
                                        text = resolvedTail,
                                        isFinal = true,
                                        alternatives = tailAlts
                                    )
                                )
                            }
                        }
                    } catch (e: Exception) {
                        if (isCurrentlyListening) {
                            close(e)
                            return@launch
                        }
                    } finally {
                        audioLevelMeter.reset()
                        stopActiveSessionInternal()
                        channel.close()
                    }
                }
            } catch (e: Exception) {
                audioLevelMeter.reset()
                stopActiveSessionInternal()
                close(e)
                return@callbackFlow
            }
        }

        awaitClose {
            audioLevelMeter.reset()
            stopActiveSessionInternal()
        }
    }

    fun requestFinishAndFlush() {
        finishRequested.set(true)
        isCurrentlyListening = false
    }

    /**
     * Decodes already-captured 16 kHz mono PCM16 bytes locally in memory so no audio is ever lost
     * if a cloud STT request fails after capture finishes.
     */
    suspend fun transcribePcm(pcmBytes: ByteArray): String = withContext(Dispatchers.IO) {
        if (pcmBytes.size < 320 || !modelLoader.isModelAvailable()) return@withContext ""
        val model = modelLoader.loadModel()
        val recognizer = Recognizer(model, VoskModelLoader.SAMPLE_RATE)
        try {
            val out = StringBuilder()
            val chunkSize = 3200
            var offset = 0
            while (offset < pcmBytes.size) {
                val len = minOf(chunkSize, pcmBytes.size - offset)
                val slice = pcmBytes.copyOfRange(offset, offset + len)
                if (recognizer.acceptWaveForm(slice, len)) {
                    val seg = extractHypothesisText(recognizer.result, isPartial = false)
                    if (seg.isNotBlank()) {
                        if (out.isNotEmpty()) out.append(' ')
                        out.append(seg)
                    }
                }
                offset += len
            }
            val tail = extractHypothesisText(recognizer.finalResult, isPartial = false)
            if (tail.isNotBlank()) {
                if (out.isNotEmpty()) out.append(' ')
                out.append(tail)
            }
            out.toString().trim()
        } catch (_: Exception) {
            ""
        } finally {
            runCatching { recognizer.close() }
        }
    }

    override suspend fun stopListening() {
        finishRequested.set(true)
        sessionMutex.withLock {
            audioLevelMeter.reset()
            stopActiveSessionInternal()
        }
    }

    private fun stopActiveSessionInternal() {
        isCurrentlyListening = false
        try {
            activeNoiseSuppressor?.release()
        } catch (_: Exception) {}
        activeNoiseSuppressor = null
        try {
            activeEchoCanceler?.release()
        } catch (_: Exception) {}
        activeEchoCanceler = null
        try {
            activeAudioRecord?.stop()
        } catch (_: Exception) {}
        try {
            activeAudioRecord?.release()
        } catch (_: Exception) {}
        activeAudioRecord = null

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

    private fun extractHypothesisText(jsonString: String?, isPartial: Boolean): String {
        if (jsonString.isNullOrBlank()) return ""
        return try {
            val json = JSONObject(jsonString)
            val key = if (isPartial) "partial" else "text"
            val direct = json.optString(key, "").trim()
            if (direct.isNotBlank() || isPartial) return direct
            extractAlternativeTexts(jsonString).firstOrNull().orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    private fun extractAlternativeTexts(jsonString: String?): List<String> {
        if (jsonString.isNullOrBlank()) return emptyList()
        return try {
            val json = JSONObject(jsonString)
            val arr = json.optJSONArray("alternatives") ?: return emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val text = arr.optJSONObject(i)?.optString("text", "")?.trim().orEmpty()
                    if (text.isNotBlank() && !contains(text)) add(text)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun isListening(): Boolean = isCurrentlyListening

    companion object {
        const val MAX_ALTERNATIVES = 5
        const val DEFAULT_SILENCE_TIMEOUT_MS = 2400L
        const val DEFAULT_NO_SPEECH_TIMEOUT_MS = 7500L
        const val DEFAULT_MAX_LISTEN_DURATION_MS = 30_000L
    }
}
