package com.mnemo.app.feature.voice.stt

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.mnemo.app.feature.voice.core.AudioLevelMeter
import com.mnemo.app.feature.voice.provider.ElevenLabsError
import com.mnemo.app.feature.voice.provider.VoiceConsentManager
import com.mnemo.app.feature.voice.tts.ElevenLabsApiClient
import com.mnemo.core.model.speech.SpeechRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.ByteArrayOutputStream

/**
 * Optional opt-in cloud Speech-to-Text backed by ElevenLabs Scribe API.
 * Only invoked when Enhanced Voice mode AND explicit Cloud STT consent are active;
 * default Mnemo Private Voice remains 100% local via [VoskSpeechRecognizer].
 */
class ElevenLabsSttManager(
    private val context: Context,
    private val apiClient: ElevenLabsApiClient,
    private val consentManager: VoiceConsentManager,
    private val audioLevelMeter: AudioLevelMeter = AudioLevelMeter()
) : SpeechRecognizer {

    val audioLevel: StateFlow<Float> = audioLevelMeter.level

    @Volatile
    private var stopRequested = false

    @Volatile
    private var lastCapturedPcm: ByteArray? = null

    @Volatile
    private var rejectedCredentialSignature: String? = null

    private fun currentCredentialSignature(): String =
        "${consentManager.getDirectApiKey().hashCode()}:${consentManager.state.value.proxyBaseUrl}"

    fun isCloudPermissionDenied(): Boolean =
        rejectedCredentialSignature != null && rejectedCredentialSignature == currentCredentialSignature()

    fun consumeLastCapturedPcm(): ByteArray? {
        val bytes = lastCapturedPcm
        lastCapturedPcm = null
        return bytes
    }

    fun requestFinishAndFlush() {
        stopRequested = true
    }

    override fun isAvailable(): Boolean {
        if (isCloudPermissionDenied()) return false
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        return hasMic && consentManager.isCloudTtsConfigured()
    }

    @SuppressLint("MissingPermission")
    override fun startListening(): Flow<String> = flow {
        if (!isAvailable()) {
            throw SecurityException("Microphone permission or ElevenLabs STT credentials unavailable.")
        }
        stopRequested = false
        lastCapturedPcm = null
        val sampleRate = 16_000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC,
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
        // 40 ms chunks at 16 kHz mono PCM16
        val shortBuf = ShortArray(640)
        val startMs = System.currentTimeMillis()
        var lastVoiceMs = startMs
        var heardVoice = false

        try {
            recorder.startRecording()
            while (!stopRequested) {
                val read = recorder.read(shortBuf, 0, shortBuf.size)
                if (read > 0) {
                    for (i in 0 until read) {
                        val s = shortBuf[i].toInt()
                        pcmOut.write(s and 0xFF)
                        pcmOut.write((s shr 8) and 0xFF)
                    }
                    audioLevelMeter.updateFromPcm(shortBuf, read)
                    val normalized = audioLevelMeter.level.value

                    val now = System.currentTimeMillis()
                    if (normalized > 0.04f) {
                        heardVoice = true
                        lastVoiceMs = now
                    }
                    if (heardVoice && now - lastVoiceMs > 1600L) break
                    if (!heardVoice && now - startMs > 6500L) break
                    if (now - startMs > 18_000L) break
                }
            }
        } finally {
            audioLevelMeter.reset()
            try {
                recorder.stop()
            } catch (_: Exception) {}
            recorder.release()
        }

        val pcmBytes = pcmOut.toByteArray()
        if (pcmBytes.size >= 6_000) {
            lastCapturedPcm = pcmBytes
            val wavBytes = wrapPcmAsWav(pcmBytes, sampleRate)
            try {
                val transcript = apiClient.transcribeSpeechWav(wavBytes)
                lastCapturedPcm = null
                if (transcript.isNotBlank()) {
                    consentManager.recordCloudActivity("STT", "SUCCESS", transcript.length)
                    emit(transcript)
                }
            } catch (err: ElevenLabsError.InvalidCredentials) {
                rejectedCredentialSignature = currentCredentialSignature()
                throw err
            }
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun stopListening() {
        stopRequested = true
        audioLevelMeter.reset()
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
