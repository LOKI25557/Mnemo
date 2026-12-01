package com.mnemo.app.feature.voice.provider

/**
 * Operating mode for Mnemo's voice subsystem.
 */
enum class VoiceMode {
    /** 100% on-device: Vosk STT -> Mnemo AssistantEngine -> Android Offline TTS. */
    PRIVATE_OFFLINE,

    /** Vosk STT -> Mnemo AssistantEngine -> ElevenLabs natural TTS (with offline fallback). */
    ENHANCED_ELEVENLABS,

    /** Real-time ElevenLabs Conversational AI session calling local ask_mnemo tool. */
    CONVERSATIONAL_AGENT
}
