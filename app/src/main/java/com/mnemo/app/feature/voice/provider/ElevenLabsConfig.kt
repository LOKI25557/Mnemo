package com.mnemo.app.feature.voice.provider

/**
 * Preset metadata for ElevenLabs voices. Contains only public voice identifiers and display labels.
 * No API credentials are ever stored in source code.
 */
data class ElevenLabsVoicePreset(
    val voiceId: String,
    val name: String,
    val description: String
)

object ElevenLabsConfig {
    const val DEFAULT_AGENT_ID = "agent_2701m8r6p4gae8xa1ksabq0nnktd"
    const val DEFAULT_AGENT_NAME = "Mnemo Voice Assistant"
    const val DEFAULT_TTS_MODEL_ID = "eleven_flash_v2_5"
    const val DEFAULT_OUTPUT_FORMAT = "mp3_44100_128"
    const val DIRECT_API_BASE_URL = "https://api.elevenlabs.io"
    const val MAX_TTS_TEXT_LENGTH = 1500
    const val CONNECT_TIMEOUT_MS = 10_000
    const val READ_TIMEOUT_MS = 15_000

    val VOICE_PRESETS = listOf(
        ElevenLabsVoicePreset(
            voiceId = "cjVigY5qzO86Huf0OWal",
            name = "Eric",
            description = "Smooth, trustworthy — Mnemo default"
        ),
        ElevenLabsVoicePreset(
            voiceId = "JBFqnCBsd6RMkjVDRZzb",
            name = "George",
            description = "Warm, composed British narrator"
        ),
        ElevenLabsVoicePreset(
            voiceId = "21m00Tcm4TlvDq8ikWAM",
            name = "Rachel",
            description = "Clear, friendly conversational voice"
        ),
        ElevenLabsVoicePreset(
            voiceId = "EXAVITQu4vr4xnSDxMaL",
            name = "Bella",
            description = "Soft, natural assistant voice"
        ),
        ElevenLabsVoicePreset(
            voiceId = "pNInz6obpgDQGcFmaJgB",
            name = "Adam",
            description = "Crisp, articulate professional tone"
        )
    )

    val DEFAULT_VOICE_ID = VOICE_PRESETS.first().voiceId
}

/**
 * Typed errors for ElevenLabs TTS and Conversational AI operations.
 */
sealed class ElevenLabsError(override val message: String, override val cause: Throwable? = null) : Exception(message, cause) {
    class ConsentDenied(reason: String) : ElevenLabsError(reason)
    class SensitiveContentBlocked(reason: String) : ElevenLabsError(reason)
    class NetworkUnavailable(reason: String = "No active internet connection.") : ElevenLabsError(reason)
    class InvalidCredentials(reason: String = "ElevenLabs authentication failed. Check proxy token or API credentials.") : ElevenLabsError(reason)
    class InvalidVoice(reason: String = "Configured ElevenLabs voice ID was not found.") : ElevenLabsError(reason)
    class QuotaExhausted(reason: String = "ElevenLabs character quota exceeded or rate limited.") : ElevenLabsError(reason)
    class HttpFailure(val statusCode: Int, reason: String) : ElevenLabsError("ElevenLabs HTTP $statusCode: $reason")
    class Timeout(reason: String = "ElevenLabs request timed out.") : ElevenLabsError(reason)
    class PlaybackFailed(reason: String, cause: Throwable? = null) : ElevenLabsError(reason, cause)
}
