package com.mnemo.app.feature.voice.core

/**
 * State of the offline voice subsystem.
 * Strictly isolated within the voice module.
 */
enum class VoiceState {
    /** Waiting for user interaction. */
    IDLE,

    /** Recording microphone audio input. */
    LISTENING,

    /** Decoding speech to text via local Vosk model. */
    PROCESSING,

    /** Querying Mnemo's on-device AssistantEngine for a response. */
    THINKING,

    /** Reading synthesized text aloud via offline Android TextToSpeech. */
    SPEAKING,

    /** An error has occurred in STT, TTS, or audio permission. */
    ERROR
}
