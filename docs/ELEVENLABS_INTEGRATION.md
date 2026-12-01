# Mnemo – ElevenLabs Conversational AI & Voice Architecture

## Overview
Mnemo uses a dual-flavor architecture to guarantee strict privacy separation while delivering real-time conversational AI when explicitly enabled:

- **`offline` flavor (`com.mnemo.app.offline.debug`)**: Strictly zero `android.permission.INTERNET` or `ACCESS_NETWORK_STATE` in merged `AndroidManifest.xml`, and excludes the `io.elevenlabs:elevenlabs-android` SDK dependency at compile time. Runs local Vosk STT (`vosk-model-small-en-us-0.15`) -> Loki `AssistantEngine` -> Android Offline TTS.
- **`hybrid` flavor (`com.mnemo.app.hybrid.debug`)**: Includes `io.elevenlabs:elevenlabs-android:0.13.1` alongside the full local Vosk/TTS offline pipeline, enabling three user-controlled modes inside `Settings -> Voice & ElevenLabs Agent`:
  1. `PRIVATE_OFFLINE` (Default)
  2. `ENHANCED_ELEVENLABS` (Vosk STT + Loki Intelligence + ElevenLabs natural TTS via proxy or direct dev key, automatic offline TTS fallback)
  3. `CONVERSATIONAL_AGENT` (Real-time ElevenLabs Conversational AI WebRTC voice session invoking the local `ask_mnemo` client tool)

## Agent & Client Tool Configuration
- **Agent Name:** `Mnemo Voice Assistant`
- **Default Agent ID:** `agent_2701m8r6p4gae8xa1ksabq0nnktd` (`ElevenLabsConfig.DEFAULT_AGENT_ID`)
- **Voice Preset Default:** Eric (`cjVigY5qzO86Huf0OWal`), plus George, Rachel, Bella, Adam presets
- **Client Tool Name:** `ask_mnemo` (`MnemoClientTool.kt`)
  - Parameter: `query` (String, required)
  - Behavior: stops conflicting local TTS playback, executes `AssistantEngine.processQuery(query)` with coroutine timeout & error isolation, and returns `ClientToolResult.success(...)` or `ClientToolResult.failure(...)` (never exposes raw secrets).
- **Audio Mutual Exclusion:** Starting `ElevenLabsConversationManager.startSession(...)` stops active Vosk recording (`VoiceManager.cancelSession()`) and TTS playback (`HybridSpeechRouter.stop()`) so microphone streams never collide.

## Security & Authentication
- **No Hardcoded API Keys:** ElevenLabs API keys never appear in Kotlin/Java source, `BuildConfig`, XML, or Git.
- **Public Agent Flow:** Connects directly via `ConversationConfig(agentId = ...)` after explicit user ConvAI consent in `VoiceConsentManager` (`EncryptedSharedPreferences`).
- **Private Agent Token Backend (`backend/elevenlabs_proxy/main.py`):** Authenticated FastAPI service exposing `POST /v1/tts` and `POST /v1/convai/conversation-token` with bearer token check (`hmac.compare_digest`), IP rate-limiting, request size limits, and zero body/credential logging.
- **Privacy Gateway (`VoicePrivacyGateway.kt`):** Blocks OTPs, banking alerts, and credentials from being transmitted to cloud TTS unless overridden, logs only non-sensitive metadata (`timestamp`, `operation`, `status`, `charCount`), and guarantees automatic offline TTS fallback on network/API failures.
