package com.mnemo.app.feature.voice.stt

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.mnemo.app.feature.voice.provider.VoiceConsentManager
import com.mnemo.app.feature.voice.tts.ElevenLabsApiClient
import com.mnemo.core.model.speech.SpeechRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.ByteArrayOutputStream
import kotlin.math.sqrt

/**
 * Optional opt-in cloud Speech-to-Text backed by ElevenLabs Scribe API.
 * Only invoked when Enhanced Voice mode AND explicit Cloud STT consent are active;
 * default Mnemo Private Voice remains 100% local via [VoskSpeechRecognizer].
 */
class ElevenLabsSttManager(
    private val context: Context,
    private val apiClient: ElevenLabsApiClient,
    private val consentManager: VoiceConsentManager
) : SpeechRecognizer {

    private val _audioLevel = MutableStateFlow(0f)
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    @Volatile
    private var stopRequested = false

    override fun isAvailable(): Boolean {
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        return hasMic && consentManager.isCloudTtsConfigured()
    }

    @SuppressLint("MissingPermission")
    override fun startListening(): Flow<String> = flow {
        if (!isAvailable()) {
            throw SecurityException("Microphone permission or ElevenLabs credentials missing for Cloud STT.")
        }
        stopRequested = false
        val sampleRate = 16_000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            throw IllegalStateException("Microphone initialization failed.")
        }

        val pcmOut = ByteArrayOutputStream()
        val shortBuf = ShortArray(1024)
        val startMs = System.currentTimeMillis()
        var lastVoiceMs = startMs
        var heardVoice = false

        try {
            recorder.startRecording()
            while (!stopRequested) {
                val read = recorder.read(shortBuf, 0, shortBuf.size)
                if (read > 0) {
                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val s = shortBuf[i].toInt()
                        pcmOut.write(s and 0xFF)
                        pcmOut.write((s shr 8) and 0xFF)
                        sumSq += (s * s).toDouble()
                    }
                    val rms = sqrt(sumSq / read) / 32768.0
                    val normalized = (rms * 5.0).toFloat().coerceIn(0f, 1f)
                    _audioLevel.value = normalized

                    val now = System.currentTimeMillis()
                    if (normalized > 0.14f) {
                        heardVoice = true
                        lastVoiceMs = now
                    }
                    if (heardVoice && now - lastVoiceMs > 2200L) break
                    if (!heardVoice && now - startMs > 7000L) break
                    if (now - startMs > 18_000L) break
                }
            }
        } finally {
            _audioLevel.value = 0f
            try {
                recorder.stop()
            } catch (_: Exception) {}
            recorder.release()
        }

        val pcmBytes = pcmOut.toByteArray()
        if (pcmBytes.isNotEmpty() && heardVoice) {
            val wavBytes = wrapPcmAsWav(pcmBytes, sampleRate)
            val transcript = apiClient.transcribeSpeechWav(wavBytes)
            if (transcript.isNotBlank()) {
                consentManager.recordCloudActivity("STT", "SUCCESS", transcript.length)
                emit(transcript)
            }
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun stopListening() {
        stopRequested = true
        _audioLevel.value = 0f
    }

    private fun wrapPcmAsWav(pcm: ByteArray, sampleRate: Int): ByteArray {
        val totalDataLen = pcm.size + 36
        val byteRate = sampleRate * 2
        val header = ByteArray(44)
        header[0] = 'R'.code.toByte(); header[1] = 'I'.code.toByte(); header[2] = 'F'.code.toByte(); header[3] = 'F'.code.toByte()
        writeIntLE(header, 4, totalDataLen)
        header[8] = 'W'.code.toByte(); header[9] = 'A'.code.toByte(); header[10] = 'V'.code.toByte(); header[11] = 'E'.code.toByte()
        header[12] = 'f'.code.toByte(); header[13] = 'm'.code.toByte(); header[14] = 't'.code.toByte(); header[15] = ' '.code.toByte()
        writeIntLE(header, 16, 16)
        header[20] = 1; header[21] = 0
        header[22] = 1; header[23] = 0
        writeIntLE(header, 24, sampleRate)
        writeIntLE(header, 28, byteRate)
        header[32] = 2; header[33] = 0
        header[34] = 16; header[35] = 0
        header[36] = 'd'.code.toByte(); header[37] = 'a'.code.toByte(); header[38] = 't'.code.toByte(); header[39] = 'a'.code.toByte()
        writeIntLE(header, 40, pcm.size)
        return header + pcm
    }

    private fun writeIntLE(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        buf[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }
}
