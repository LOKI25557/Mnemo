package com.mnemo.app.feature.voice.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import com.mnemo.app.feature.voice.provider.ElevenLabsError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Plays synthesized ElevenLabs audio bytes cleanly with [AudioFocusRequest],
 * cancellation support, and automatic deletion of temporary cache files.
 */
class ElevenLabsAudioPlayer(
    private val context: Context
) {
    private val playbackMutex = Mutex()

    @Volatile
    private var mediaPlayer: MediaPlayer? = null

    @Volatile
    private var activeCompletion: CompletableDeferred<Unit>? = null

    @Volatile
    private var activeTempFile: File? = null

    @Volatile
    private var activeFocusRequest: AudioFocusRequest? = null

    suspend fun playMp3Bytes(audioBytes: ByteArray) {
        if (audioBytes.isEmpty()) {
            throw ElevenLabsError.PlaybackFailed("Received empty audio stream from ElevenLabs.")
        }

        playbackMutex.withLock {
            stopInternal()
            val tempFile = withContext(Dispatchers.IO) {
                File.createTempFile("mnemo_el_", ".mp3", context.cacheDir).apply {
                    writeBytes(audioBytes)
                }
            }
            activeTempFile = tempFile

            val completion = CompletableDeferred<Unit>()
            activeCompletion = completion

            try {
                requestAudioFocus()
                val player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    setDataSource(tempFile.absolutePath)
                    setOnPreparedListener { mp ->
                        mp.start()
                    }
                    setOnCompletionListener {
                        completion.complete(Unit)
                    }
                    setOnErrorListener { _, what, extra ->
                        completion.completeExceptionally(
                            ElevenLabsError.PlaybackFailed("MediaPlayer error ($what, $extra)")
                        )
                        true
                    }
                }
                mediaPlayer = player
                player.prepareAsync()
                completion.await()
            } finally {
                stopInternal()
            }
        }
    }

    fun stop() {
        stopInternal()
    }

    private fun stopInternal() {
        try {
            mediaPlayer?.let { player ->
                if (player.isPlaying) {
                    player.stop()
                }
                player.release()
            }
        } catch (_: Exception) {
        } finally {
            mediaPlayer = null
        }

        activeCompletion?.let { deferred ->
            if (!deferred.isCompleted) {
                deferred.complete(Unit)
            }
        }
        activeCompletion = null

        try {
            activeTempFile?.delete()
        } catch (_: Exception) {
        } finally {
            activeTempFile = null
        }

        abandonAudioFocus()
    }

    private fun requestAudioFocus() {
        try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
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
}
